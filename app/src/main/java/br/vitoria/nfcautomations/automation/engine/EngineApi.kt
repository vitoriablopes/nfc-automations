package br.vitoria.nfcautomations.automation.engine

import br.vitoria.nfcautomations.core.model.ActionDefinition
import br.vitoria.nfcautomations.core.model.ActionStep
import br.vitoria.nfcautomations.core.model.Condition
import br.vitoria.nfcautomations.core.model.Flow
import java.time.ZoneId

/** Informações sobre o gatilho que iniciou uma execução. */
data class TriggerInfo(
    val type: String,
    val label: String,
    val tagId: String? = null,
    val tagName: String? = null,
    val extra: Map<String, String> = emptyMap(),
) {
    companion object {
        const val NFC = "nfc"
        const val MANUAL = "manual"
        const val SHORTCUT = "shortcut"
        const val SCHEDULE = "schedule"
        const val TIMER_END = "timer_end"
        const val AUTOMATION_END = "automation_end"
        const val SUBAUTOMATION = "subautomation"
        const val TEST = "test"
    }
}

/** Visão da automação usada pelo motor (independente do banco de dados). */
data class AutomationDef(
    val id: String,
    val name: String,
    val flow: Flow,
    val timeoutMs: Long = 2 * 60 * 60 * 1000L,
    val precondition: Condition? = null,
)

fun interface AutomationLookup {
    suspend fun find(id: String): AutomationDef?
}

enum class Outcome(val label: String) {
    VERIFIED("verificada"),
    REQUESTED("solicitada ao sistema"),
    SUCCESS("concluída"),
    SKIPPED("ignorada"),
    FAILED("falhou"),
    BLOCKED_PERMISSION("bloqueada por permissão"),
}

data class ActionResult(
    val outcome: Outcome,
    val message: String,
    val outputs: Map<String, String> = emptyMap(),
    /** Valor principal gravado na variável de saída. */
    val main: String? = null,
) {
    val ok: Boolean get() = outcome != Outcome.FAILED && outcome != Outcome.BLOCKED_PERMISSION

    companion object {
        fun verified(msg: String, outputs: Map<String, String> = emptyMap(), main: String? = null) = ActionResult(Outcome.VERIFIED, msg, outputs, main)
        fun requested(msg: String, outputs: Map<String, String> = emptyMap(), main: String? = null) = ActionResult(Outcome.REQUESTED, msg, outputs, main)
        fun success(msg: String, outputs: Map<String, String> = emptyMap(), main: String? = null) = ActionResult(Outcome.SUCCESS, msg, outputs, main)
        fun skipped(msg: String) = ActionResult(Outcome.SKIPPED, msg)
        fun failed(msg: String, outputs: Map<String, String> = emptyMap()) = ActionResult(Outcome.FAILED, msg, outputs)
        fun blocked(msg: String) = ActionResult(Outcome.BLOCKED_PERMISSION, msg)
    }
}

/** Chamada de uma ação: parâmetros já interpolados e com valores padrão aplicados. */
class ActionCall(
    val ctx: ExecutionContext,
    val step: ActionStep,
    val params: Map<String, String>,
    val definition: ActionDefinition,
) {
    fun str(key: String): String = params[key] ?: ""
    fun strOrNull(key: String): String? = params[key]?.takeIf { it.isNotBlank() }
    fun int(key: String, def: Int): Int = params[key]?.trim()?.toDoubleOrNull()?.toInt() ?: def
    fun long(key: String, def: Long): Long = params[key]?.trim()?.toDoubleOrNull()?.toLong() ?: def
    fun double(key: String, def: Double): Double = params[key]?.trim()?.replace(',', '.')?.toDoubleOrNull() ?: def
    fun bool(key: String, def: Boolean = false): Boolean = when (params[key]?.trim()?.lowercase()) {
        "true", "1", "sim", "yes", "on" -> true
        "false", "0", "não", "nao", "no", "off" -> false
        else -> def
    }

    /** Linhas "chave=valor" (ou "chave: valor"). */
    fun keyValues(key: String): List<Pair<String, String>> = parseKeyValueLines(params[key] ?: "")
}

fun parseKeyValueLines(text: String): List<Pair<String, String>> = text.lines()
    .map { it.trim() }
    .filter { it.isNotEmpty() && !it.startsWith("#") }
    .mapNotNull { line ->
        val i = line.indexOfFirst { it == '=' || it == ':' }
        if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
    }

fun interface ActionExecutor {
    suspend fun execute(call: ActionCall): ActionResult
}

interface ActionRegistry {
    fun definition(type: String): ActionDefinition?
    fun executor(type: String): ActionExecutor?
    fun definitions(): List<ActionDefinition>
}

enum class LogKind { INFO, VERIFIED, REQUESTED, WARNING, ERROR, SKIPPED }

enum class ExecutionStatus(val label: String, val finished: Boolean) {
    PENDING("Pendente", false),
    RUNNING("Em execução", false),
    WAITING("Aguardando", false),
    WAITING_USER("Aguardando interação do usuário", false),
    PAUSED("Pausada", false),
    COMPLETED("Concluída", true),
    PARTIAL("Concluída parcialmente", true),
    SKIPPED("Ignorada", true),
    FAILED("Falhou", true),
    CANCELLED("Cancelada", true),
    INTERRUPTED("Interrompida pelo sistema", true),
    BLOCKED_PERMISSION("Bloqueada por permissão", true),
}

interface ExecutionRecorder {
    suspend fun onStart(executionId: String, automation: AutomationDef, trigger: TriggerInfo, startedAt: Long)
    suspend fun onStatus(executionId: String, status: ExecutionStatus)
    suspend fun log(executionId: String, ts: Long, kind: LogKind, message: String, stepId: String? = null)
    suspend fun onFinish(executionId: String, status: ExecutionStatus, endedAt: Long, message: String)
}

enum class VarScope(val label: String) { LOCAL("Local"), GLOBAL("Global"), PERSISTENT("Persistente") }

/** Variáveis globais (memória) e persistentes (banco). Locais ficam no [ExecutionContext]. */
interface VariableStore {
    fun get(scope: VarScope, name: String): String?
    suspend fun set(scope: VarScope, name: String, value: String)
    suspend fun delete(scope: VarScope, name: String)
    fun all(scope: VarScope): Map<String, String>
}

/** Estado do aparelho usado por condições e variáveis de contexto. */
interface DeviceState {
    fun batteryLevel(): Int?
    fun isCharging(): Boolean?
    fun connectivity(): Set<String>
    fun wifiSsid(): String?
    fun bluetoothDevices(): List<String>?
    fun isAppInstalled(pkg: String): Boolean
    fun hasPermission(key: String): Boolean
    fun isTimerRunning(name: String): Boolean
    fun lastExecutionAt(automationId: String): Long?
}

enum class ErrorDecision { RETRY, CONTINUE, STOP }

/** Interação com o usuário durante a execução (diálogo no app ou notificação). */
interface UserInteraction {
    suspend fun confirm(executionId: String, title: String, message: String): Boolean
    suspend fun choose(executionId: String, title: String, options: List<String>): Int?
    suspend fun input(executionId: String, title: String, hint: String): String?
    suspend fun onError(executionId: String, title: String, message: String): ErrorDecision
}

interface Clock {
    fun now(): Long
    fun zone(): ZoneId

    companion object {
        val SYSTEM = object : Clock {
            override fun now() = System.currentTimeMillis()
            override fun zone(): ZoneId = ZoneId.systemDefault()
        }
    }
}

data class EngineLimits(
    val maxIterations: Int = 1000,
    val maxExecutionMs: Long = 6 * 60 * 60 * 1000L,
    val defaultActionTimeoutMs: Long = 60_000L,
    val maxSubDepth: Int = 8,
)
