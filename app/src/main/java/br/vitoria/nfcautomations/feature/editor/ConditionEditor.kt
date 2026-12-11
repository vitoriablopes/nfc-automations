package br.vitoria.nfcautomations.feature.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.automation.engine.Compare
import br.vitoria.nfcautomations.automation.engine.ConditionEvaluator
import br.vitoria.nfcautomations.core.model.ChoiceOption
import br.vitoria.nfcautomations.core.model.Condition
import br.vitoria.nfcautomations.integration.android.Permissions
import br.vitoria.nfcautomations.ui.components.ChoiceField

private val OPS = Compare.operators.map { ChoiceOption(it.first, it.second) }
private val NUM_OPS = OPS.filter { it.value in setOf("eq", "ne", "gt", "ge", "lt", "le") }

fun defaultCondition(type: String): Condition = when (type) {
    "time_between" -> Condition(type, mapOf("start" to "06:00", "end" to "12:00"))
    "weekday" -> Condition(type, mapOf("days" to "1,2,3,4,5"))
    "date_between" -> Condition(type, mapOf("start" to "", "end" to ""))
    "variable" -> Condition(type, mapOf("name" to "", "op" to "eq", "value" to ""))
    "compare" -> Condition(type, mapOf("left" to "", "op" to "eq", "right" to ""))
    "last_result" -> Condition(type, mapOf("value" to "success"))
    "http_status" -> Condition(type, mapOf("var" to "http", "op" to "eq", "value" to "200"))
    "battery" -> Condition(type, mapOf("op" to "lt", "value" to "20"))
    "charging" -> Condition(type, mapOf("value" to "true"))
    "connectivity" -> Condition(type, mapOf("value" to "wifi"))
    "wifi_ssid" -> Condition(type, mapOf("op" to "eq", "value" to ""))
    "bluetooth" -> Condition(type, mapOf("value" to ""))
    "app_installed" -> Condition(type, mapOf("package" to ""))
    "permission" -> Condition(type, mapOf("key" to Permissions.NOTIFICATIONS))
    "timer_running" -> Condition(type, mapOf("name" to "Temporizador"))
    "last_execution" -> Condition(type, mapOf("op" to "within", "minutes" to "60"))
    "and", "or" -> Condition(type, children = listOf(defaultCondition("time_between")))
    "not" -> Condition(type, children = listOf(defaultCondition("time_between")))
    else -> Condition(type)
}

/** Editor recursivo de condições (SE / E / OU / NÃO). */
@Composable
fun ConditionEditor(cond: Condition, variables: List<Pair<String, String>>, depth: Int = 0, onChange: (Condition) -> Unit) {
    val c = LocalContext.current.appContainer
    Surface(
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        color = if (depth % 2 == 0) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Column(Modifier.padding(10.dp)) {
            ChoiceField("Tipo de condição", cond.type, ConditionEvaluator.TYPES.map { ChoiceOption(it.first, it.second) }) { t ->
                if (t != cond.type) onChange(defaultCondition(t))
            }
            val p = cond.params
            fun set(k: String, v: String) = onChange(cond.copy(params = p + (k to v)))
            @Composable
            fun field(k: String, label: String) = TextWithVars(label, p[k] ?: "", null, variables, { set(k, it) })
            when (cond.type) {
                "time_between" -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 4.dp)) { OutlinedTextField(p["start"] ?: "", { set("start", it) }, label = { Text("De (HH:mm)") }, singleLine = true) }
                    Column(Modifier.weight(1f).padding(start = 4.dp)) { OutlinedTextField(p["end"] ?: "", { set("end", it) }, label = { Text("Até (HH:mm)") }, singleLine = true) }
                }
                "weekday" -> WeekdayPicker(p["days"] ?: "") { set("days", it) }
                "date_between" -> { field("start", "De (dd/mm/aaaa, opcional)"); field("end", "Até (dd/mm/aaaa, opcional)") }
                "variable" -> {
                    ChoiceField("Variável", p["name"] ?: "", variables.map { ChoiceOption(it.first, it.first) } + ChoiceOption(p["name"] ?: "", p["name"] ?: "")) { set("name", it) }
                    OutlinedTextField(p["name"] ?: "", { set("name", it) }, label = { Text("…ou digite o nome") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    ChoiceField("Operador", p["op"] ?: "eq", OPS) { set("op", it) }
                    if (p["op"] !in setOf("empty", "not_empty")) field("value", "Valor")
                }
                "compare" -> { field("left", "Valor 1"); ChoiceField("Operador", p["op"] ?: "eq", OPS) { set("op", it) }; field("right", "Valor 2") }
                "last_result" -> ChoiceField("Resultado", p["value"] ?: "success", listOf(ChoiceOption("success", "Sucesso"), ChoiceOption("failure", "Falha"))) { set("value", it) }
                "http_status" -> {
                    field("var", "Variável de saída da requisição (ex.: http)")
                    ChoiceField("Operador", p["op"] ?: "eq", NUM_OPS) { set("op", it) }
                    field("value", "Status (ex.: 200)")
                }
                "battery" -> { ChoiceField("Operador", p["op"] ?: "lt", NUM_OPS) { set("op", it) }; field("value", "Nível (%)") }
                "charging" -> ChoiceField("Estado", p["value"] ?: "true", listOf(ChoiceOption("true", "Carregando"), ChoiceOption("false", "Não carregando"))) { set("value", it) }
                "connectivity" -> ChoiceField("Conexão", p["value"] ?: "wifi", listOf(
                    ChoiceOption("wifi", "Wi-Fi"), ChoiceOption("cellular", "Dados móveis"), ChoiceOption("any", "Qualquer"), ChoiceOption("none", "Sem conexão"),
                )) { set("value", it) }
                "wifi_ssid" -> {
                    ChoiceField("Operador", p["op"] ?: "eq", OPS) { set("op", it) }; field("value", "Nome da rede")
                    Text("Requer permissão de localização (exigência do Android para ler o nome da rede).", style = MaterialTheme.typography.bodySmall)
                }
                "bluetooth" -> { field("value", "Nome do dispositivo (vazio = qualquer)"); Text("Requer a permissão Dispositivos próximos.", style = MaterialTheme.typography.bodySmall) }
                "app_installed" -> field("package", "Pacote (ex.: com.spotify.music)")
                "permission" -> ChoiceField("Permissão", p["key"] ?: "", Permissions.all.map { ChoiceOption(it.key, it.name) }) { set("key", it) }
                "timer_running" -> field("name", "Nome do temporizador/cronômetro")
                "last_execution" -> {
                    val autos by c.automations.all.collectAsState(initial = emptyList())
                    ChoiceField("Automação", p["automationId"] ?: "", listOf(ChoiceOption("", "Esta automação")) + autos.map { ChoiceOption(it.id, it.name) }) { set("automationId", it) }
                    ChoiceField("Condição", p["op"] ?: "within", listOf(ChoiceOption("within", "Executada nos últimos…"), ChoiceOption("not_within", "Não executada nos últimos…"))) { set("op", it) }
                    field("minutes", "Minutos")
                }
                "and", "or" -> {
                    cond.children.forEachIndexed { i, ch ->
                        ConditionEditor(ch, variables, depth + 1) { n -> onChange(cond.copy(children = cond.children.toMutableList().also { it[i] = n })) }
                        if (cond.children.size > 1) TextButton(onClick = { onChange(cond.copy(children = cond.children.filterIndexed { j, _ -> j != i })) }) { Text("Remover condição") }
                    }
                    TextButton(onClick = { onChange(cond.copy(children = cond.children + defaultCondition("time_between"))) }) { Text("＋ Adicionar condição") }
                }
                "not" -> {
                    val ch = cond.children.firstOrNull() ?: defaultCondition("time_between")
                    ConditionEditor(ch, variables, depth + 1) { n -> onChange(cond.copy(children = listOf(n))) }
                }
                else -> Unit
            }
            Text(ConditionEvaluator.describe(cond), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
        }
    }
}
