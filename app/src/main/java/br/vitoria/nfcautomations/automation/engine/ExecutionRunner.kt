package br.vitoria.nfcautomations.automation.engine

import br.vitoria.nfcautomations.core.model.ActionStep
import br.vitoria.nfcautomations.core.model.ErrorMode
import br.vitoria.nfcautomations.core.model.IfStep
import br.vitoria.nfcautomations.core.model.ParallelStep
import br.vitoria.nfcautomations.core.model.RepeatMode
import br.vitoria.nfcautomations.core.model.RepeatStep
import br.vitoria.nfcautomations.core.model.Step
import br.vitoria.nfcautomations.core.model.StopStatus
import br.vitoria.nfcautomations.core.model.StopStep
import br.vitoria.nfcautomations.core.model.SubAutomationStep
import br.vitoria.nfcautomations.core.model.WaitMode
import br.vitoria.nfcautomations.core.model.WaitStep
import br.vitoria.nfcautomations.core.model.newId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.coroutineContext

data class ExecutionOutcome(val executionId: String, val status: ExecutionStatus, val message: String)

/** Exclusão mútua entre ações que disputam o mesmo recurso (interface, áudio, configurações). */
class ResourceLocks {
    private val locks = ConcurrentHashMap<String, Mutex>()
    suspend fun <T> withLock(group: String?, block: suspend () -> T): T {
        if (group == null) return block()
        return locks.getOrPut(group) { Mutex() }.withLock { block() }
    }
}

private class StopSignal(val status: StopStatus, message: String) : Exception(message)
private class StepFailure(val status: ExecutionStatus, message: String) : Exception(message)
private class UserCancelled(message: String) : Exception(message)

/**
 * Executa o fluxo de uma automação. Não depende de Android: todas as dependências
 * externas chegam por interfaces, o que permite testes unitários com serviços falsos.
 */
class ExecutionRunner(
    private val automations: AutomationLookup,
    private val registry: ActionRegistry,
    private val variables: VariableStore,
    private val recorder: ExecutionRecorder,
    private val device: DeviceState,
    private val interaction: UserInteraction,
    private val clock: Clock,
    private val limitsProvider: () -> EngineLimits,
    private val locks: ResourceLocks = ResourceLocks(),
    /** Escopo para subautomações disparadas sem aguardar. */
    private val backgroundScope: CoroutineScope? = null,
    /** Chamado ao fim de cada execução (gatilho "término de outra automação"). */
    private val onFinished: (suspend (AutomationDef, ExecutionOutcome) -> Unit)? = null,
) {

    suspend fun run(
        def: AutomationDef,
        trigger: TriggerInfo,
        executionId: String = newId(),
        depth: Int = 0,
        callStack: Set<String> = emptySet(),
    ): ExecutionOutcome {
        val limits = limitsProvider()
        val startedAt = clock.now()
        val ctx = ExecutionContext(
            executionId, def, trigger, variables, device, clock, depth,
            callStack + def.id, startedAt, recorder,
        )
        recorder.onStart(executionId, def, trigger, startedAt)
        recorder.onStatus(executionId, ExecutionStatus.RUNNING)
        ctx.log(LogKind.INFO, "Iniciada: ${trigger.label}")

        var message = ""
        val status: ExecutionStatus = try {
            val timeout = def.timeoutMs.coerceIn(1_000L, limits.maxExecutionMs)
            withTimeout(timeout) {
                val pre = def.precondition
                if (pre != null && !ConditionEvaluator(ctx).evaluate(pre)) {
                    message = "Condição inicial não satisfeita: ${ConditionEvaluator.describe(pre)}"
                    ctx.log(LogKind.SKIPPED, message)
                    ExecutionStatus.SKIPPED
                } else {
                    runSteps(def.flow.steps, ctx)
                    if (ctx.partial) ExecutionStatus.PARTIAL else ExecutionStatus.COMPLETED
                }
            }
        } catch (e: StopSignal) {
            message = e.message.orEmpty()
            ctx.log(if (e.status == StopStatus.SUCCESS) LogKind.INFO else LogKind.ERROR, "Fluxo encerrado" + if (message.isNotBlank()) ": $message" else "")
            if (e.status == StopStatus.FAILURE) ExecutionStatus.FAILED
            else if (ctx.partial) ExecutionStatus.PARTIAL else ExecutionStatus.COMPLETED
        } catch (e: StepFailure) {
            message = e.message.orEmpty()
            e.status
        } catch (e: UserCancelled) {
            message = e.message.orEmpty()
            ctx.log(LogKind.WARNING, message)
            ExecutionStatus.CANCELLED
        } catch (e: TimeoutCancellationException) {
            message = "Tempo limite da automação atingido"
            ctx.log(LogKind.ERROR, message)
            ExecutionStatus.FAILED
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                ctx.log(LogKind.WARNING, "Execução cancelada")
                recorder.onFinish(executionId, ExecutionStatus.CANCELLED, clock.now(), "Cancelada")
            }
            throw e
        } catch (e: Exception) {
            message = "Erro inesperado: ${e.message ?: e::class.java.simpleName}"
            ctx.log(LogKind.ERROR, message)
            ExecutionStatus.FAILED
        }

        val endedAt = clock.now()
        if (message.isBlank()) message = status.label
        ctx.log(
            if (status == ExecutionStatus.COMPLETED || status == ExecutionStatus.SKIPPED) LogKind.INFO else LogKind.WARNING,
            "Automação ${status.label.lowercase()} em ${formatDuration(endedAt - startedAt)}",
        )
        recorder.onFinish(executionId, status, endedAt, message)
        val outcome = ExecutionOutcome(executionId, status, message)
        try { onFinished?.invoke(def, outcome) } catch (_: Exception) { }
        return outcome
    }

    private suspend fun runSteps(steps: List<Step>, ctx: ExecutionContext) {
        for (step in steps) {
            coroutineContext.ensureActive()
            if (!step.enabled) {
                ctx.log(LogKind.SKIPPED, "Bloco desativado: ${stepTitle(step)}", step.id)
                continue
            }
            ctx.stepsRun.incrementAndGet()
            when (step) {
                is ActionStep -> runAction(step, ctx)
                is IfStep -> runIf(step, ctx)
                is RepeatStep -> runRepeat(step, ctx)
                is WaitStep -> runWait(step, ctx)
                is StopStep -> throw StopSignal(step.status, ctx.interpolateText(step.message))
                is ParallelStep -> coroutineScope {
                    ctx.log(LogKind.INFO, "Execução paralela de ${step.branches.size} ramos", step.id)
                    step.branches.map { branch -> async { runSteps(branch, ctx) } }.awaitAll()
                }
                is SubAutomationStep -> runSub(step.automationId, step.waitForCompletion, ctx, step.id)
            }
        }
    }

    private fun stepTitle(step: Step): String = step.label ?: when (step) {
        is ActionStep -> registry.definition(step.type)?.name ?: step.type
        is IfStep -> "Condição"
        is RepeatStep -> "Repetição"
        is WaitStep -> "Espera"
        is StopStep -> "Encerrar"
        is ParallelStep -> "Paralelo"
        is SubAutomationStep -> "Subautomação"
    }

    private suspend fun runIf(step: IfStep, ctx: ExecutionContext) {
        val eval = ConditionEvaluator(ctx)
        step.branches.forEachIndexed { i, branch ->
            if (eval.evaluate(branch.condition)) {
                ctx.log(LogKind.INFO, (if (i == 0) "SE" else "SENÃO SE") + " verdadeiro: ${ConditionEvaluator.describe(branch.condition)}", step.id)
                runSteps(branch.steps, ctx)
                return
            }
        }
        if (step.elseSteps.isNotEmpty()) ctx.log(LogKind.INFO, "SENÃO: nenhuma condição verdadeira", step.id)
        else ctx.log(LogKind.SKIPPED, "Nenhuma condição verdadeira", step.id)
        runSteps(step.elseSteps, ctx)
    }

    private suspend fun runRepeat(step: RepeatStep, ctx: ExecutionContext) {
        val max = minOf(step.maxIterations.coerceAtLeast(1), limitsProvider().maxIterations)
        val eval = ConditionEvaluator(ctx)
        var i = 0
        when (step.mode) {
            RepeatMode.COUNT -> {
                val requested = ctx.interpolateText(step.count).trim().toDoubleOrNull()?.toInt() ?: 0
                val n = requested.coerceIn(0, max)
                if (requested > max) ctx.log(LogKind.WARNING, "Repetições limitadas a $max", step.id)
                while (i < n) {
                    ctx.locals["loop.index"] = i.toString()
                    ctx.locals["loop.count"] = (i + 1).toString()
                    runSteps(step.steps, ctx)
                    i++
                }
            }
            RepeatMode.WHILE -> {
                val cond = step.condition ?: return
                while (eval.evaluate(cond)) {
                    if (i >= max) {
                        ctx.log(LogKind.WARNING, "Limite de $max repetições atingido; laço interrompido", step.id)
                        ctx.partial = true
                        break
                    }
                    ctx.locals["loop.index"] = i.toString()
                    ctx.locals["loop.count"] = (i + 1).toString()
                    runSteps(step.steps, ctx)
                    i++
                }
            }
        }
        ctx.log(LogKind.INFO, "Repetição concluída ($i vezes)", step.id)
    }

    private suspend fun runWait(step: WaitStep, ctx: ExecutionContext) {
        ctx.status(ExecutionStatus.WAITING)
        when (step.mode) {
            WaitMode.DURATION -> {
                val secs = ctx.interpolateText(step.seconds).replace(',', '.').toDoubleOrNull() ?: 0.0
                ctx.log(LogKind.INFO, "Aguardando ${formatDuration((secs * 1000).toLong())}", step.id)
                delay((secs * 1000).toLong().coerceAtLeast(0))
            }
            WaitMode.UNTIL_TIME -> {
                val target = ConditionEvaluator.parseTime(ctx.interpolateText(step.time))
                if (target == null) {
                    ctx.log(LogKind.ERROR, "Horário inválido: ${step.time}", step.id)
                } else {
                    val now = ctx.now()
                    var next = now.with(target).withSecond(0).withNano(0)
                    if (!next.isAfter(now)) next = next.plusDays(1)
                    val ms = Duration.between(now, next).toMillis()
                    ctx.log(LogKind.INFO, "Aguardando até ${target} (${formatDuration(ms)})", step.id)
                    delay(ms)
                }
            }
            WaitMode.UNTIL_CONDITION -> {
                val cond = step.condition
                if (cond != null) {
                    val eval = ConditionEvaluator(ctx)
                    val ok = withTimeoutOrNull(step.timeoutSeconds.coerceAtLeast(1) * 1000) {
                        while (!eval.evaluate(cond)) delay(step.pollSeconds.coerceAtLeast(1) * 1000)
                        true
                    } ?: false
                    if (!ok) {
                        ctx.log(LogKind.WARNING, "Condição não satisfeita dentro do tempo limite", step.id)
                        ctx.partial = true
                    } else ctx.log(LogKind.INFO, "Condição satisfeita", step.id)
                }
            }
        }
        ctx.status(ExecutionStatus.RUNNING)
    }

    private suspend fun runSub(automationId: String, wait: Boolean, ctx: ExecutionContext, stepId: String?) {
        val limits = limitsProvider()
        if (automationId.isBlank()) throw StepFailure(ExecutionStatus.FAILED, "Subautomação não selecionada")
        if (automationId in ctx.callStack) throw StepFailure(ExecutionStatus.FAILED, "Ciclo de subautomações detectado")
        if (ctx.depth + 1 > limits.maxSubDepth) throw StepFailure(ExecutionStatus.FAILED, "Profundidade máxima de subautomações atingida")
        val sub = automations.find(automationId) ?: throw StepFailure(ExecutionStatus.FAILED, "Subautomação não encontrada")
        val trig = TriggerInfo(TriggerInfo.SUBAUTOMATION, "Subautomação de ${ctx.automation.name}", ctx.trigger.tagId, ctx.trigger.tagName)
        if (!wait && backgroundScope != null) {
            ctx.log(LogKind.INFO, "Subautomação iniciada sem aguardar: ${sub.name}", stepId)
            backgroundScope.launch { run(sub, trig, depth = ctx.depth + 1, callStack = ctx.callStack) }
            return
        }
        ctx.log(LogKind.INFO, "Executando subautomação: ${sub.name}", stepId)
        val out = run(sub, trig, depth = ctx.depth + 1, callStack = ctx.callStack)
        ctx.locals["sub.status"] = out.status.name.lowercase()
        when (out.status) {
            ExecutionStatus.COMPLETED, ExecutionStatus.SKIPPED -> ctx.log(LogKind.VERIFIED, "Subautomação concluída: ${sub.name}", stepId)
            ExecutionStatus.PARTIAL -> { ctx.partial = true; ctx.log(LogKind.WARNING, "Subautomação concluída parcialmente", stepId) }
            else -> throw StepFailure(ExecutionStatus.FAILED, "Subautomação ${sub.name}: ${out.message}")
        }
    }

    private suspend fun runAction(step: ActionStep, ctx: ExecutionContext) {
        val def = registry.definition(step.type)
        val executor = registry.executor(step.type)
        val title = step.label ?: def?.name ?: step.type
        if (def == null || executor == null) {
            handleFailure(step, ctx, ActionResult.failed("Tipo de ação desconhecido: ${step.type}"), title)
            return
        }

        if (step.requireConfirmation) {
            ctx.status(ExecutionStatus.WAITING_USER)
            val ok = interaction.confirm(ctx.executionId, "Confirmar ação", "Executar \"$title\" na automação ${ctx.automation.name}?")
            ctx.status(ExecutionStatus.RUNNING)
            if (!ok) throw UserCancelled("Ação \"$title\" não confirmada pelo usuário")
        }

        // Interpolação conforme o contexto de cada parâmetro (URL, JSON, cabeçalho...).
        val specs = def.params.associateBy { it.key }
        val raw = def.withDefaults(step.params)
        val missing = mutableSetOf<String>()
        val params = raw.mapValues { (k, v) ->
            val r = ctx.interpolate(v, specs[k]?.escape ?: br.vitoria.nfcautomations.core.model.EscapeMode.PLAIN)
            missing += r.missing
            r.text
        }
        if (missing.isNotEmpty()) ctx.log(LogKind.WARNING, "Variáveis sem valor em \"$title\": ${missing.joinToString()}", step.id)

        val call = ActionCall(ctx, step, params, def)
        var attempt = 0
        var askCount = 0
        while (true) {
            coroutineContext.ensureActive()
            val timeout = step.timeoutMs ?: def.timeoutMs ?: limitsProvider().defaultActionTimeoutMs
            val result = try {
                locks.withLock(def.resourceGroup) {
                    if (timeout <= 0) executor.execute(call)
                    else withTimeoutOrNull(timeout) { executor.execute(call) }
                        ?: ActionResult.failed("Tempo limite da ação (${formatDuration(timeout)})")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ActionResult.failed(e.message ?: e::class.java.simpleName)
            }

            ctx.lastResult = result
            step.outputVar?.takeIf { it.isNotBlank() }?.let { name ->
                ctx.locals[name] = result.main ?: result.message
                result.outputs.forEach { (k, v) -> ctx.locals["$name.$k"] = v }
            }

            if (result.ok) {
                val kind = when (result.outcome) {
                    Outcome.VERIFIED -> LogKind.VERIFIED
                    Outcome.REQUESTED -> LogKind.REQUESTED
                    Outcome.SKIPPED -> LogKind.SKIPPED
                    else -> LogKind.INFO
                }
                ctx.log(kind, "$title — ${result.message}", step.id)
                return
            }

            ctx.log(LogKind.ERROR, "$title — ${result.outcome.label}: ${result.message}", step.id)
            val policy = step.onError
            when (policy.mode) {
                ErrorMode.RETRY -> if (attempt < policy.retries.coerceIn(0, 10)) {
                    attempt++
                    ctx.log(LogKind.INFO, "Nova tentativa ${attempt}/${policy.retries}", step.id)
                    delay(policy.retryDelayMs.coerceIn(0, 60_000))
                    continue
                }
                ErrorMode.ASK_USER -> if (askCount < 5) {
                    askCount++
                    ctx.status(ExecutionStatus.WAITING_USER)
                    val decision = interaction.onError(ctx.executionId, "Falha em \"$title\"", result.message)
                    ctx.status(ExecutionStatus.RUNNING)
                    when (decision) {
                        ErrorDecision.RETRY -> continue
                        ErrorDecision.CONTINUE -> {
                            ctx.partial = true
                            ctx.log(LogKind.WARNING, "Usuário escolheu continuar", step.id)
                            return
                        }
                        ErrorDecision.STOP -> Unit
                    }
                }
                else -> Unit
            }
            handleFailure(step, ctx, result, title)
            return
        }
    }

    private suspend fun handleFailure(step: ActionStep, ctx: ExecutionContext, result: ActionResult, title: String) {
        val policy = step.onError
        val failStatus = if (result.outcome == Outcome.BLOCKED_PERMISSION) ExecutionStatus.BLOCKED_PERMISSION else ExecutionStatus.FAILED
        when (policy.mode) {
            ErrorMode.CONTINUE -> {
                ctx.partial = true
                ctx.log(LogKind.WARNING, "Erro ignorado; continuando", step.id)
            }
            ErrorMode.FALLBACK -> {
                ctx.partial = true
                ctx.log(LogKind.INFO, "Executando ação alternativa", step.id)
                runSteps(policy.fallbackSteps, ctx)
            }
            ErrorMode.RECOVERY_AUTOMATION -> {
                ctx.partial = true
                val id = policy.recoveryAutomationId
                if (id.isNullOrBlank()) throw StepFailure(failStatus, "$title: ${result.message}")
                runSub(id, true, ctx, step.id)
            }
            else -> throw StepFailure(failStatus, "$title: ${result.message}")
        }
    }

    companion object {
        fun formatDuration(ms: Long): String {
            val s = ms / 1000
            return when {
                ms < 1000 -> "${ms} ms"
                s < 60 -> "${s}s"
                s < 3600 -> "${s / 60}min ${s % 60}s"
                else -> "${s / 3600}h ${(s % 3600) / 60}min"
            }
        }
    }
}
