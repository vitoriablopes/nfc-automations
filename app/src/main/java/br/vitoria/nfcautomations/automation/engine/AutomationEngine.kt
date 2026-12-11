package br.vitoria.nfcautomations.automation.engine

import br.vitoria.nfcautomations.core.model.newId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** O que fazer quando a automação é acionada de novo durante uma execução. */
enum class ConcurrencyPolicy(val label: String) {
    IGNORE_NEW("Ignorar nova solicitação"),
    CANCEL_PREVIOUS("Cancelar execução anterior"),
    QUEUE("Colocar em fila"),
    PARALLEL("Permitir execução paralela"),
}

data class RunningExecution(
    val executionId: String,
    val automationId: String,
    val automationName: String,
    val triggerLabel: String,
    val startedAt: Long,
)

sealed class StartResult {
    data class Started(val executionId: String, val completion: CompletableDeferred<ExecutionOutcome>) : StartResult()
    data class Ignored(val reason: String) : StartResult()
}

/**
 * Coordena execuções: política de concorrência por automação, cancelamento e lista
 * de execuções ativas (exibida na interface e usada para manter o serviço em primeiro plano).
 */
class AutomationEngine(
    private val runner: ExecutionRunner,
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.SYSTEM,
) {
    private val jobs = ConcurrentHashMap<String, Job>()
    private val byAutomation = ConcurrentHashMap<String, MutableSet<String>>()
    private val queues = ConcurrentHashMap<String, Mutex>()
    private val _running = MutableStateFlow<List<RunningExecution>>(emptyList())
    val running: StateFlow<List<RunningExecution>> = _running.asStateFlow()

    fun start(def: AutomationDef, trigger: TriggerInfo, policy: ConcurrencyPolicy): StartResult {
        val active = byAutomation[def.id]?.toList().orEmpty()
        if (active.isNotEmpty()) {
            when (policy) {
                ConcurrencyPolicy.IGNORE_NEW -> return StartResult.Ignored("\"${def.name}\" já está em execução; nova solicitação ignorada")
                ConcurrencyPolicy.CANCEL_PREVIOUS -> active.forEach { cancel(it) }
                ConcurrencyPolicy.QUEUE, ConcurrencyPolicy.PARALLEL -> Unit
            }
        }
        val id = newId()
        val completion = CompletableDeferred<ExecutionOutcome>()
        val info = RunningExecution(id, def.id, def.name, trigger.label, clock.now())
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val outcome = if (policy == ConcurrencyPolicy.QUEUE) {
                    queues.getOrPut(def.id) { Mutex() }.withLock { runner.run(def, trigger, id) }
                } else runner.run(def, trigger, id)
                completion.complete(outcome)
            } catch (e: Throwable) {
                completion.complete(ExecutionOutcome(id, ExecutionStatus.CANCELLED, "Cancelada"))
                throw e
            } finally {
                jobs.remove(id)
                byAutomation[def.id]?.remove(id)
                _running.update { list -> list.filterNot { it.executionId == id } }
            }
        }
        jobs[id] = job
        byAutomation.getOrPut(def.id) { ConcurrentHashMap.newKeySet() }.add(id)
        _running.update { it + info }
        job.start()
        return StartResult.Started(id, completion)
    }

    fun cancel(executionId: String) {
        jobs[executionId]?.cancel()
    }

    fun cancelAll() {
        jobs.values.forEach { it.cancel() }
    }

    fun isRunning(automationId: String) = byAutomation[automationId]?.isNotEmpty() == true
}

/**
 * Prevenção de execuções repetidas (debounce) por chave (ex.: id da tag).
 * - intervalo mínimo entre disparos;
 * - limite de disparos por janela de tempo.
 */
class TriggerGate(private val clock: Clock = Clock.SYSTEM) {
    private val history = ConcurrentHashMap<String, ArrayDeque<Long>>()

    data class Config(val minIntervalMs: Long = 3000, val maxPerWindow: Int = 0, val windowMs: Long = 60_000)

    @Synchronized
    fun tryPass(key: String, config: Config): Boolean {
        val now = clock.now()
        val q = history.getOrPut(key) { ArrayDeque() }
        val last = q.lastOrNull()
        if (last != null && now - last < config.minIntervalMs) return false
        while (q.isNotEmpty() && now - q.first() > maxOf(config.windowMs, config.minIntervalMs)) q.removeFirst()
        if (config.maxPerWindow > 0 && q.size >= config.maxPerWindow) return false
        q.addLast(now)
        return true
    }

    @Synchronized
    fun reset(key: String) { history.remove(key) }
}

/** Como uma tag escolhe o que executar quando está associada a várias automações. */
enum class TagBehavior(val label: String, val description: String) {
    ALL_IN_ORDER("Todas, em ordem", "Executa cada automação associada, na ordem definida"),
    ALTERNATE("Alternar", "Cada leitura executa a próxima automação da lista (1ª, 2ª, ..., volta à 1ª)"),
    FIRST_MATCHING("Primeira cuja condição é satisfeita", "Usa a condição inicial de cada automação (ex.: horário)"),
    MENU("Menu de seleção", "Pergunta qual automação executar"),
}

sealed class TagPlan {
    data class Run(val automationIds: List<String>, val nextCycleIndex: Int? = null) : TagPlan()
    data class Menu(val automationIds: List<String>) : TagPlan()
    data class NoAction(val reason: String) : TagPlan()
}

/** Decide quais automações uma leitura de tag deve executar. Puro (testável). */
object TagDispatchPlanner {
    fun plan(
        behavior: TagBehavior,
        orderedAutomationIds: List<String>,
        cycleIndex: Int,
        preconditionPasses: (String) -> Boolean,
    ): TagPlan {
        if (orderedAutomationIds.isEmpty()) return TagPlan.NoAction("Nenhuma automação ativa associada a esta tag")
        return when (behavior) {
            TagBehavior.ALL_IN_ORDER -> TagPlan.Run(orderedAutomationIds)
            TagBehavior.ALTERNATE -> {
                val idx = Math.floorMod(cycleIndex, orderedAutomationIds.size)
                TagPlan.Run(listOf(orderedAutomationIds[idx]), (idx + 1) % orderedAutomationIds.size)
            }
            TagBehavior.FIRST_MATCHING -> orderedAutomationIds.firstOrNull(preconditionPasses)
                ?.let { TagPlan.Run(listOf(it)) } ?: TagPlan.NoAction("Nenhuma automação com condição satisfeita")
            TagBehavior.MENU -> if (orderedAutomationIds.size == 1) TagPlan.Run(orderedAutomationIds) else TagPlan.Menu(orderedAutomationIds)
        }
    }
}
