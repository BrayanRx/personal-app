package pe.aura.wallpaper.finance

import org.json.JSONArray
import org.json.JSONObject
import pe.aura.wallpaper.data.NoteJson
import java.text.Normalizer
import java.time.LocalDate
import java.time.YearMonth

enum class WeekMode { DIA1, LUNES }

data class Income(
    val id: String,
    val nombre: String,
    val dia: Int,
    /** null = monto desconocido: se pide al marcarlo como recibido. */
    val monto: Double?,
    val variable: Boolean = false,
    /** Días ± de incertidumbre sobre la fecha. */
    val margen: Int = 0,
    /** "anterior": si cae en fin de semana o feriado, se adelanta al día hábil anterior. */
    val habilAnterior: Boolean = false,
    val cuenta: String? = null,
)

data class WeeklyBag(
    val id: String,
    val nombre: String,
    val montoMes: Double?,
    val montoPorSemana: Double?,
    val semanas: WeekMode = WeekMode.DIA1,
    val cuenta: String? = null,
    val detalle: String? = null,
    /** La nota indicó "semanas"; si no, manda el ajuste de la app. */
    val semanasExplicit: Boolean = false,
)

data class Item(
    val id: String,
    val nombre: String,
    val monto: Double,
    val moneda: String = "PEN",
    val dia: Int? = null,
    val dias: List<Int> = emptyList(),
    val hasta: YearMonth? = null,
    val despuesDe: String? = null,
    val pagadoAntes: Boolean = false,
    val cuenta: String? = null,
) {
    val isUsd: Boolean get() = moneda.equals("USD", ignoreCase = true)
    fun activeIn(month: YearMonth): Boolean = hasta == null || !month.isAfter(hasta)
}

data class Group(val id: String, val nombre: String, val items: List<Item>)

/** El plan del mes, tal como viene de la nota "Finanzas del mes" (solo lectura). */
data class FinancePlan(
    val mes: YearMonth,
    val moneda: String = "PEN",
    val tipoCambio: Double? = null,
    val presupuesto: Double = 0.0,
    val saldoInicial: Double = 0.0,
    val feriados: Set<LocalDate> = emptySet(),
    val ingresos: List<Income> = emptyList(),
    val semanal: List<WeeklyBag> = emptyList(),
    val grupos: List<Group> = emptyList(),
    val items: List<Item> = emptyList(),
    val otros: List<Item> = emptyList(),
    /** Billetera semanal (necesarios + caprichos); opcional. */
    val wallet: WalletConfig? = null,
    /** Registro de caprichos (bloque opcional "caprichosRegistro"). */
    val caprichos: WhimConfig = WhimConfig(),
) {
    /** Aplica el modo de semanas elegido en la app a las bolsas cuya nota no trae "semanas". */
    fun withDefaultWeeks(mode: WeekMode): FinancePlan =
        copy(semanal = semanal.map { if (it.semanasExplicit) it else it.copy(semanas = mode) })

    /** Copia el plan a otro mes: respeta "hasta" (quita lo vencido). */
    fun copyTo(target: YearMonth): FinancePlan = copy(
        mes = target,
        feriados = emptySet(),
        grupos = grupos.map { g -> g.copy(items = g.items.filter { it.activeIn(target) }) }.filter { it.items.isNotEmpty() },
        items = items.filter { it.activeIn(target) },
        otros = otros.filter { it.activeIn(target) },
    )

    fun toJson(): String = JSONObject().apply {
        put("version", 1)
        put("mes", mes.toString())
        put("moneda", moneda)
        tipoCambio?.let { put("tipoCambio", it) }
        put("presupuesto", presupuesto)
        put("saldoInicial", saldoInicial)
        put("feriados", JSONArray(feriados.sorted().map { it.toString() }))
        put("ingresos", JSONArray(ingresos.map { i ->
            JSONObject().apply {
                put("id", i.id); put("nombre", i.nombre); put("dia", i.dia)
                put("monto", i.monto ?: JSONObject.NULL)
                if (i.variable) put("variable", true)
                if (i.margen != 0) put("margen", i.margen)
                if (i.habilAnterior) put("habil", "anterior")
                i.cuenta?.let { put("cuenta", it) }
            }
        }))
        put("semanal", JSONArray(semanal.map { b ->
            JSONObject().apply {
                put("id", b.id); put("nombre", b.nombre)
                b.montoMes?.let { put("montoMes", it) }
                b.montoPorSemana?.let { put("montoPorSemana", it) }
                if (b.semanasExplicit) put("semanas", if (b.semanas == WeekMode.LUNES) "lunes" else "dia1")
                b.cuenta?.let { put("cuenta", it) }
                b.detalle?.let { put("detalle", it) }
            }
        }))
        put("grupos", JSONArray(grupos.map { g -> JSONObject().put("id", g.id).put("nombre", g.nombre).put("items", itemsJson(g.items)) }))
        put("items", itemsJson(items))
        put("otros", itemsJson(otros))
        wallet?.let { put("billetera", it.toJson()) }
        put("caprichosRegistro", caprichos.toJson())
    }.toString(2)

    companion object {
        /**
         * Lee el JSON de la nota (acepta la nota Markdown completa: usa su bloque ```json).
         * Alias en inglés: month, currency, exchangeRate, budget, openingBalance, holidays, income,
         * weekly, groups, extras, name, amount, day, days, until, after, paidBefore, account…
         * Lanza excepción si el JSON es inválido o falta "mes".
         */
        fun parse(raw: String): FinancePlan {
            val o = JSONObject(NoteJson.extract(raw).trim())
            val mes = o.str("mes", "month")?.let { runCatching { YearMonth.parse(it) }.getOrNull() }
                ?: throw IllegalArgumentException("Falta «mes» (AAAA-MM)")
            val plan = FinancePlan(
                mes = mes,
                moneda = o.str("moneda", "currency") ?: "PEN",
                tipoCambio = o.num("tipoCambio", "exchangeRate", "fx"),
                presupuesto = o.num("presupuesto", "budget") ?: 0.0,
                saldoInicial = o.num("saldoInicial", "openingBalance", "initialBalance") ?: 0.0,
                feriados = o.arr("feriados", "holidays").strings().mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSet(),
                ingresos = o.arr("ingresos", "income", "incomes").objects().map(::parseIncome),
                semanal = o.arr("semanal", "weekly").objects().map(::parseBag),
                grupos = o.arr("grupos", "groups").objects().map { g ->
                    val nombre = g.str("nombre", "name") ?: "Grupo"
                    Group(g.str("id") ?: slug(nombre), nombre, g.arr("items").objects().map(::parseItem))
                },
                items = o.arr("items").objects().map(::parseItem),
                otros = o.arr("otros", "extras", "others").objects().map(::parseItem),
                wallet = WalletConfig.find(o),
                caprichos = WhimConfig.parse(o.optJSONObject("caprichosRegistro")),
            )
            val hasUsd = (plan.items + plan.otros + plan.grupos.flatMap { it.items }).any { it.isUsd }
            require(!hasUsd || plan.tipoCambio != null) { "Hay montos en USD pero falta «tipoCambio»" }
            return plan
        }

        private fun parseIncome(o: JSONObject): Income {
            val nombre = o.str("nombre", "name") ?: "Ingreso"
            return Income(
                id = o.str("id") ?: slug(nombre),
                nombre = nombre,
                dia = o.int("dia", "day") ?: 1,
                monto = o.num("monto", "amount"),
                variable = o.optBoolean("variable", false),
                margen = o.int("margen", "margin") ?: 0,
                habilAnterior = o.str("habil", "businessDay")?.lowercase() in setOf("anterior", "previous", "before"),
                cuenta = o.str("cuenta", "account"),
            )
        }

        private fun parseBag(o: JSONObject): WeeklyBag {
            val nombre = o.str("nombre", "name") ?: "Semanal"
            return WeeklyBag(
                id = o.str("id") ?: slug(nombre),
                nombre = nombre,
                montoMes = o.num("montoMes", "monthlyAmount", "amountPerMonth"),
                montoPorSemana = o.num("montoPorSemana", "weeklyAmount", "amountPerWeek"),
                semanas = if (o.str("semanas", "weeks")?.lowercase() in setOf("lunes", "monday")) WeekMode.LUNES else WeekMode.DIA1,
                semanasExplicit = o.str("semanas", "weeks") != null,
                cuenta = o.str("cuenta", "account"),
                detalle = o.str("detalle", "detail"),
            )
        }

        private fun parseItem(o: JSONObject): Item {
            val nombre = o.str("nombre", "name") ?: "Pago"
            return Item(
                id = o.str("id") ?: slug(nombre),
                nombre = nombre,
                monto = o.num("monto", "amount") ?: 0.0,
                moneda = o.str("moneda", "currency")?.uppercase() ?: "PEN",
                dia = o.int("dia", "day"),
                dias = o.arr("dias", "days").let { a -> (0 until a.length()).mapNotNull { a.optInt(it, -1).takeIf { d -> d in 1..31 } } },
                hasta = o.str("hasta", "until")?.let { runCatching { YearMonth.parse(it) }.getOrNull() },
                despuesDe = o.str("despuesDe", "after"),
                pagadoAntes = o.optBoolean("pagadoAntes", o.optBoolean("paidBefore", false)),
                cuenta = o.str("cuenta", "account"),
            )
        }

        private fun itemsJson(items: List<Item>) = JSONArray(items.map { i ->
            JSONObject().apply {
                put("id", i.id); put("nombre", i.nombre); put("monto", i.monto)
                if (i.isUsd) put("moneda", "USD")
                i.dia?.let { put("dia", it) }
                if (i.dias.isNotEmpty()) put("dias", JSONArray(i.dias))
                i.hasta?.let { put("hasta", it.toString()) }
                i.despuesDe?.let { put("despuesDe", it) }
                if (i.pagadoAntes) put("pagadoAntes", true)
                i.cuenta?.let { put("cuenta", it) }
            }
        })

        fun slug(s: String): String =
            Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
                .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "x" }

        private fun JSONObject.str(vararg keys: String): String? = keys.firstNotNullOfOrNull { k ->
            if (has(k) && !isNull(k)) optString(k, "").trim().takeIf { it.isNotEmpty() } else null
        }

        private fun JSONObject.num(vararg keys: String): Double? = keys.firstNotNullOfOrNull { k ->
            if (has(k) && !isNull(k)) {
                when (val v = opt(k)) {
                    is Number -> v.toDouble()
                    is String -> v.replace(" ", "").replace(',', '.').toDoubleOrNull()
                    else -> null
                }
            } else null
        }

        private fun JSONObject.int(vararg keys: String): Int? = num(*keys)?.toInt()

        private fun JSONObject.arr(vararg keys: String): JSONArray =
            keys.firstNotNullOfOrNull { optJSONArray(it) } ?: JSONArray()

        private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
        private fun JSONArray.strings(): List<String> = (0 until length()).map { optString(it) }
    }
}
