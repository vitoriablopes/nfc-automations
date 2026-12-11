package br.vitoria.nfcautomations.automation.engine

import br.vitoria.nfcautomations.core.model.Condition
import br.vitoria.nfcautomations.core.model.EscapeMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Estado de uma execução: variáveis locais, contexto do gatilho e acesso às demais variáveis. */
class ExecutionContext(
    val executionId: String,
    val automation: AutomationDef,
    val trigger: TriggerInfo,
    val variables: VariableStore,
    val device: DeviceState,
    val clock: Clock,
    val depth: Int,
    val callStack: Set<String>,
    val startedAt: Long,
    private val recorder: ExecutionRecorder,
) {
    val locals: MutableMap<String, String> = ConcurrentHashMap()

    @Volatile var lastResult: ActionResult? = null

    /** Alguma falha foi tratada (continuar/alternativa): resultado final "parcial". */
    @Volatile var partial: Boolean = false

    val stepsRun = java.util.concurrent.atomic.AtomicInteger(0)

    suspend fun log(kind: LogKind, message: String, stepId: String? = null) =
        recorder.log(executionId, clock.now(), kind, message, stepId)

    suspend fun status(s: ExecutionStatus) = recorder.onStatus(executionId, s)

    fun now(): ZonedDateTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(clock.now()), clock.zone())

    /** Resolve um nome de variável: locais → contexto → globais → persistentes. */
    fun lookup(name: String): String? {
        locals[name]?.let { return it }
        contextVar(name)?.let { return it }
        variables.get(VarScope.GLOBAL, name)?.let { return it }
        return variables.get(VarScope.PERSISTENT, name)
    }

    fun interpolate(text: String, mode: EscapeMode = EscapeMode.PLAIN): Interpolator.Result =
        Interpolator.interpolate(text, mode, ::lookup)

    fun interpolateText(text: String): String = interpolate(text).text

    private fun contextVar(name: String): String? {
        val now = now()
        return when (name) {
            "tag.id" -> trigger.tagId
            "tag.name" -> trigger.tagName
            "automation.id" -> automation.id
            "automation.name" -> automation.name
            "execution.id" -> executionId
            "trigger.type" -> trigger.type
            "trigger.label" -> trigger.label
            "date" -> now.toLocalDate().toString()
            "date.br" -> now.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
            "time" -> now.format(DateTimeFormatter.ofPattern("HH:mm"))
            "time.seconds" -> now.format(DateTimeFormatter.ofPattern("HH:mm:ss"))
            "datetime" -> now.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
            "timestamp" -> clock.now().toString()
            "weekday" -> now.dayOfWeek.getDisplayName(TextStyle.FULL, Locale("pt", "BR"))
            "weekday.number" -> now.dayOfWeek.value.toString()
            "hour" -> now.hour.toString()
            "minute" -> now.minute.toString()
            "battery" -> device.batteryLevel()?.toString()
            "charging" -> device.isCharging()?.toString()
            "last.status" -> lastResult?.outcome?.name?.lowercase()
            "last.message" -> lastResult?.message
            "last.output" -> lastResult?.main
            else -> trigger.extra[name.removePrefix("trigger.")]?.takeIf { name.startsWith("trigger.") }
        }
    }

    companion object {
        /** Variáveis de contexto disponíveis no seletor do editor. */
        val CONTEXT_VARIABLES = listOf(
            "tag.id" to "Identificador da tag",
            "tag.name" to "Nome da tag",
            "automation.id" to "Identificador da automação",
            "automation.name" to "Nome da automação",
            "execution.id" to "Identificador da execução",
            "trigger.type" to "Tipo de gatilho",
            "date" to "Data (aaaa-mm-dd)",
            "date.br" to "Data (dd/mm/aaaa)",
            "time" to "Horário (HH:mm)",
            "datetime" to "Data e hora ISO",
            "timestamp" to "Milissegundos desde 1970",
            "weekday" to "Dia da semana",
            "battery" to "Nível da bateria (%)",
            "charging" to "Carregando (true/false)",
            "last.status" to "Resultado da ação anterior",
            "last.message" to "Mensagem da ação anterior",
            "last.output" to "Saída da ação anterior",
            "loop.index" to "Índice da repetição (0, 1, ...)",
        )
    }
}

/** Avaliação de condições. Parâmetros aceitam variáveis. */
class ConditionEvaluator(private val ctx: ExecutionContext) {

    fun evaluate(c: Condition): Boolean {
        val p = c.params.mapValues { ctx.interpolateText(it.value) }
        return when (c.type) {
            "always" -> true
            "never" -> false
            "and" -> c.children.all { evaluate(it) }
            "or" -> c.children.any { evaluate(it) }
            "not" -> c.children.firstOrNull()?.let { !evaluate(it) } ?: true
            "time_between" -> timeBetween(p["start"] ?: "00:00", p["end"] ?: "23:59")
            "weekday" -> {
                val days = (p["days"] ?: "").split(',', ' ', ';').mapNotNull { it.trim().toIntOrNull() }.toSet()
                ctx.now().dayOfWeek.value in days
            }
            "date_between" -> {
                val today = ctx.now().toLocalDate()
                val start = p["start"]?.takeIf { it.isNotBlank() }?.let { parseDate(it) }
                val end = p["end"]?.takeIf { it.isNotBlank() }?.let { parseDate(it) }
                (start == null || !today.isBefore(start)) && (end == null || !today.isAfter(end))
            }
            "battery" -> Compare.compare(ctx.device.batteryLevel()?.toString(), p["op"] ?: "lt", p["value"])
            "charging" -> ctx.device.isCharging() == ((p["value"] ?: "true") == "true")
            "connectivity" -> {
                val net = ctx.device.connectivity()
                when (val want = p["value"] ?: "any") {
                    "any" -> net.isNotEmpty() && "none" !in net
                    "none" -> net.isEmpty() || "none" in net
                    else -> want in net
                }
            }
            "wifi_ssid" -> Compare.compare(ctx.device.wifiSsid(), p["op"] ?: "eq", p["value"])
            "bluetooth" -> {
                val want = p["value"] ?: ""
                val devices = ctx.device.bluetoothDevices() ?: emptyList()
                if (want.isBlank()) devices.isNotEmpty() else devices.any { it.contains(want, ignoreCase = true) }
            }
            "variable" -> Compare.compare(ctx.lookup(p["name"] ?: ""), p["op"] ?: "eq", p["value"])
            "compare" -> Compare.compare(p["left"], p["op"] ?: "eq", p["right"])
            "last_result" -> {
                val ok = ctx.lastResult?.ok ?: true
                if ((p["value"] ?: "success") == "success") ok else !ok
            }
            "http_status" -> {
                val v = p["var"]?.ifBlank { null } ?: "http"
                Compare.compare(ctx.lookup("$v.status"), p["op"] ?: "eq", p["value"])
            }
            "app_installed" -> ctx.device.isAppInstalled(p["package"] ?: "")
            "permission" -> ctx.device.hasPermission(p["key"] ?: "")
            "timer_running" -> ctx.device.isTimerRunning(p["name"] ?: "")
            "last_execution" -> {
                val last = ctx.device.lastExecutionAt(p["automationId"] ?: ctx.automation.id)
                val minutes = p["minutes"]?.toLongOrNull() ?: 60
                val within = last != null && ctx.clock.now() - last <= minutes * 60_000
                if ((p["op"] ?: "within") == "within") within else !within
            }
            else -> false
        }
    }

    private fun parseDate(s: String): LocalDate? = try {
        if (s.contains('/')) LocalDate.parse(s, DateTimeFormatter.ofPattern("dd/MM/yyyy")) else LocalDate.parse(s)
    } catch (_: Exception) { null }

    private fun timeBetween(start: String, end: String): Boolean {
        val s = parseTime(start) ?: return false
        val e = parseTime(end) ?: return false
        val now = ctx.now().toLocalTime()
        return if (!s.isAfter(e)) !now.isBefore(s) && now.isBefore(e)
        else !now.isBefore(s) || now.isBefore(e) // atravessa a meia-noite
    }

    companion object {
        fun parseTime(s: String): LocalTime? = try {
            val parts = s.trim().replace('h', ':').trimEnd(':').split(':')
            LocalTime.of(parts[0].toInt(), parts.getOrNull(1)?.takeIf { it.isNotBlank() }?.toInt() ?: 0)
        } catch (_: Exception) { null }

        /** Descrição legível de uma condição (para os cartões do editor). */
        fun describe(c: Condition): String {
            val p = c.params
            fun op(o: String?) = Compare.operators.firstOrNull { it.first == o }?.second ?: (o ?: "")
            return when (c.type) {
                "always" -> "Sempre"
                "never" -> "Nunca"
                "and" -> c.children.joinToString(" E ") { "(${describe(it)})" }.ifEmpty { "E (vazio)" }
                "or" -> c.children.joinToString(" OU ") { "(${describe(it)})" }.ifEmpty { "OU (vazio)" }
                "not" -> "NÃO (" + (c.children.firstOrNull()?.let { describe(it) } ?: "") + ")"
                "time_between" -> "Horário entre ${p["start"]} e ${p["end"]}"
                "weekday" -> "Dia da semana: " + (p["days"] ?: "").split(',').mapNotNull { it.trim().toIntOrNull() }
                    .joinToString { listOf("", "seg", "ter", "qua", "qui", "sex", "sáb", "dom").getOrElse(it) { "?" } }
                "date_between" -> "Data entre ${p["start"] ?: "…"} e ${p["end"] ?: "…"}"
                "battery" -> "Bateria ${op(p["op"])} ${p["value"]}%"
                "charging" -> if (p["value"] == "false") "Não está carregando" else "Está carregando"
                "connectivity" -> "Conectividade: ${p["value"]}"
                "wifi_ssid" -> "Wi-Fi ${op(p["op"])} ${p["value"]}"
                "bluetooth" -> "Bluetooth conectado: ${p["value"]?.ifBlank { "qualquer" }}"
                "variable" -> "${p["name"]} ${op(p["op"])} ${p["value"] ?: ""}"
                "compare" -> "${p["left"]} ${op(p["op"])} ${p["right"] ?: ""}"
                "last_result" -> if (p["value"] == "failure") "Ação anterior falhou" else "Ação anterior teve sucesso"
                "http_status" -> "Status HTTP ${op(p["op"])} ${p["value"]}"
                "app_installed" -> "App instalado: ${p["package"]}"
                "permission" -> "Permissão concedida: ${p["key"]}"
                "timer_running" -> "Temporizador ativo: ${p["name"]}"
                "last_execution" -> (if (p["op"] == "not_within") "Não executada" else "Executada") + " nos últimos ${p["minutes"]} min"
                else -> c.type
            }
        }

        val TYPES = listOf(
            "time_between" to "Horário atual",
            "weekday" to "Dia da semana",
            "date_between" to "Data",
            "variable" to "Variável",
            "compare" to "Comparar valores",
            "last_result" to "Resultado da ação anterior",
            "http_status" to "Resultado de requisição HTTP",
            "battery" to "Nível da bateria",
            "charging" to "Carregamento",
            "connectivity" to "Conectividade",
            "wifi_ssid" to "Rede Wi-Fi conectada",
            "bluetooth" to "Dispositivo Bluetooth conectado",
            "app_installed" to "Aplicativo disponível",
            "permission" to "Permissão concedida",
            "timer_running" to "Temporizador ativo",
            "last_execution" to "Última execução",
            "and" to "Grupo E",
            "or" to "Grupo OU",
            "not" to "NÃO",
            "always" to "Sempre",
        )
    }
}
