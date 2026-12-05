package pe.aura.wallpaper.mind

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import pe.aura.wallpaper.R
import pe.aura.wallpaper.data.ActivityRepository
import pe.aura.wallpaper.data.Settings
import pe.aura.wallpaper.ui.MainActivity
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Acciones de Mente que tocan el sistema: portapapeles, app de Claude y Obsidian. */
object MindActions {
    /** Paquete de la app de Claude para Android. */
    const val CLAUDE_PACKAGE = "com.anthropic.claude"

    /**
     * Copia el prompt y, si la app de Claude está instalada, la abre.
     * @return true si se abrió la app.
     */
    fun copyPrompt(context: Context, prompt: String, label: String = "Prompt"): Boolean {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, prompt))
        val launch = context.packageManager.getLaunchIntentForPackage(CLAUDE_PACKAGE) ?: return false
        return runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
    }

    /** Abre la nota del reto en Obsidian. @return false si Obsidian no está instalado. */
    fun openObsidian(context: Context, vault: String, note: String): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MindLogic.obsidianUri(vault, note))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    fun vault(context: Context, state: MindState?): String? =
        Settings(context).mindVault?.takeIf { it.isNotBlank() } ?: state?.vault

    fun answered(context: Context): Set<String> = Settings(context).mindAnswered

    /** Línea discreta para el fondo ("Reto pendiente: …"); null si está apagada o no hay datos. */
    fun wallpaperLine(context: Context): String? {
        if (!Settings(context).mindOnWallpaper) return null
        val ex = MindRepository(context).state()?.ejercicios?.firstOrNull() ?: return null
        val step = MindLogic.nextStep(ex, answered(context))
        return when (step.kind) {
            StepKind.RESPONDER -> "Reto pendiente: ${step.challenge?.tema}"
            StepKind.EVALUAR -> "Pide la evaluación: ${step.challenge?.tema}"
            StepKind.NUEVO -> "${ex.nombre}: pide un reto nuevo"
        }
    }
}

/** Recordatorios de los ejercicios: una alarma inexacta por ejercicio en su próximo día y hora. */
object MindAlarms {
    private const val BASE_CODE = 301
    private const val MAX = 10
    private const val CHANNEL = "mente"
    const val EXTRA_EXERCISE = "exercise"

    fun reschedule(context: Context, now: LocalDateTime = LocalDateTime.now()) {
        val am = context.getSystemService(AlarmManager::class.java)
        (0 until MAX).forEach { am.cancel(intent(context, it, null)) }
        if (!Settings(context).mindReminders) return
        val state = MindRepository(context).state() ?: return
        state.ejercicios.take(MAX).forEachIndexed { i, ex ->
            val at = MindLogic.nextReminder(ex, now) ?: return@forEachIndexed
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), intent(context, i, ex.id))
        }
    }

    private fun intent(context: Context, index: Int, exerciseId: String?) = PendingIntent.getBroadcast(
        context, BASE_CODE + index,
        Intent(context, MindReceiver::class.java).apply { exerciseId?.let { putExtra(EXTRA_EXERCISE, it) } },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun notify(context: Context, ex: Exercise, index: Int) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Mente", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            context, BASE_CODE + index,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_MIND)
                .putExtra(MainActivity.EXTRA_MIND_EXERCISE, ex.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // "Copiar prompt" abre Aura (en primer plano puede usar el portapapeles) y de ahí la app de Claude.
        val copy = PendingIntent.getActivity(
            context, BASE_CODE + 100 + index,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_MIND)
                .putExtra(MainActivity.EXTRA_MIND_EXERCISE, ex.id)
                .putExtra(MainActivity.EXTRA_MIND_COPY, ex.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_aura)
            .setContentTitle(ex.nombre)
            .setContentText(MindLogic.reminderText(ex, MindActions.answered(context)))
            .setContentIntent(open)
            .addAction(0, "Copiar prompt", copy)
            .setAutoCancel(true)
            .build()
        nm.notify(BASE_CODE + index, n)
    }
}

class MindReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(MindAlarms.EXTRA_EXERCISE)
        val state = MindRepository(context).state()
        val index = state?.ejercicios?.indexOfFirst { it.id == id } ?: -1
        if (state != null && index >= 0 && Settings(context).mindReminders) {
            val ex = state.ejercicios[index]
            val customDays = ActivityRepository(context).agenda().customDays
            if (MindLogic.shouldRemind(ex, LocalDate.now(), customDays)) MindAlarms.notify(context, ex, index)
        }
        MindAlarms.reschedule(context)
    }
}

/** Escribe en la nota "Mente — respuestas desde Aura" de la carpeta sincronizada (mismo permiso que Finanzas). */
object MindVault {

    /** Agrega o reemplaza la respuesta del reto [challengeId] de [exerciseId], conservando el resto de la nota. */
    fun writeAnswer(context: Context, exerciseId: String, challengeId: String, answer: Answer): Result<Unit> = runCatching {
        val tree = Settings(context).syncTreeUri?.let(Uri::parse)
            ?: error("Elige la carpeta de tu bóveda en Fondo → Sincronización.")
        if (!pe.aura.wallpaper.finance.FinanceVault.canWrite(context)) {
            throw SecurityException("Aura solo tiene permiso de lectura en la carpeta: vuelve a elegirla en Fondo → Sincronización.")
        }
        val cr = context.contentResolver
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val existing = findAnswersNote(context, tree)
        val current = existing?.let { doc -> cr.openInputStream(doc)?.bufferedReader()?.use { it.readText() } }
        val merged = AnswersNote.merge(current, exerciseId, challengeId, answer)
        val doc = existing
            ?: DocumentsContract.createDocument(cr, root, "application/octet-stream", AnswersNote.DEFAULT_NAME)
            ?: error("No se pudo crear la nota de respuestas.")
        val out = cr.openOutputStream(doc, "wt") ?: error("No se pudo abrir la nota de respuestas.")
        out.bufferedWriter().use { it.write(merged) }
    }

    private fun findAnswersNote(context: Context, tree: Uri): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val found = mutableListOf<Pair<String, String>>()
        context.contentResolver.query(
            children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null,
        )?.use { c -> while (c.moveToNext()) if (AnswersNote.matches(c.getString(1) ?: "")) found += c.getString(1) to c.getString(0) }
        return found.minByOrNull { it.first }?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it.second) }
    }
}
