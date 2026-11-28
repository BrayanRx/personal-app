package pe.aura.wallpaper.finance

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth

data class Received(val date: LocalDate, val amount: Double)

/**
 * Lo que el usuario hizo en la app durante el mes (nunca se escribe en la nota del plan):
 * casillas marcadas, montos reales, extras añadidos e ingresos recibidos.
 */
data class FinanceState(
    val mes: YearMonth,
    /** clave de entrada → fecha en que se marcó como pagada. */
    val checks: Map<String, LocalDate> = emptyMap(),
    /** Entradas "pagadoAntes" que el usuario desmarcó a mano. */
    val unchecked: Set<String> = emptySet(),
    /** clave de entrada → monto real pagado (en soles). */
    val reals: Map<String, Double> = emptyMap(),
    /** "+ Añadir" en Otros. */
    val extras: List<Item> = emptyList(),
    val incomes: Map<String, Received> = emptyMap(),
    /** Milisegundos de la última modificación (para comparar con el registro de la bóveda). */
    val updatedAt: Long = 0L,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("version", 1)
        put("mes", mes.toString())
        put("updatedAt", updatedAt)
        put("checks", JSONObject().apply { checks.toSortedMap().forEach { (k, d) -> put(k, d.toString()) } })
        put("unchecked", JSONArray(unchecked.sorted()))
        put("reals", JSONObject().apply { reals.toSortedMap().forEach { (k, v) -> put(k, v) } })
        put("extras", JSONArray(extras.map { e ->
            JSONObject().put("id", e.id).put("nombre", e.nombre).put("monto", e.monto).put("moneda", e.moneda)
        }))
        put("incomes", JSONObject().apply {
            incomes.toSortedMap().forEach { (k, r) -> put(k, JSONObject().put("date", r.date.toString()).put("amount", r.amount)) }
        })
    }

    companion object {
        fun parse(raw: String): FinanceState {
            val o = JSONObject(raw)
            val checks = o.optJSONObject("checks")
            val reals = o.optJSONObject("reals")
            val incomes = o.optJSONObject("incomes")
            val unchecked = o.optJSONArray("unchecked") ?: JSONArray()
            val extras = o.optJSONArray("extras") ?: JSONArray()
            return FinanceState(
                mes = YearMonth.parse(o.getString("mes")),
                checks = checks?.keys()?.asSequence()?.associateWith { LocalDate.parse(checks.getString(it)) } ?: emptyMap(),
                unchecked = (0 until unchecked.length()).map { unchecked.getString(it) }.toSet(),
                reals = reals?.keys()?.asSequence()?.associateWith { reals.getDouble(it) } ?: emptyMap(),
                extras = (0 until extras.length()).map { i ->
                    val e = extras.getJSONObject(i)
                    Item(e.getString("id"), e.getString("nombre"), e.getDouble("monto"), e.optString("moneda", "PEN"))
                },
                incomes = incomes?.keys()?.asSequence()?.associateWith { k ->
                    val r = incomes.getJSONObject(k)
                    Received(LocalDate.parse(r.getString("date")), r.getDouble("amount"))
                } ?: emptyMap(),
                updatedAt = o.optLong("updatedAt", 0L),
            )
        }
    }
}
