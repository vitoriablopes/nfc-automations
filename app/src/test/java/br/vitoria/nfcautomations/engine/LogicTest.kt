package br.vitoria.nfcautomations.engine

import br.vitoria.nfcautomations.automation.engine.*
import br.vitoria.nfcautomations.core.model.*
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class LogicTest {
    @Test fun interpolationEscaping() {
        val vars = mapOf("nome" to "Ana \"B\"", "base" to "https://api.x.com", "q" to "a b&c", "h" to "x\r\nEvil: 1")
        assertEquals("{\"n\":\"Ana \\\"B\\\"\"}", Interpolator.interpolate("{\"n\":\"\${nome}\"}", EscapeMode.JSON) { vars[it] }.text)
        assertEquals("https://api.x.com/s?q=a%20b%26c", Interpolator.interpolate("\${base}/s?q=\${q}", EscapeMode.URL) { vars[it] }.text)
        assertEquals("x Evil: 1", Interpolator.interpolate("\${h}", EscapeMode.HEADER) { vars[it] }.text)
        val r = Interpolator.interpolate("oi \${faltando} \${x|default:7} \${nome|upper|raw}", EscapeMode.PLAIN) { vars[it] }
        assertEquals("oi  7 ANA \"B\"", r.text)
        assertEquals(listOf("faltando"), r.missing)
        assertEquals("literal \${x}", Interpolator.interpolate("literal \$\${x}", EscapeMode.PLAIN) { null }.text)
    }

    @Test fun mathExpressions() {
        assertEquals(14.0, MathExpression.evaluate("2 + 3 * 4"), 1e-9)
        assertEquals(20.0, MathExpression.evaluate("(2 + 3) * 4"), 1e-9)
        assertEquals(2.5, MathExpression.evaluate("5 / 2"), 1e-9)
        assertEquals(3.5, MathExpression.evaluate("1,5 + 2"), 1e-9)
        assertEquals(7.0, MathExpression.evaluate("max(1, 7, 3)"), 1e-9)
        assertEquals(-4.0, MathExpression.evaluate("-(2*2)"), 1e-9)
        assertEquals("45", MathExpression.format(45.0))
        assertThrows(MathExpression.ParseException::class.java) { MathExpression.evaluate("2 +") }
        assertThrows(MathExpression.ParseException::class.java) { MathExpression.evaluate("1/0") }
        assertThrows(MathExpression.ParseException::class.java) { MathExpression.evaluate("system(1)") }
    }

    @Test fun compare() {
        assertTrue(Compare.compare("10", "gt", "9"))
        assertTrue(Compare.compare("abc", "contains", "B"))
        assertTrue(Compare.compare("2,5", "eq", "2.5"))
        assertFalse(Compare.compare("", "not_empty", null))
    }

    @Test fun jsonPath() {
        val j = """{"data":{"items":[{"name":"A"},{"name":"B"}],"ok":true,"n":3}}"""
        assertEquals("B", JsonPath.extract(j, "data.items[1].name"))
        assertEquals("B", JsonPath.extract(j, "data.items[-1].name"))
        assertEquals("true", JsonPath.extract(j, "data.ok"))
        assertNull(JsonPath.extract(j, "data.zzz"))
        assertNull(JsonPath.extract("nao é json", "a"))
    }

    @Test fun debounce() {
        val clock = FakeClock(0)
        val gate = TriggerGate(clock)
        val cfg = TriggerGate.Config(minIntervalMs = 3000, maxPerWindow = 2, windowMs = 60_000)
        assertTrue(gate.tryPass("t", cfg))
        clock.nowMs = 1000; assertFalse(gate.tryPass("t", cfg))
        clock.nowMs = 4000; assertTrue(gate.tryPass("t", cfg))
        clock.nowMs = 8000; assertFalse(gate.tryPass("t", cfg)) // limite por janela
        clock.nowMs = 70_000; assertTrue(gate.tryPass("t", cfg))
        assertTrue(gate.tryPass("outra", cfg))
    }

    @Test fun tagPlanner() {
        val ids = listOf("iniciar", "encerrar")
        val p1 = TagDispatchPlanner.plan(TagBehavior.ALTERNATE, ids, 0) { true } as TagPlan.Run
        assertEquals(listOf("iniciar"), p1.automationIds)
        val p2 = TagDispatchPlanner.plan(TagBehavior.ALTERNATE, ids, p1.nextCycleIndex!!) { true } as TagPlan.Run
        assertEquals(listOf("encerrar"), p2.automationIds)
        val p3 = TagDispatchPlanner.plan(TagBehavior.ALTERNATE, ids, p2.nextCycleIndex!!) { true } as TagPlan.Run
        assertEquals(listOf("iniciar"), p3.automationIds)
        assertTrue(TagDispatchPlanner.plan(TagBehavior.MENU, ids, 0) { true } is TagPlan.Menu)
        val f = TagDispatchPlanner.plan(TagBehavior.FIRST_MATCHING, ids, 0) { it == "encerrar" } as TagPlan.Run
        assertEquals(listOf("encerrar"), f.automationIds)
        assertTrue(TagDispatchPlanner.plan(TagBehavior.ALL_IN_ORDER, emptyList(), 0) { true } is TagPlan.NoAction)
    }

    @Test fun flowSerializationRoundTrip() {
        val flow = Flow(listOf(
            ActionStep(type = "audio.set_volume", params = mapOf("percent" to "35"), onError = ErrorPolicy(ErrorMode.FALLBACK, fallbackSteps = listOf(StopStep()))),
            IfStep(branches = listOf(ConditionalBranch(Condition("and", children = listOf(Condition("weekday", mapOf("days" to "1,2")))), listOf(WaitStep())))),
            RepeatStep(steps = listOf(ParallelStep(branches = listOf(listOf(SubAutomationStep(automationId = "x")), emptyList())))),
        ))
        val json = Json { encodeDefaults = false; ignoreUnknownKeys = true }
        val text = json.encodeToString(Flow.serializer(), flow)
        assertEquals(flow, json.decodeFromString(Flow.serializer(), text))
        assertEquals(1, flow.steps.countActions())
        assertEquals(setOf("x"), flow.steps.referencedAutomations())
    }

    @Test fun definitionValidation() {
        val d = ActionDefinition("x", "X", ActionCategory.DATA, "", "", params = listOf(
            ParamSpec("n", "Número", ParamType.INTEGER, required = true, min = 0, max = 100),
            ParamSpec("mode", "Modo", ParamType.CHOICE, default = "a", options = choices("a" to "A", "b" to "B")),
            ParamSpec("extra", "Extra", required = true, visibleWhenKey = "mode", visibleWhenValues = setOf("b")),
        ))
        assertTrue(d.validate(mapOf("n" to "50")).isEmpty())
        assertEquals(1, d.validate(mapOf("n" to "500")).size)
        assertEquals(1, d.validate(mapOf("n" to "5", "mode" to "b")).size)
        assertTrue(d.validate(mapOf("n" to "\${v}")).isEmpty())
    }
}
