@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package br.vitoria.nfcautomations.feature.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.core.model.ActionCategory
import br.vitoria.nfcautomations.core.model.ActionDefinition
import br.vitoria.nfcautomations.core.model.ActionStep
import br.vitoria.nfcautomations.core.model.ChoiceOption
import br.vitoria.nfcautomations.core.model.ConditionalBranch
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
import br.vitoria.nfcautomations.integration.http.CurlParser
import br.vitoria.nfcautomations.ui.components.ChoiceField
import br.vitoria.nfcautomations.ui.components.Expandable
import br.vitoria.nfcautomations.ui.components.SwitchRow

/** Lista de blocos de controle disponíveis em "Adicionar". */
private val CONTROL_BLOCKS = listOf(
    Triple("if", "🔀", "Condição (SE / SENÃO)"),
    Triple("repeat", "🔁", "Repetir"),
    Triple("wait", "⏳", "Esperar"),
    Triple("parallel", "🔱", "Executar em paralelo"),
    Triple("sub", "🧩", "Executar outra automação"),
    Triple("stop", "⏹️", "Encerrar fluxo"),
)

fun newControlStep(kind: String): Step = when (kind) {
    "if" -> IfStep(branches = listOf(ConditionalBranch(defaultCondition("time_between"))))
    "repeat" -> RepeatStep()
    "wait" -> WaitStep()
    "parallel" -> ParallelStep()
    "sub" -> SubAutomationStep()
    else -> StopStep()
}

@Composable
fun AddStepSheet(definitions: List<ActionDefinition>, onDismiss: () -> Unit, onAdd: (Step) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    val cats = listOf<ActionCategory?>(null) + ActionCategory.entries
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Adicionar ao fluxo", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(query, { query = it }, placeholder = { Text("Pesquisar ações") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
        }
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 12.dp) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Controle") })
            ActionCategory.entries.forEachIndexed { i, c -> Tab(selected = tab == i + 1, onClick = { tab = i + 1 }, text = { Text(c.label) }) }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
            if (query.isNotBlank()) {
                definitions.filter { it.name.contains(query, true) || it.description.contains(query, true) }.forEach { d ->
                    ActionRow(d.icon, d.name, d.description) { onAdd(ActionStep(type = d.type, params = d.withDefaults(emptyMap()))) }
                }
            } else if (tab == 0) {
                CONTROL_BLOCKS.forEach { (k, icon, name) -> ActionRow(icon, name, null) { onAdd(newControlStep(k)) } }
            } else {
                val cat = cats[tab]
                definitions.filter { it.category == cat }.forEach { d ->
                    ActionRow(d.icon, d.name, d.description) { onAdd(ActionStep(type = d.type, params = d.withDefaults(emptyMap()))) }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ActionRow(icon: String, name: String, desc: String?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(icon, fontSize = 22.sp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            if (desc != null) Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Edição de um bloco. Mantém uma cópia local até "Aplicar".
 * [onEnter] navega para uma lista aninhada (ramo, corpo da repetição, ação alternativa).
 */
@Composable
fun StepEditSheet(
    initial: Step,
    vm: EditorViewModel,
    variables: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onApply: (Step) -> Unit,
    onEnter: (PathSeg) -> Unit,
) {
    val c = LocalContext.current.appContainer
    var step by remember(initial.id) { mutableStateOf(initial) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var curl by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = { onApply(step); onDismiss() }, sheetState = state) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).imePadding()) {
            when (val s = step) {
                is ActionStep -> {
                    val def = c.catalog.definition(s.type)
                    if (def == null) {
                        Text("Ação desconhecida: ${s.type}", color = MaterialTheme.colorScheme.error)
                    } else {
                        Text("${def.icon}  ${def.name}", style = MaterialTheme.typography.titleMedium)
                        Text(def.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        def.restrictions.forEach { Text("ⓘ $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp)) }
                        Spacer(Modifier.height(8.dp))
                        val values = def.withDefaults(s.params)
                        val visible = def.params.filter { it.isVisible(values) }
                        fun setParam(k: String, v: String) { step = s.copy(params = s.params + (k to v)) }
                        visible.filter { !it.advanced }.forEach { p ->
                            ParamField(p, values[p.key] ?: "", values, variables, { setParam(p.key, it) }, { k, v -> step = (step as ActionStep).let { st -> st.copy(params = st.params + (k to v)) } })
                        }
                        if (s.type == "http.request") TextButton(onClick = { curl = true }) { Text("Importar comando cURL") }
                        val adv = visible.filter { it.advanced }
                        if (adv.isNotEmpty()) Expandable("Configurações avançadas") {
                            adv.forEach { p -> ParamField(p, values[p.key] ?: "", values, variables, { setParam(p.key, it) }, { k, v -> setParam(k, v) }) }
                        }
                        val errors = def.validate(s.params)
                        errors.forEach { Text("• $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        HorizontalDivider(Modifier.padding(vertical = 10.dp))
                        Expandable("Saída, confirmação e erros") {
                            OutlinedTextField(s.label ?: "", { step = s.copy(label = it.ifBlank { null }) }, label = { Text("Nome do bloco (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(s.outputVar ?: "", { v -> step = s.copy(outputVar = v.filter { it.isLetterOrDigit() || it == '_' }.ifBlank { null }) },
                                label = { Text("Variável de saída (ex.: http)") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                            if (def.outputs.isNotEmpty()) Text("Campos: " + def.outputs.joinToString { "\${${s.outputVar ?: "saida"}.$it}" }, style = MaterialTheme.typography.bodySmall)
                            SwitchRow("Pedir confirmação antes", "Recomendado para ações irreversíveis", s.requireConfirmation) { step = s.copy(requireConfirmation = it) }
                            OutlinedTextField((s.timeoutMs?.div(1000))?.toString() ?: "", { v -> step = s.copy(timeoutMs = v.toLongOrNull()?.times(1000)) },
                                label = { Text("Tempo limite (s) — vazio = padrão") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(6.dp))
                            ChoiceField("Em caso de erro", s.onError.mode.name, listOf(
                                ChoiceOption("STOP", "Interromper automação"), ChoiceOption("CONTINUE", "Ignorar e continuar"),
                                ChoiceOption("RETRY", "Tentar novamente"), ChoiceOption("FALLBACK", "Executar ação alternativa"),
                                ChoiceOption("RECOVERY_AUTOMATION", "Executar automação de recuperação"), ChoiceOption("ASK_USER", "Perguntar ao usuário"),
                            )) { step = s.copy(onError = s.onError.copy(mode = ErrorMode.valueOf(it))) }
                            when (s.onError.mode) {
                                ErrorMode.RETRY -> {
                                    if (!def.retrySafe) Text("⚠️ Esta ação pode alterar dados externos: repita apenas se o destino for idempotente.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                    OutlinedTextField(s.onError.retries.toString(), { v -> step = s.copy(onError = s.onError.copy(retries = v.toIntOrNull()?.coerceIn(0, 10) ?: 0)) }, label = { Text("Tentativas") }, singleLine = true)
                                    OutlinedTextField((s.onError.retryDelayMs / 1000).toString(), { v -> step = s.copy(onError = s.onError.copy(retryDelayMs = (v.toLongOrNull() ?: 1) * 1000)) }, label = { Text("Intervalo (s)") }, singleLine = true)
                                }
                                ErrorMode.FALLBACK -> OutlinedButton(onClick = { onApply(step); onEnter(PathSeg.Fallback(s.id)) }) { Text("Editar ações alternativas (${s.onError.fallbackSteps.size})") }
                                ErrorMode.RECOVERY_AUTOMATION -> {
                                    val autos by c.automations.all.collectAsState(initial = emptyList())
                                    ChoiceField("Automação de recuperação", s.onError.recoveryAutomationId ?: "", autos.map { ChoiceOption(it.id, it.name) }) {
                                        step = s.copy(onError = s.onError.copy(recoveryAutomationId = it))
                                    }
                                }
                                else -> Unit
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { vm.testStep(step) }, enabled = errors.isEmpty()) { Text("Testar ação") }
                            Spacer(Modifier.weight(1f))
                            Button(onClick = { onApply(step); onDismiss() }) { Text("Aplicar") }
                        }
                    }
                }
                is IfStep -> {
                    Text("🔀 Condição", style = MaterialTheme.typography.titleMedium)
                    s.branches.forEachIndexed { i, b ->
                        Text(if (i == 0) "SE" else "SENÃO SE", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
                        ConditionEditor(b.condition, variables) { n -> step = s.copy(branches = s.branches.toMutableList().also { it[i] = b.copy(condition = n) }) }
                        Row {
                            OutlinedButton(onClick = { onApply(step); onEnter(PathSeg.IfBranch(s.id, i)) }) { Text("Editar ações (${b.steps.size})") }
                            if (s.branches.size > 1) TextButton(onClick = { step = s.copy(branches = s.branches.filterIndexed { j, _ -> j != i }) }) { Text("Remover ramo") }
                        }
                    }
                    TextButton(onClick = { step = s.copy(branches = s.branches + ConditionalBranch(defaultCondition("time_between"))) }) { Text("＋ SENÃO SE") }
                    Text("SENÃO", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    OutlinedButton(onClick = { onApply(step); onEnter(PathSeg.IfElse(s.id)) }) { Text("Editar ações do SENÃO (${s.elseSteps.size})") }
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) { Button(onClick = { onApply(step); onDismiss() }) { Text("Aplicar") } }
                }
                is RepeatStep -> {
                    Text("🔁 Repetir", style = MaterialTheme.typography.titleMedium)
                    ChoiceField("Modo", s.mode.name, listOf(ChoiceOption("COUNT", "Repetir N vezes"), ChoiceOption("WHILE", "Repetir enquanto a condição for verdadeira"))) {
                        step = s.copy(mode = RepeatMode.valueOf(it), condition = s.condition ?: defaultCondition("variable"))
                    }
                    if (s.mode == RepeatMode.COUNT) TextWithVars("Quantidade", s.count, null, variables, { step = s.copy(count = it) })
                    else s.condition?.let { cond -> ConditionEditor(cond, variables) { n -> step = s.copy(condition = n) } }
                    OutlinedTextField(s.maxIterations.toString(), { v -> step = s.copy(maxIterations = v.toIntOrNull()?.coerceIn(1, 100_000) ?: 100) },
                        label = { Text("Limite de segurança (repetições)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text("Use \${loop.index} (0, 1, 2…) dentro das ações.", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { onApply(step); onEnter(PathSeg.RepeatBody(s.id)) }, modifier = Modifier.padding(top = 8.dp)) { Text("Editar ações repetidas (${s.steps.size})") }
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) { Button(onClick = { onApply(step); onDismiss() }) { Text("Aplicar") } }
                }
                is WaitStep -> {
                    Text("⏳ Esperar", style = MaterialTheme.typography.titleMedium)
                    ChoiceField("Tipo", s.mode.name, listOf(
                        ChoiceOption("DURATION", "Por um intervalo"), ChoiceOption("UNTIL_TIME", "Até um horário"), ChoiceOption("UNTIL_CONDITION", "Até uma condição ser satisfeita"),
                    )) { step = s.copy(mode = WaitMode.valueOf(it), condition = s.condition ?: defaultCondition("variable")) }
                    when (s.mode) {
                        WaitMode.DURATION -> TextWithVars("Segundos", s.seconds, null, variables, { step = s.copy(seconds = it) })
                        WaitMode.UNTIL_TIME -> OutlinedTextField(s.time, { step = s.copy(time = it) }, label = { Text("Horário (HH:mm)") }, singleLine = true)
                        WaitMode.UNTIL_CONDITION -> {
                            s.condition?.let { cond -> ConditionEditor(cond, variables) { n -> step = s.copy(condition = n) } }
                            OutlinedTextField(s.timeoutSeconds.toString(), { v -> step = s.copy(timeoutSeconds = v.toLongOrNull() ?: 600) }, label = { Text("Tempo máximo (s)") }, singleLine = true)
                            OutlinedTextField(s.pollSeconds.toString(), { v -> step = s.copy(pollSeconds = v.toLongOrNull() ?: 5) }, label = { Text("Verificar a cada (s)") }, singleLine = true)
                        }
                    }
                    Text("Esperas longas mantêm uma notificação ativa. Para avisos em horários futuros, prefira Temporizador ou Lembrete.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) { Button(onClick = { onApply(step); onDismiss() }) { Text("Aplicar") } }
                }
                is StopStep -> {
                    Text("⏹️ Encerrar fluxo", style = MaterialTheme.typography.titleMedium)
                    ChoiceField("Resultado", s.status.name, listOf(ChoiceOption("SUCCESS", "Concluída"), ChoiceOption("FAILURE", "Falhou"))) { step = s.copy(status = StopStatus.valueOf(it)) }
                    TextWithVars("Mensagem", s.message, null, variables, { step = s.copy(message = it) })
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) { Button(onClick = { onApply(step); onDismiss() }) { Text("Aplicar") } }
                }
                is ParallelStep -> {
                    Text("🔱 Executar em paralelo", style = MaterialTheme.typography.titleMedium)
                    Text("Ramos rodam ao mesmo tempo. Ações que usam o mesmo recurso (tela, áudio, configurações) são coordenadas para não conflitar.", style = MaterialTheme.typography.bodySmall)
                    s.branches.forEachIndexed { i, b ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { onApply(step); onEnter(PathSeg.ParallelBranch(s.id, i)) }) { Text("Ramo ${i + 1} (${b.size} ações)") }
                            if (s.branches.size > 2) TextButton(onClick = { step = s.copy(branches = s.branches.filterIndexed { j, _ -> j != i }) }) { Text("Remover") }
                        }
                    }
                    TextButton(onClick = { step = s.copy(branches = s.branches + listOf(emptyList())) }) { Text("＋ Ramo") }
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) { Button(onClick = { onApply(step); onDismiss() }) { Text("Aplicar") } }
                }
                is SubAutomationStep -> {
                    Text("🧩 Executar outra automação", style = MaterialTheme.typography.titleMedium)
                    val autos by c.automations.all.collectAsState(initial = emptyList())
                    ChoiceField("Automação", s.automationId, autos.filter { it.id != vm.draft.value?.automation?.id }.map { ChoiceOption(it.id, "${it.icon} ${it.name}") }) { step = s.copy(automationId = it) }
                    SwitchRow("Aguardar terminar", "Se desligado, continua imediatamente", s.waitForCompletion) { step = s.copy(waitForCompletion = it) }
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) { Button(onClick = { onApply(step); onDismiss() }) { Text("Aplicar") } }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }

    if (curl) CurlDialog(onDismiss = { curl = false }) { r ->
        val s = step as? ActionStep ?: return@CurlDialog
        val isJson = r.headers.any { it.first.equals("content-type", true) && it.second.contains("json") }
        step = s.copy(params = s.params + mapOf(
            "method" to r.method, "url" to r.url,
            "headers" to r.headers.filterNot { it.first.equals("authorization", true) }.joinToString("\n") { "${it.first}: ${it.second}" },
            "bodyType" to if (r.body.isEmpty()) "none" else if (isJson) "json" else "text",
            (if (isJson) "bodyJson" else "bodyText") to r.body,
        ))
        curl = false
    }
}

@Composable
fun CurlDialog(onDismiss: () -> Unit, onImport: (CurlParser.Result) -> Unit) {
    var text by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Importar cURL") },
        text = {
            Column {
                OutlinedTextField(text, { text = it }, minLines = 5, modifier = Modifier.fillMaxWidth(), placeholder = { Text("curl -X POST https://… -H 'Content-Type: application/json' -d '{…}'") })
                Text("Cabeçalhos Authorization são descartados: cadastre o token como credencial.", style = MaterialTheme.typography.bodySmall)
                err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try { onImport(CurlParser.parse(text)) } catch (e: Exception) { err = e.message }
            }) { Text("Importar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
