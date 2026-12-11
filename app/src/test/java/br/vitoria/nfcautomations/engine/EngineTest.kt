package br.vitoria.nfcautomations.engine

import br.vitoria.nfcautomations.automation.engine.*
import br.vitoria.nfcautomations.core.model.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import org.junit.Assert.*
import org.junit.Test

class EngineTest {

    @Test fun linearFlowCompletes() = runTest {
        val h = Harness()
        val out = h.run(h.def(ActionStep(type = "test.ok"), ActionStep(type = "test.ok")))
        assertEquals(ExecutionStatus.COMPLETED, out.status)
        assertEquals(2, h.registry.calls.size)
    }

    @Test fun failureStopsByDefault() = runTest {
        val h = Harness()
        val out = h.run(h.def(ActionStep(type = "test.fail"), ActionStep(type = "test.ok")))
        assertEquals(ExecutionStatus.FAILED, out.status)
        assertEquals(1, h.registry.calls.size)
    }

    @Test fun continuePolicyGivesPartial() = runTest {
        val h = Harness()
        val out = h.run(h.def(ActionStep(type = "test.fail", onError = ErrorPolicy(ErrorMode.CONTINUE)), ActionStep(type = "test.ok")))
        assertEquals(ExecutionStatus.PARTIAL, out.status)
        assertEquals(2, h.registry.calls.size)
    }

    @Test fun retryPolicyRetries() = runTest {
        val h = Harness()
        h.registry.failuresBeforeSuccess = 2
        val out = h.run(h.def(ActionStep(type = "test.flaky", onError = ErrorPolicy(ErrorMode.RETRY, retries = 3, retryDelayMs = 10))))
        assertEquals(ExecutionStatus.COMPLETED, out.status)
        assertEquals(3, h.registry.calls.size)
    }

    @Test fun fallbackRuns() = runTest {
        val h = Harness()
        val out = h.run(h.def(ActionStep(type = "test.fail", onError = ErrorPolicy(ErrorMode.FALLBACK, fallbackSteps = listOf(ActionStep(type = "test.echo", params = mapOf("value" to "alt")))))))
        assertEquals(ExecutionStatus.PARTIAL, out.status)
        assertEquals("test.echo", h.registry.calls.last().first)
    }

    @Test fun disabledStepIsSkipped() = runTest {
        val h = Harness()
        h.run(h.def(ActionStep(type = "test.fail", enabled = false), ActionStep(type = "test.ok")))
        assertEquals(listOf("test.ok"), h.registry.calls.map { it.first })
    }

    @Test fun ifElseChoosesBranchByVariable() = runTest {
        val h = Harness()
        h.vars.set(VarScope.GLOBAL, "modo", "noite")
        val step = IfStep(
            branches = listOf(
                ConditionalBranch(Condition("variable", mapOf("name" to "modo", "op" to "eq", "value" to "dia")), listOf(ActionStep(type = "test.echo", params = mapOf("value" to "dia")))),
                ConditionalBranch(Condition("variable", mapOf("name" to "modo", "op" to "eq", "value" to "noite")), listOf(ActionStep(type = "test.echo", params = mapOf("value" to "noite")))),
            ),
            elseSteps = listOf(ActionStep(type = "test.echo", params = mapOf("value" to "senao"))),
        )
        h.run(h.def(step))
        assertEquals("noite", h.registry.calls.single().second["value"])
    }

    @Test fun timeConditionSelectsMorningPlaylist() = runTest {
        val h = Harness()
        // 1_700_000_000_000 = 2023-11-14 19:13 em São Paulo
        val step = IfStep(
            branches = listOf(
                ConditionalBranch(Condition("time_between", mapOf("start" to "06:00", "end" to "12:00")), listOf(ActionStep(type = "test.echo", params = mapOf("value" to "matinal")))),
                ConditionalBranch(Condition("time_between", mapOf("start" to "12:00", "end" to "18:00")), listOf(ActionStep(type = "test.echo", params = mapOf("value" to "trabalho")))),
            ),
            elseSteps = listOf(ActionStep(type = "test.echo", params = mapOf("value" to "relaxante"))),
        )
        h.run(h.def(step))
        assertEquals("relaxante", h.registry.calls.single().second["value"])
    }

    @Test fun repeatCountIsLimited() = runTest {
        val h = Harness()
        h.run(h.def(RepeatStep(count = "1000", maxIterations = 1000, steps = listOf(ActionStep(type = "test.ok")))))
        assertEquals(50, h.registry.calls.size) // limite global do Harness
    }

    @Test fun whileLoopStopsAtLimit() = runTest {
        val h = Harness()
        val out = h.run(h.def(RepeatStep(mode = RepeatMode.WHILE, condition = Condition("always"), maxIterations = 5, steps = listOf(ActionStep(type = "test.ok")))))
        assertEquals(5, h.registry.calls.size)
        assertEquals(ExecutionStatus.PARTIAL, out.status)
    }

    @Test fun interpolationUsesContextAndOutputs() = runTest {
        val h = Harness()
        h.run(h.def(
            ActionStep(type = "test.echo", params = mapOf("value" to "abc"), outputVar = "r"),
            ActionStep(type = "test.echo", params = mapOf("value" to "\${r}-\${tag.name}", "url" to "https://x.com/?q=\${tag.name} 1")),
        ))
        val last = h.registry.calls.last().second
        assertEquals("abc-Mesa", last["value"])
        assertEquals("https://x.com/?q=Mesa 1", last["url"])
    }

    @Test fun stopStepEnds() = runTest {
        val h = Harness()
        val out = h.run(h.def(StopStep(status = StopStatus.FAILURE, message = "fim"), ActionStep(type = "test.ok")))
        assertEquals(ExecutionStatus.FAILED, out.status)
        assertTrue(h.registry.calls.isEmpty())
    }

    @Test fun preconditionSkips() = runTest {
        val h = Harness()
        val out = h.run(h.def(ActionStep(type = "test.ok"), pre = Condition("never")))
        assertEquals(ExecutionStatus.SKIPPED, out.status)
    }

    @Test fun confirmationDeclinedCancels() = runTest {
        val h = Harness()
        h.interaction.confirmAnswer = false
        val out = h.run(h.def(ActionStep(type = "test.ok", requireConfirmation = true)))
        assertEquals(ExecutionStatus.CANCELLED, out.status)
        assertTrue(h.registry.calls.isEmpty())
    }

    @Test fun subAutomationCycleIsDetected() = runTest {
        val h = Harness()
        h.def(SubAutomationStep(automationId = "a1"), id = "a2")
        val out = h.run(h.def(SubAutomationStep(automationId = "a2"), id = "a1"))
        assertEquals(ExecutionStatus.FAILED, out.status)
    }

    @Test fun parallelRunsAllBranches() = runTest {
        val h = Harness()
        h.run(h.def(ParallelStep(branches = listOf(listOf(ActionStep(type = "test.ok")), listOf(ActionStep(type = "test.ok"), ActionStep(type = "test.ok"))))))
        assertEquals(3, h.registry.calls.size)
    }

    @Test fun engineIgnoresNewWhenRunning() = runBlocking<Unit> {
        val h = Harness()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val engine = AutomationEngine(h.runner, scope, h.clock)
        val d = h.def(WaitStep(seconds = "0.5"))
        val first = engine.start(d, TriggerInfo("t", "t"), ConcurrencyPolicy.IGNORE_NEW)
        val second = engine.start(d, TriggerInfo("t", "t"), ConcurrencyPolicy.IGNORE_NEW)
        assertTrue(first is StartResult.Started)
        assertTrue(second is StartResult.Ignored)
        (first as StartResult.Started).completion.await()
    }

    @Test fun engineCancel() = runBlocking<Unit> {
        val h = Harness()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val engine = AutomationEngine(h.runner, scope, h.clock)
        val d = h.def(WaitStep(seconds = "30"), ActionStep(type = "test.ok"))
        val r = engine.start(d, TriggerInfo("t", "t"), ConcurrencyPolicy.PARALLEL) as StartResult.Started
        delay(200)
        engine.cancel(r.executionId)
        assertEquals(ExecutionStatus.CANCELLED, r.completion.await().status)
        assertTrue(h.registry.calls.isEmpty())
    }
}
