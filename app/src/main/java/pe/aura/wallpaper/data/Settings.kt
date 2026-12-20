package pe.aura.wallpaper.data

import android.content.Context
import android.content.SharedPreferences

enum class Style { MINIMAL, GLASS }

/** SharedPreferences: lectura síncrona desde el WallpaperService y listener de cambios. */
class Settings(context: Context) {
    val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("aura", Context.MODE_PRIVATE)

    var showClock: Boolean
        get() = prefs.getBoolean(KEY_SHOW_CLOCK, false)
        set(v) = prefs.edit().putBoolean(KEY_SHOW_CLOCK, v).apply()

    var use24h: Boolean
        get() = prefs.getBoolean(KEY_24H, true)
        set(v) = prefs.edit().putBoolean(KEY_24H, v).apply()

    var style: Style
        get() = runCatching { Style.valueOf(prefs.getString(KEY_STYLE, null)!!) }.getOrDefault(Style.MINIMAL)
        set(v) = prefs.edit().putString(KEY_STYLE, v.name).apply()

    var showAgenda: Boolean
        get() = prefs.getBoolean(KEY_SHOW_AGENDA, true)
        set(v) = prefs.edit().putBoolean(KEY_SHOW_AGENDA, v).apply()

    /** Actualizar automáticamente el fondo estático de bloqueo cada medianoche. */
    var lockAutoUpdate: Boolean
        get() = prefs.getBoolean(KEY_LOCK_AUTO, false)
        set(v) = prefs.edit().putBoolean(KEY_LOCK_AUTO, v).apply()

    // ---------- Sueño ----------

    /** Recordatorios de Desconectar / Dormir / Despertar (se activa desde la pestaña Sueño). */
    var sleepEnabled: Boolean
        get() = prefs.getBoolean(KEY_SLEEP_ENABLED, false)
        set(v) = prefs.edit().putBoolean(KEY_SLEEP_ENABLED, v).apply()

    var pauseMusic: Boolean
        get() = prefs.getBoolean(KEY_PAUSE_MUSIC, true)
        set(v) = prefs.edit().putBoolean(KEY_PAUSE_MUSIC, v).apply()

    /** Línea "Anoche: 6 h 50" en la tarjeta de agenda del fondo. */
    var showLastNight: Boolean
        get() = prefs.getBoolean(KEY_SHOW_LAST_NIGHT, true)
        set(v) = prefs.edit().putBoolean(KEY_SHOW_LAST_NIGHT, v).apply()

    /** Última noche por la que ya se preguntó "¿A qué hora te dormiste?". */
    var sleepAskedNight: String?
        get() = prefs.getString(KEY_SLEEP_ASKED, null)
        set(v) = prefs.edit().putString(KEY_SLEEP_ASKED, v).apply()

    // ---------- Finanzas ----------

    /** Recordatorio de pagos a las 9:00 (apagado por defecto). */
    var financeReminders: Boolean
        get() = prefs.getBoolean(KEY_FINANCE_REMINDERS, false)
        set(v) = prefs.edit().putBoolean(KEY_FINANCE_REMINDERS, v).apply()

    /** Semanas por defecto si la nota no trae "semanas" (solo cambia la vista). */
    var financeWeekMode: pe.aura.wallpaper.finance.WeekMode
        get() = if (prefs.getString(KEY_FINANCE_WEEK_MODE, "dia1") == "lunes") pe.aura.wallpaper.finance.WeekMode.LUNES
        else pe.aura.wallpaper.finance.WeekMode.DIA1
        set(v) = prefs.edit().putString(KEY_FINANCE_WEEK_MODE, if (v == pe.aura.wallpaper.finance.WeekMode.LUNES) "lunes" else "dia1").apply()

    /** Último saldo de la billetera y su hora (no se guarda historial). */
    fun walletBalance(): Pair<Double, Long>? {
        val v = prefs.getString(KEY_WALLET_BALANCE, null)?.toDoubleOrNull() ?: return null
        return v to prefs.getLong(KEY_WALLET_TIME, 0L)
    }

    fun setWalletBalance(amount: Double, at: Long = System.currentTimeMillis()) {
        prefs.edit().putString(KEY_WALLET_BALANCE, amount.toString()).putLong(KEY_WALLET_TIME, at).apply()
    }

    /** Línea "Caprichos hoy" en el fondo (apagado por defecto). */
    var walletOnWallpaper: Boolean
        get() = prefs.getBoolean(KEY_WALLET_WALLPAPER, false)
        set(v) = prefs.edit().putBoolean(KEY_WALLET_WALLPAPER, v).apply()

    var syncFinanceSig: String?
        get() = prefs.getString(KEY_SYNC_FINANCE_SIG, null)
        set(v) = prefs.edit().putString(KEY_SYNC_FINANCE_SIG, v).apply()

    fun financeLedgerStatus(time: Long, error: String?) {
        prefs.edit().putLong(KEY_FINANCE_LEDGER_TIME, time).apply {
            if (error == null) remove(KEY_FINANCE_LEDGER_ERROR) else putString(KEY_FINANCE_LEDGER_ERROR, error)
        }.apply()
    }

    /** Avisa a la pantalla Finanzas que el plan cambió (sin redibujar el fondo). */
    fun bumpFinanceVersion() {
        prefs.edit().putLong(KEY_FINANCE_PLAN_VERSION, prefs.getLong(KEY_FINANCE_PLAN_VERSION, 0) + 1).apply()
    }

    /** Última escritura de la nota de caprichos (y error, si hubo). */
    fun whimLedgerStatus(time: Long, error: String?) {
        prefs.edit().putLong(KEY_WHIM_LEDGER_TIME, time).apply {
            if (error == null) remove(KEY_WHIM_LEDGER_ERROR) else putString(KEY_WHIM_LEDGER_ERROR, error)
        }.apply()
    }

    val whimLedgerTime: Long get() = prefs.getLong(KEY_WHIM_LEDGER_TIME, 0)
    val whimLedgerError: String? get() = prefs.getString(KEY_WHIM_LEDGER_ERROR, null)

    val financeLedgerTime: Long get() = prefs.getLong(KEY_FINANCE_LEDGER_TIME, 0)
    val financeLedgerError: String? get() = prefs.getString(KEY_FINANCE_LEDGER_ERROR, null)

    // ---------- Mente ----------

    /** Nombre de la bóveda para "Abrir en Obsidian" (si está vacío, el de la nota). */
    var mindVault: String?
        get() = prefs.getString(KEY_MIND_VAULT, null)
        set(v) = prefs.edit().putString(KEY_MIND_VAULT, v).apply()

    var mindReminders: Boolean
        get() = prefs.getBoolean(KEY_MIND_REMINDERS, true)
        set(v) = prefs.edit().putBoolean(KEY_MIND_REMINDERS, v).apply()

    /** Línea "Reto pendiente: …" en el fondo (apagado por defecto). */
    var mindOnWallpaper: Boolean
        get() = prefs.getBoolean(KEY_MIND_WALLPAPER, false)
        set(v) = prefs.edit().putBoolean(KEY_MIND_WALLPAPER, v).apply()

    /** Retos marcados "Ya respondí" en la app ("ejercicio/reto"). */
    var mindAnswered: Set<String>
        get() = prefs.getStringSet(KEY_MIND_ANSWERED, emptySet()).orEmpty().toSet()
        set(v) = prefs.edit().putStringSet(KEY_MIND_ANSWERED, v).apply()

    /** Carpeta "Mente" de la bóveda (solo lectura), para ver las notas completas de los retos. */
    var mindTreeUri: String?
        get() = prefs.getString(KEY_MIND_TREE, null)
        set(v) = prefs.edit().putString(KEY_MIND_TREE, v).apply()

    var syncMindSig: String?
        get() = prefs.getString(KEY_SYNC_MIND_SIG, null)
        set(v) = prefs.edit().putString(KEY_SYNC_MIND_SIG, v).apply()

    // ---------- Prioridades ----------

    var syncPrioritiesSig: String?
        get() = prefs.getString(KEY_SYNC_PRIORITIES_SIG, null)
        set(v) = prefs.edit().putString(KEY_SYNC_PRIORITIES_SIG, v).apply()

    /** Línea de la prioridad principal en el fondo (apagada por defecto). */
    var prioritiesOnWallpaper: Boolean
        get() = prefs.getBoolean(KEY_PRIORITIES_WALLPAPER, false)
        set(v) = prefs.edit().putBoolean(KEY_PRIORITIES_WALLPAPER, v).apply()

    var prioritiesLedgerError: String?
        get() = prefs.getString(KEY_PRIORITIES_LEDGER_ERROR, null)
        set(v) = prefs.edit().putString(KEY_PRIORITIES_LEDGER_ERROR, v).apply()

    /** Avisa a la pantalla y al fondo que cambiaron los compromisos o su avance. */
    fun bumpPrioritiesVersion() {
        prefs.edit().putLong(KEY_PRIORITIES_VERSION, prefs.getLong(KEY_PRIORITIES_VERSION, 0) + 1).apply()
    }

    fun bumpMindVersion() {
        prefs.edit().putLong(KEY_MIND_VERSION, prefs.getLong(KEY_MIND_VERSION, 0) + 1).apply()
    }

    // ---------- Sincronización con la bóveda de Obsidian ----------

    var syncTreeUri: String?
        get() = prefs.getString(KEY_SYNC_TREE, null)
        set(v) = prefs.edit().putString(KEY_SYNC_TREE, v).apply()

    var syncAgendaSig: String?
        get() = prefs.getString(KEY_SYNC_AGENDA_SIG, null)
        set(v) = prefs.edit().putString(KEY_SYNC_AGENDA_SIG, v).apply()

    var syncQuotesSig: String?
        get() = prefs.getString(KEY_SYNC_QUOTES_SIG, null)
        set(v) = prefs.edit().putString(KEY_SYNC_QUOTES_SIG, v).apply()

    /** Momento del último intento (para limitar la frecuencia desde el fondo animado). */
    var syncLastAttempt: Long
        get() = prefs.getLong(KEY_SYNC_LAST_ATTEMPT, 0)
        set(v) = prefs.edit().putLong(KEY_SYNC_LAST_ATTEMPT, v).apply()

    fun saveSyncStatus(time: Long, activities: Int?, quotes: Int?, error: String?) {
        prefs.edit().apply {
            putLong(KEY_SYNC_LAST_TIME, time)
            activities?.let { putInt(KEY_SYNC_ACTIVITY_COUNT, it) }
            quotes?.let { putInt(KEY_SYNC_QUOTE_COUNT, it) }
            if (error == null) remove(KEY_SYNC_ERROR) else putString(KEY_SYNC_ERROR, error)
        }.apply()
    }

    val syncLastTime: Long get() = prefs.getLong(KEY_SYNC_LAST_TIME, 0)
    val syncActivityCount: Int get() = prefs.getInt(KEY_SYNC_ACTIVITY_COUNT, -1)
    val syncQuoteCount: Int get() = prefs.getInt(KEY_SYNC_QUOTE_COUNT, -1)
    val syncError: String? get() = prefs.getString(KEY_SYNC_ERROR, null)

    /** Fuerza que la próxima sincronización vuelva a leer las notas aunque no hayan cambiado. */
    fun resetSyncSignatures() {
        prefs.edit().remove(KEY_SYNC_AGENDA_SIG).remove(KEY_SYNC_QUOTES_SIG).remove(KEY_SYNC_FINANCE_SIG).remove(KEY_SYNC_MIND_SIG).remove(KEY_SYNC_PRIORITIES_SIG).apply()
    }

    fun clearSync() {
        prefs.edit().apply {
            listOf(
                KEY_SYNC_TREE, KEY_SYNC_AGENDA_SIG, KEY_SYNC_QUOTES_SIG, KEY_SYNC_FINANCE_SIG, KEY_SYNC_MIND_SIG, KEY_SYNC_PRIORITIES_SIG, KEY_SYNC_LAST_ATTEMPT,
                KEY_SYNC_LAST_TIME, KEY_SYNC_ACTIVITY_COUNT, KEY_SYNC_QUOTE_COUNT, KEY_SYNC_ERROR,
            ).forEach { remove(it) }
        }.apply()
    }

    /** Se incrementa tras importar/borrar datos para que el fondo animado se redibuje. */
    fun bumpDataVersion() {
        prefs.edit().putLong(KEY_DATA_VERSION, prefs.getLong(KEY_DATA_VERSION, 0) + 1).apply()
    }

    companion object {
        const val KEY_SHOW_CLOCK = "show_clock"
        const val KEY_24H = "use_24h"
        const val KEY_STYLE = "style"
        const val KEY_SHOW_AGENDA = "show_agenda"
        const val KEY_LOCK_AUTO = "lock_auto"
        const val KEY_DATA_VERSION = "data_version"

        const val KEY_SLEEP_ENABLED = "sleep_enabled"
        const val KEY_PAUSE_MUSIC = "sleep_pause_music"
        const val KEY_SHOW_LAST_NIGHT = "sleep_show_last_night"
        const val KEY_SLEEP_ASKED = "sleep_asked_night"

        /** Todas las claves de sincronización empiezan así; el fondo animado las ignora. */
        const val SYNC_PREFIX = "sync_"
        const val KEY_SYNC_TREE = "sync_tree_uri"
        const val KEY_SYNC_AGENDA_SIG = "sync_agenda_sig"
        const val KEY_SYNC_QUOTES_SIG = "sync_quotes_sig"
        const val KEY_SYNC_LAST_ATTEMPT = "sync_last_attempt"
        const val KEY_SYNC_LAST_TIME = "sync_last_time"
        const val KEY_SYNC_ACTIVITY_COUNT = "sync_activity_count"
        const val KEY_SYNC_QUOTE_COUNT = "sync_quote_count"
        const val KEY_SYNC_ERROR = "sync_error"
        const val KEY_SYNC_FINANCE_SIG = "sync_finance_sig"
        const val KEY_SYNC_MIND_SIG = "sync_mind_sig"
        const val KEY_SYNC_PRIORITIES_SIG = "sync_priorities_sig"

        /** Claves de Prioridades. */
        const val PRIORITIES_PREFIX = "prio_"
        const val KEY_PRIORITIES_WALLPAPER = "prio_wallpaper"
        const val KEY_PRIORITIES_VERSION = "prio_version"
        const val KEY_PRIORITIES_LEDGER_ERROR = "prio_ledger_error"

        /** Claves de Mente. */
        const val MIND_PREFIX = "mind_"
        const val KEY_MIND_VAULT = "mind_vault"
        const val KEY_MIND_REMINDERS = "mind_reminders"
        const val KEY_MIND_WALLPAPER = "mind_wallpaper"
        const val KEY_MIND_ANSWERED = "mind_answered"
        const val KEY_MIND_VERSION = "mind_version"
        const val KEY_MIND_TREE = "mind_tree"

        /** Claves de Finanzas: no afectan al dibujo del fondo. */
        const val FINANCE_PREFIX = "finance_"
        const val KEY_FINANCE_REMINDERS = "finance_reminders"
        const val KEY_FINANCE_PLAN_VERSION = "finance_plan_version"
        const val KEY_FINANCE_WEEK_MODE = "finance_week_mode"
        /** Claves de la billetera: el fondo animado se redibuja cuando cambian. */
        const val WALLET_PREFIX = "finance_wallet"
        const val KEY_WALLET_BALANCE = "finance_wallet_balance"
        const val KEY_WALLET_TIME = "finance_wallet_time"
        const val KEY_WALLET_WALLPAPER = "finance_wallet_wallpaper"
        const val KEY_FINANCE_LEDGER_TIME = "finance_ledger_time"
        const val KEY_FINANCE_LEDGER_ERROR = "finance_ledger_error"
        const val KEY_WHIM_LEDGER_TIME = "finance_whim_ledger_time"
        const val KEY_WHIM_LEDGER_ERROR = "finance_whim_ledger_error"
    }
}
