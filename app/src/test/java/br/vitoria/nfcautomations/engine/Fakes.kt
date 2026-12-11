package br.vitoria.nfcautomations.engine

import br.vitoria.nfcautomations.automation.engine.*
import br.vitoria.nfcautomations.core.model.*
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

class FakeClock(var nowMs: Long = 1_700_000_000_000L) : Clock {
    override fun now() = nowMs
    override fun zone(): ZoneId = ZoneId.of("America/Sao_Paulo")
}

class FakeVariables : VariableStore {
    val maps = VarScope.entries.associateWith { ConcurrentHashMap<String, String>() }
    override fun get(scope: VarScope, name: String) = maps[scope]!![name]
    override suspend fun set(scope: VarScope, name: String, value: String) { maps[scope]!![name] = value }
    override suspend fun delete(scope: VarScope, name: String) { maps[scope]!!.remove(name) }
    override fun all(scope: VarScope): Map<String, String> = maps[scope]!!.toMap()
}

class FakeRecorder : ExecutionRecorder {
    val logs = java.util.Collections.synchronizedList(mutableListOf<Pair<LogKind, String>>())
    val statuses = mutableListOf<ExecutionStatus>()
    var finished: ExecutionStatus? = null
    override suspend fun onStart(executionId: String, automation: AutomationDef, trigger: TriggerInfo, startedAt: Long) {}
    override suspend fun onStatus(executionId: String, status: ExecutionStatus) { statuses += status }
    override suspend fun log(executionId: String, ts: Long, kind: LogKind, message: String, stepId: String?) { logs += kind to message }
    override suspend fun onFinish(executionId: String, status: ExecutionStatus, endedAt: Long, message: String) { finished = status }
}

class FakeDevice : DeviceState {
    var battery = 80
    override fun batteryLevel() = battery
    override fun isCharging() = false
    override fun connectivity() = setOf("wifi")
    override fun wifiSsid(): String? = null
    override fun bluetoothDevices(): List<String>? = null
    override fun isAppInstalled(pkg: String) = pkg == "com.spotify.music"
    override fun hasPermission(key: String) = true
    override fun isTimerRunning(name: String) = false
    override fun lastExecutionAt(automationId: String): Long? = null
}

class FakeInteraction(var confirmAnswer: Boolean = true, var decision: ErrorDecision = ErrorDecision.STOP) : UserInteraction {
    override suspend fun confirm(executionId: String, title: String, message: String) = confirmAnswer
    override suspend fun choose(executionId: String, title: String, options: List<String>): Int? = 0
    override suspend fun input(executionId: String, title: String, hint: String): String? = "texto"
    override suspend fun onError(executionId: String, title: String, message: String) = decision
}

/** Registro de ações falsas: "test.ok", "test.fail", "test.echo" (grava param "value"), "test.count". */
class FakeRegistry : ActionRegistry {
    val calls = mutableListOf<Pair<String, Map<String, String>>>()
    var failuresBeforeSuccess = 0
    private val defs = listOf(
        ActionDefinition("test.ok", "OK", ActionCategory.DATA, "", "✅"),
        ActionDefinition("test.fail", "Falha", ActionCategory.DATA, "", "❌"),
        ActionDefinition("test.flaky", "Instável", ActionCategory.DATA, "", "⚠️"),
        ActionDefinition("test.echo", "Eco", ActionCategory.DATA, "", "🔁",
            params = listOf(ParamSpec("value", "Valor"), ParamSpec("url", "URL", escape = EscapeMode.URL))),
        ActionDefinition("test.set", "Definir", ActionCategory.DATA, "", "📝",
            params = listOf(ParamSpec("name", "Nome"), ParamSpec("value", "Valor"))),
    ).associateBy { it.type }

    override fun definition(type: String) = defs[type]
    override fun definitions() = defs.values.toList()
    override fun executor(type: String): ActionExecutor? = when (type) {
        "test.ok" -> ActionExecutor { c -> synchronized(calls) { calls += type to c.params }; ActionResult.success("ok") }
        "test.fail" -> ActionExecutor { c -> synchronized(calls) { calls += type to c.params }; ActionResult.failed("erro simulado") }
        "test.flaky" -> ActionExecutor { c ->
            synchronized(calls) { calls += type to c.params }
            if (failuresBeforeSuccess-- > 0) ActionResult.failed("instável") else ActionResult.verified("recuperada")
        }
        "test.echo" -> ActionExecutor { c -> synchronized(calls) { calls += type to c.params }; ActionResult.success("eco", main = c.str("value")) }
        "test.set" -> ActionExecutor { c -> c.ctx.locals[c.str("name")] = c.str("value"); ActionResult.success("definida") }
        else -> null
    }
}

class Harness {
    val clock = FakeClock()
    val vars = FakeVariables()
    val recorder = FakeRecorder()
    val device = FakeDevice()
    val interaction = FakeInteraction()
    val registry = FakeRegistry()
    val automations = mutableMapOf<String, AutomationDef>()
    val runner = ExecutionRunner(
        automations = { automations[it] },
        registry = registry, variables = vars, recorder = recorder, device = device,
        interaction = interaction, clock = clock, limitsProvider = { EngineLimits(maxIterations = 50) },
    )

    fun def(vararg steps: Step, id: String = "a1", pre: Condition? = null) =
        AutomationDef(id, "Teste", Flow(steps.toList()), precondition = pre).also { automations[id] = it }

    suspend fun run(d: AutomationDef) = runner.run(d, TriggerInfo(TriggerInfo.TEST, "Teste", "tag-1", "Mesa"))
}
