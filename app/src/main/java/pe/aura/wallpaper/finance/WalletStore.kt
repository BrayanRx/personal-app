package pe.aura.wallpaper.finance

import android.content.Context
import pe.aura.wallpaper.data.Settings
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Une el plan (configuración de la billetera) con el último saldo guardado. Sin historial. */
object WalletStore {

    fun config(context: Context): WalletConfig? = FinanceRepository(context).plan()?.wallet

    fun result(context: Context, now: LocalDateTime = LocalDateTime.now()): WalletResult? {
        val cfg = config(context) ?: return null
        val (balance, at) = Settings(context).walletBalance() ?: return null
        val enteredAt = LocalDateTime.ofInstant(Instant.ofEpochMilli(at), ZoneId.systemDefault())
        return WalletLogic.compute(cfg, balance, enteredAt, now)
    }

    /** "Caprichos hoy: S/ 13" para el fondo (null si está apagado o no hay datos). */
    fun wallpaperLine(context: Context, now: LocalDateTime = LocalDateTime.now()): String? {
        if (!Settings(context).walletOnWallpaper) return null
        val r = result(context, now) ?: return null
        return "Caprichos hoy: " + (if (r.estimated) "~" else "") + Money.pen(r.caprichosHoy)
    }
}
