package pe.aura.wallpaper.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import pe.aura.wallpaper.data.Settings
import pe.aura.wallpaper.mind.Exercise
import pe.aura.wallpaper.mind.MindActions
import pe.aura.wallpaper.mind.MindAlarms
import pe.aura.wallpaper.mind.MindLogic
import pe.aura.wallpaper.mind.MindRepository
import pe.aura.wallpaper.mind.StepKind
import pe.aura.wallpaper.sync.SyncCore

private val MindWarn = Color(0xFFFFB4A8)

/** Mente: el ciclo de cada ejercicio (pedir reto → responder → pedir evaluación) y el progreso. */
@Composable
fun MindScreen(settings: Settings, version: Int) {
    val context = LocalContext.current
    var localTick by remember { mutableIntStateOf(0) }
    val state = remember(version) { MindRepository(context).state() }
    val answered = remember(version, localTick) { settings.mindAnswered }
    val vault = remember(version, localTick) { MindActions.vault(context, state) }

    if (state == null || state.ejercicios.isEmpty()) {
        Section("Mente") {
            Hint(
                "Crea en tu bóveda una nota cuyo nombre contenga «${SyncCore.MIND_MARKER}» con un bloque json " +
                    "(ver README). Claude la actualiza y Aura la lee sola.",
            )
        }
        MindSettings(settings, state?.vault) { localTick++ }
        return
    }

    state.ejercicios.forEach { ex ->
        ExerciseCard(ex, answered, vault, onAnswered = { key ->
            settings.mindAnswered = settings.mindAnswered + key
            localTick++
        })
    }
    MindSettings(settings, state.vault) { localTick++ }
}

@Composable
private fun ExerciseCard(ex: Exercise, answered: Set<String>, vault: String?, onAnswered: (String) -> Unit) {
    val context = LocalContext.current
    val step = MindLogic.nextStep(ex, answered)
    var showAxes by remember { mutableStateOf(false) }

    fun copy(prompt: String?) {
        if (prompt == null) {
            toast(context, "La nota no trae este prompt")
            return
        }
        if (!MindActions.copyPrompt(context, prompt, ex.nombre)) toast(context, "Prompt copiado")
    }

    Section(ex.nombre) {
        Text(step.title, style = body().copy(fontSize = 18.sp), color = Color.White)
        when (step.kind) {
            StepKind.NUEVO -> Button(onClick = { copy(step.prompt) }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
                Text("Copiar prompt", style = body())
            }
            StepKind.RESPONDER -> {
                val c = step.challenge!!
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            val note = c.nota
                            when {
                                vault == null -> toast(context, "Falta el nombre de la bóveda (Ajustes de Mente)")
                                note == null -> toast(context, "La nota no trae la ruta del reto")
                                !MindActions.openObsidian(context, vault, note) -> toast(context, "Instala Obsidian para abrir la nota")
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent),
                    ) { Text("Abrir en Obsidian", style = body()) }
                    Button(onClick = { copy(step.prompt) }, colors = subtleButton()) { Text("Copiar «pista»", style = body()) }
                }
                TextButton(onClick = { onAnswered(MindLogic.localKey(ex, c)) }) {
                    Text("Ya respondí", style = body(), color = Accent)
                }
            }
            StepKind.EVALUAR -> {
                step.challenge?.let { Hint("Reto: ${it.tema}") }
                Button(onClick = { copy(step.prompt) }, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
                    Text("Copiar prompt", style = body())
                }
            }
        }

        // Progreso
        val scores = MindLogic.scores(ex)
        if (scores.isNotEmpty()) {
            val avg = MindLogic.averageLast5(ex)
            Text(
                "Último: ${scores.last()}/25" + (avg?.let { " · promedio (últimos 5): ${fmt1(it)}" } ?: ""),
                style = body(), color = Color.White,
            )
            ScoreBars(scores.takeLast(12), Modifier.clickable { showAxes = true })
            MindLogic.weakestAxis(ex)?.let { Text("Para la próxima: $it", style = body(), color = MindWarn) }
            Hint("Toca el gráfico para ver el detalle por eje del último reto evaluado.")
        } else {
            Hint("Aún no hay retos evaluados.")
        }
    }

    if (showAxes) {
        val last = MindLogic.lastEvaluated(ex)
        AlertDialog(
            onDismissRequest = { showAxes = false },
            containerColor = Color(0xFF1D1F26),
            title = { Text(last?.tema ?: ex.nombre, style = body().copy(fontSize = 20.sp), color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    last?.puntaje?.let { Text("Puntaje: $it/25", style = body(), color = Color.White) }
                    val weakest = MindLogic.weakestAxis(ex)
                    last?.ejes?.toSortedMap()?.forEach { (axis, v) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(axis, style = body(), color = if (axis == weakest) MindWarn else Color.White, modifier = Modifier.weight(1f))
                            Text("●".repeat(v) + "○".repeat(5 - v), style = body(), color = if (axis == weakest) MindWarn else Accent)
                        }
                    }
                    if (last?.ejes.isNullOrEmpty()) Hint("La evaluación no trae ejes.")
                }
            },
            confirmButton = { TextButton(onClick = { showAxes = false }) { Text("Cerrar", color = Accent) } },
        )
    }
}

/** Barras de puntajes (0–25). */
@Composable
private fun ScoreBars(scores: List<Int>, modifier: Modifier) {
    Canvas(modifier.fillMaxWidth().height(70.dp)) {
        if (scores.isEmpty()) return@Canvas
        val slot = size.width / scores.size
        val barW = slot * 0.55f
        scores.forEachIndexed { i, s ->
            val h = size.height * s / 25f
            drawRoundRect(
                color = if (i == scores.lastIndex) Accent else Color.White.copy(alpha = 0.35f),
                topLeft = Offset(i * slot + (slot - barW) / 2, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
        }
    }
}

@Composable
private fun MindSettings(settings: Settings, noteVault: String?, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var vault by remember { mutableStateOf(settings.mindVault ?: "") }
    var reminders by remember { mutableStateOf(settings.mindReminders) }
    var onWallpaper by remember { mutableStateOf(settings.mindOnWallpaper) }
    val canNotify = remember(reminders) { pe.aura.wallpaper.sleep.SleepNotifier.canNotify(context) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scope.launch(Dispatchers.IO) { MindAlarms.reschedule(context) }
    }

    Section("Ajustes de Mente") {
        OutlinedTextField(
            value = vault,
            onValueChange = { vault = it; settings.mindVault = it.trim().ifEmpty { null }; onChanged() },
            singleLine = true,
            label = { Text("Bóveda de Obsidian") },
            placeholder = { Text(noteVault ?: "nombre de la bóveda") },
            textStyle = body().copy(color = Color.White),
            modifier = Modifier.fillMaxWidth(),
        )
        Hint("Vacío = el de la nota" + (noteVault?.let { " («$it»)" } ?: "") + ". Corrígelo si «Abrir en Obsidian» no encuentra la nota.")
        ToggleRow("Recordatorios los días del ejercicio", reminders) { on ->
            reminders = on
            settings.mindReminders = on
            if (on && Build.VERSION.SDK_INT >= 33 && !canNotify) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            else scope.launch(Dispatchers.IO) { MindAlarms.reschedule(context) }
        }
        if (reminders && !canNotify) Text("Las notificaciones están desactivadas para Aura.", style = body().copy(fontSize = 13.sp), color = MindWarn)
        Hint("No avisa en días con agenda propia ni si ese día ya pediste o evaluaste un reto.")
        ToggleRow("Mostrar el siguiente paso en el fondo", onWallpaper) {
            onWallpaper = it
            settings.mindOnWallpaper = it
        }
    }
}

private fun fmt1(x: Double): String = if (x % 1.0 == 0.0) x.toInt().toString() else String.format(ES, "%.1f", x)
