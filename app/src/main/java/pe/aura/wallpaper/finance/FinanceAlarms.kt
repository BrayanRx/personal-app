package pe.aura.wallpaper.finance

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import pe.aura.wallpaper.R
import pe.aura.wallpaper.data.Settings
import pe.aura.wallpaper.ui.MainActivity
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** Recordatorio diario a las 9:00 (opcional, apagado por defecto). */
object FinanceAlarms {
    private const val CODE = 201
    private const val CHANNEL = "finanzas"
    private val AT = LocalTime.of(9, 0)

    fun reschedule(context: Context, now: LocalDateTime = LocalDateTime.now()) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(intent(context))
        if (!Settings(context).financeReminders) return
        val next = now.toLocalDate().atTime(AT).let { if (it.isAfter(now)) it else it.plusDays(1) }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), intent(context))
    }

    private fun intent(context: Context) = PendingIntent.getBroadcast(
        context, CODE, Intent(context, FinanceReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Textos del aviso de hoy (pagos pendientes con fecha de hoy e ingresos esperados hoy). */
    fun messages(plan: FinancePlan, state: FinanceState, today: LocalDate): List<String> {
        val due = FinanceLogic.units(plan, state).flatMap { u -> u.entries.map { u to it } }
            .filter { (_, e) -> e.date == today && e.afterIncome == null && !FinanceLogic.isChecked(e, state) }
        val out = mutableListOf<String>()
        when (due.size) {
            0 -> {}
            1 -> {
                val (u, e) = due.single()
                out += "Hoy: ${e.label}${u.cuenta?.let { " ($it)" } ?: ""} ${Money.pen(FinanceLogic.amount(e, state))}"
            }
            else -> out += "Hoy vencen ${due.size} pagos: ${Money.pen(due.sumOf { (_, e) -> FinanceLogic.amount(e, state) })}"
        }
        plan.ingresos.filter { it.id !in state.incomes && FinanceLogic.incomeDate(plan, it) == today }.forEach {
            out += "Hoy debería llegar: ${it.nombre}. Márcalo como recibido en Aura."
        }
        return out
    }

    fun notify(context: Context, lines: List<String>) {
        if (lines.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Finanzas", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            context, CODE, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, 3),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_aura)
            .setContentTitle(lines.first())
            .setContentText(lines.drop(1).joinToString(" · ").ifEmpty { "Toca para ver tu checklist del mes." })
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(CODE, n)
    }
}

class FinanceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val repo = FinanceRepository(context)
        val plan = repo.plan(Settings(context).financeWeekMode)
        val state = plan?.let { repo.state(it) }
        if (plan != null && state != null && Settings(context).financeReminders) {
            FinanceAlarms.notify(context, FinanceAlarms.messages(plan, state, LocalDate.now()))
        }
        FinanceAlarms.reschedule(context)
    }
}
