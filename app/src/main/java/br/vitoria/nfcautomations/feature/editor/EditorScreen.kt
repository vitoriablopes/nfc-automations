@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package br.vitoria.nfcautomations.feature.editor

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavController
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.automation.engine.ConcurrencyPolicy
import br.vitoria.nfcautomations.automation.engine.ConditionEvaluator
import br.vitoria.nfcautomations.core.database.TriggerEntity
import br.vitoria.nfcautomations.core.database.TriggerType
import br.vitoria.nfcautomations.core.model.ActionStep
import br.vitoria.nfcautomations.core.model.ChoiceOption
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
import br.vitoria.nfcautomations.core.model.allActionSteps
import br.vitoria.nfcautomations.core.model.deepCopyWithNewIds
import br.vitoria.nfcautomations.core.model.isLinear
import br.vitoria.nfcautomations.core.model.newId
import br.vitoria.nfcautomations.core.model.withEnabled
import br.vitoria.nfcautomations.service.RunActivity
import br.vitoria.nfcautomations.ui.components.ChoiceField
import br.vitoria.nfcautomations.ui.components.ColorPicker
import br.vitoria.nfcautomations.ui.components.EmojiBadge
import br.vitoria.nfcautomations.ui.components.EmojiPicker
import br.vitoria.nfcautomations.ui.components.Expandable
import br.vitoria.nfcautomations.ui.components.SectionTitle
import br.vitoria.nfcautomations.ui.components.SwitchRow
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun EditorScreen(nav: NavController, id: String, template: String?, tagId: String?) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    var pickTemplate by remember { mutableStateOf(template == "__pick__") }
    val vm: EditorViewModel = viewModel(key = "editor-$id-$template-$tagId", factory = viewModelFactory {
        initializer { EditorViewModel(c, id, template?.takeIf { it != "__pick__" }, tagId) }
    })
    val draft by vm.draft.collectAsState()
    val canUndo by vm.canUndo.collectAsState()
    val canRedo by vm.canRedo.collectAsState()
    val dirty by vm.dirty.collectAsState()
    val test by vm.testResult.collectAsState()
    val path = remember { mutableStateListOf<PathSeg>() }
    var editing by remember { mutableStateOf<Step?>(null) }
    var adding by remember { mutableStateOf(false) }
    var errors by remember { mutableStateOf<List<String>>(emptyList()) }
    var confirmLeave by remember { mutableStateOf(false) }
    var showLook by remember { mutableStateOf(false) }

    val d = draft
    if (d == null) { Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(Modifier.padding(40.dp)) }; return }
    val a = d.automation
    val steps = StepPaths.listAt(a.flow.steps, path)
    val outputVars = a.flow.steps.allActionSteps().mapNotNull { it.outputVar }
    val variables = rememberVariableNames(outputVars + listOf("loop.index", "loop.count"))

    fun leave() { if (dirty) confirmLeave = true else nav.popBackStack() }
    BackHandler { if (path.isNotEmpty()) path.removeAt(path.lastIndex) else leave() }

    fun save(thenRun: Boolean = false) {
        val e = vm.validate()
        errors = e
        if (e.isNotEmpty()) { Toast.makeText(ctx, "Corrija ${e.size} pendência(s)", Toast.LENGTH_SHORT).show(); return }
        vm.save { savedId ->
            Toast.makeText(ctx, "Automação salva", Toast.LENGTH_SHORT).show()
            if (thenRun) ctx.startActivity(RunActivity.manualIntent(ctx, savedId, "Teste da automação completa"))
            else nav.popBackStack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (vm.isNew) "Nova automação" else "Editar automação", maxLines = 1) },
                navigationIcon = { IconButton(onClick = { leave() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
                actions = {
                    TextButton(onClick = { vm.undo() }, enabled = canUndo) { Text("Desfazer") }
                    IconButton(onClick = { vm.redo() }, enabled = canRedo) { Icon(Icons.Default.Refresh, "Refazer") }
                    IconButton(onClick = { save() }) { Icon(Icons.Default.Check, "Salvar") }
                },
            )
        },
    ) { pad ->
        val listState = rememberLazyListState()
        val headerCount = 3
        val reorder = rememberReorderableLazyListState(listState) { from, to ->
            val f = from.index - headerCount
            val t = to.index - headerCount
            if (f in steps.indices && t in steps.indices) vm.editSteps(path.toList()) { l -> l.toMutableList().apply { add(t, removeAt(f)) } }
        }
        LazyColumn(Modifier.fillMaxSize().padding(pad), state = listState, contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 120.dp)) {
            // 0: geral
            item(key = "general") {
                if (errors.isNotEmpty()) Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Column(Modifier.padding(12.dp)) { errors.take(8).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) } }
                }
                if (path.isEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.clickable { showLook = true }) { EmojiBadge(a.icon, a.color, 52) }
                        Spacer(Modifier.width(12.dp))
                        OutlinedTextField(a.name, { v -> vm.editAutomation { it.copy(name = v) } }, label = { Text("Nome *") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(a.description, { v -> vm.editAutomation { it.copy(description = v) } }, label = { Text("Descrição (opcional)") }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                    OutlinedTextField(a.category, { v -> vm.editAutomation { it.copy(category = v) } }, label = { Text("Categoria / pasta") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                }
            }
            // 1: gatilhos
            item(key = "triggers") { if (path.isEmpty()) TriggersSection(d.triggers, a.id, vm) }
            // 2: cabeçalho do fluxo
            item(key = "flowheader") {
                SectionTitle("Fluxo") {
                    if (path.isEmpty() && !a.flow.steps.isLinear()) Text("com blocos", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (path.isNotEmpty()) {
                    val crumbs = StepPaths.label(a.flow.steps, path) { s -> stepTitle(s, c) }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                        IconButton(onClick = { path.removeAt(path.lastIndex) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar ao nível anterior") }
                        Text(crumbs.joinToString("  ›  "), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (steps.isEmpty()) Text("Nenhuma ação ainda. Toque em \"Adicionar\".", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
            }
            items(steps, key = { it.id }) { s ->
                ReorderableItem(reorder, key = s.id) { dragging ->
                    StepCard(
                        s, c, dragging,
                        handle = { Icon(Icons.Default.Menu, "Arrastar", modifier = Modifier.draggableHandle().padding(6.dp)) },
                        onClick = { editing = s },
                        onToggle = { v -> vm.editSteps(path.toList()) { l -> l.map { if (it.id == s.id) it.withEnabled(v) else it } } },
                        onDuplicate = { vm.editSteps(path.toList()) { l -> l.flatMap { if (it.id == s.id) listOf(it, it.deepCopyWithNewIds()) else listOf(it) } } },
                        onDelete = { vm.editSteps(path.toList()) { l -> l.filterNot { it.id == s.id } } },
                        onMove = { delta ->
                            vm.editSteps(path.toList()) { l ->
                                val i = l.indexOfFirst { it.id == s.id }; val j = i + delta
                                if (i < 0 || j !in l.indices) l else l.toMutableList().apply { add(j, removeAt(i)) }
                            }
                        },
                        onTest = { vm.testStep(s) },
                        onEnter = { seg -> path.add(seg) },
                    )
                }
            }
            item(key = "add") {
                OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Adicionar ação ou bloco") }
                if (path.isEmpty()) {
                    Spacer(Modifier.size(12.dp))
                    Expandable("Opções avançadas") { AdvancedOptions(vm, variables) }
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { save(thenRun = true) }, modifier = Modifier.weight(1f)) { Icon(Icons.Default.PlayArrow, null); Text("Salvar e testar") }
                        Button(onClick = { save() }, modifier = Modifier.weight(1f)) { Text("Salvar") }
                    }
                }
            }
        }
    }

    if (adding) AddStepSheet(c.catalog.definitions(), onDismiss = { adding = false }) { st ->
        adding = false
        vm.editSteps(path.toList()) { it + st }
        editing = st
    }
    editing?.let { st ->
        StepEditSheet(
            st, vm, variables,
            onDismiss = { editing = null },
            onApply = { ns -> vm.replaceStep(path.toList(), ns) },
            onEnter = { seg -> editing = null; path.add(seg) },
        )
    }
    if (showLook) AlertDialog(
        onDismissRequest = { showLook = false },
        title = { Text("Ícone e cor") },
        text = {
            Column {
                EmojiPicker(a.icon) { e -> vm.editAutomation { it.copy(icon = e) } }
                Spacer(Modifier.size(12.dp))
                ColorPicker(a.color) { col -> vm.editAutomation { it.copy(color = col) } }
            }
        },
        confirmButton = { TextButton(onClick = { showLook = false }) { Text("OK") } },
    )
    test?.let { t ->
        AlertDialog(
            onDismissRequest = { vm.clearTest() },
            title = { Text("Teste: ${t.title}") },
            text = { LazyColumn(Modifier.heightIn(max = 360.dp)) { items(t.lines) { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp)) } } },
            confirmButton = { TextButton(onClick = { vm.clearTest() }) { Text("Fechar") } },
        )
    }
    if (confirmLeave) AlertDialog(
        onDismissRequest = { confirmLeave = false },
        title = { Text("Descartar alterações?") },
        text = { Text("As alterações não salvas serão perdidas.") },
        confirmButton = { TextButton(onClick = { confirmLeave = false; nav.popBackStack() }) { Text("Descartar", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmLeave = false; save() }) { Text("Salvar") } },
    )
    if (pickTemplate) AlertDialog(
        onDismissRequest = { pickTemplate = false },
        title = { Text("Começar com um modelo") },
        text = {
            LazyColumn(Modifier.heightIn(max = 440.dp)) {
                items(Templates.all) { t ->
                    Row(Modifier.fillMaxWidth().clickable {
                        pickTemplate = false
                        nav.navigate("editor/new?template=${t.id}") { popUpTo("editor/{id}?template={template}&tag={tag}") { inclusive = true } }
                    }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        EmojiBadge(t.icon, t.color, 36); Spacer(Modifier.width(10.dp))
                        Column { Text(t.name, style = MaterialTheme.typography.bodyLarge); Text(t.description, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { pickTemplate = false }) { Text("Em branco") } },
    )
}

fun stepTitle(s: Step, c: br.vitoria.nfcautomations.AppContainer): String = s.label ?: when (s) {
    is ActionStep -> c.catalog.definition(s.type)?.name ?: s.type
    is IfStep -> "SE " + ConditionEvaluator.describe(s.branches.firstOrNull()?.condition ?: br.vitoria.nfcautomations.core.model.Condition("always"))
    is RepeatStep -> if (s.mode == RepeatMode.COUNT) "Repetir ${s.count}×" else "Repetir enquanto…"
    is WaitStep -> when (s.mode) { WaitMode.DURATION -> "Esperar ${s.seconds}s"; WaitMode.UNTIL_TIME -> "Esperar até ${s.time}"; WaitMode.UNTIL_CONDITION -> "Esperar condição" }
    is StopStep -> if (s.status == StopStatus.SUCCESS) "Encerrar" else "Encerrar com falha"
    is ParallelStep -> "Paralelo (${s.branches.size} ramos)"
    is SubAutomationStep -> "Executar outra automação"
}

private fun stepSummary(s: Step, c: br.vitoria.nfcautomations.AppContainer): String = when (s) {
    is ActionStep -> {
        val def = c.catalog.definition(s.type)
        val vals = def?.withDefaults(s.params) ?: s.params
        def?.params?.filter { !it.advanced && it.isVisible(vals) }?.mapNotNull { p ->
            val v = vals[p.key]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val shown = p.options.firstOrNull { it.value == v }?.label ?: v
            "${p.label}: ${shown.take(40)}"
        }?.take(3)?.joinToString(" · ") ?: ""
    }
    is IfStep -> s.branches.mapIndexed { i, b -> (if (i == 0) "SE " else "SENÃO SE ") + ConditionEvaluator.describe(b.condition) + " → ${b.steps.size} ações" }.joinToString("\n") +
        if (s.elseSteps.isNotEmpty()) "\nSENÃO → ${s.elseSteps.size} ações" else ""
    is RepeatStep -> "${s.steps.size} ações · limite ${s.maxIterations}"
    is WaitStep -> ""
    is StopStep -> s.message
    is ParallelStep -> s.branches.mapIndexed { i, b -> "Ramo ${i + 1}: ${b.size} ações" }.joinToString(" · ")
    is SubAutomationStep -> if (s.waitForCompletion) "aguarda terminar" else "sem aguardar"
}

private fun stepIcon(s: Step, c: br.vitoria.nfcautomations.AppContainer) = when (s) {
    is ActionStep -> c.catalog.definition(s.type)?.icon ?: "❔"
    is IfStep -> "🔀"; is RepeatStep -> "🔁"; is WaitStep -> "⏳"; is StopStep -> "⏹️"; is ParallelStep -> "🔱"; is SubAutomationStep -> "🧩"
}

@Composable
private fun StepCard(
    s: Step, c: br.vitoria.nfcautomations.AppContainer, dragging: Boolean,
    handle: @Composable () -> Unit,
    onClick: () -> Unit, onToggle: (Boolean) -> Unit, onDuplicate: () -> Unit, onDelete: () -> Unit,
    onMove: (Int) -> Unit, onTest: () -> Unit, onEnter: (PathSeg) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val invalid = s is ActionStep && (c.catalog.definition(s.type)?.validate(s.params)?.isNotEmpty() ?: true)
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        colors = CardDefaults.cardColors(containerColor = if (dragging) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, if (invalid) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            handle()
            Text(stepIcon(s, c), fontSize = 22.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(stepTitle(s, c), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (s.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                val sum = stepSummary(s, c)
                if (sum.isNotBlank()) Text(sum, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
                if (invalid) Text("Preencha os campos obrigatórios", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                if (s is IfStep || s is RepeatStep || s is ParallelStep) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    when (s) {
                        is IfStep -> {
                            s.branches.forEachIndexed { i, _ -> AssistChip(onClick = { onEnter(PathSeg.IfBranch(s.id, i)) }, label = { Text(if (i == 0) "Ações do SE" else "SENÃO SE $i") }) }
                            AssistChip(onClick = { onEnter(PathSeg.IfElse(s.id)) }, label = { Text("SENÃO") })
                        }
                        is RepeatStep -> AssistChip(onClick = { onEnter(PathSeg.RepeatBody(s.id)) }, label = { Text("Ações repetidas") })
                        is ParallelStep -> s.branches.forEachIndexed { i, _ -> AssistChip(onClick = { onEnter(PathSeg.ParallelBranch(s.id, i)) }, label = { Text("Ramo ${i + 1}") }) }
                        else -> Unit
                    }
                }
            }
            Switch(checked = s.enabled, onCheckedChange = onToggle, modifier = Modifier.padding(horizontal = 4.dp))
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Opções") }
            DropdownMenu(menu, { menu = false }) {
                if (s is ActionStep) DropdownMenuItem(text = { Text("Testar isoladamente") }, onClick = { menu = false; onTest() })
                DropdownMenuItem(text = { Text("Mover para cima") }, onClick = { menu = false; onMove(-1) })
                DropdownMenuItem(text = { Text("Mover para baixo") }, onClick = { menu = false; onMove(1) })
                DropdownMenuItem(text = { Text("Duplicar") }, onClick = { menu = false; onDuplicate() })
                DropdownMenuItem(text = { Text("Remover", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

@Composable
private fun TriggersSection(triggers: List<TriggerEntity>, automationId: String, vm: EditorViewModel) {
    val c = LocalContext.current.appContainer
    val tags by c.tags.all.collectAsState(initial = emptyList())
    val autos by c.automations.all.collectAsState(initial = emptyList())
    var addMenu by remember { mutableStateOf(false) }
    var pickTag by remember { mutableStateOf(false) }
    SectionTitle("Gatilhos") {
        TextButton(onClick = { addMenu = true }) { Text("＋ Adicionar") }
        DropdownMenu(addMenu, { addMenu = false }) {
            DropdownMenuItem(text = { Text("🏷️ Leitura de tag NFC") }, onClick = { addMenu = false; pickTag = true })
            DropdownMenuItem(text = { Text("🕒 Horário programado") }, onClick = {
                addMenu = false; vm.addTrigger(TriggerEntity(newId(), automationId, TriggerType.SCHEDULE, config = mapOf("time" to "08:00", "days" to "1,2,3,4,5")))
            })
            DropdownMenuItem(text = { Text("⏲️ Término de temporizador") }, onClick = {
                addMenu = false; vm.addTrigger(TriggerEntity(newId(), automationId, TriggerType.TIMER_END, config = mapOf("timer" to "")))
            })
            DropdownMenuItem(text = { Text("🔗 Término de outra automação") }, onClick = {
                addMenu = false; vm.addTrigger(TriggerEntity(newId(), automationId, TriggerType.AUTOMATION_END, config = mapOf("source" to "", "status" to "any")))
            })
        }
    }
    Text("▶ Execução manual, favoritos e atalhos na tela inicial estão sempre disponíveis.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    triggers.forEach { t ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Column(Modifier.padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t.type.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = { vm.removeTrigger(t.id) }) { Icon(Icons.Default.Close, "Remover gatilho") }
                }
                when (t.type) {
                    TriggerType.NFC_TAG -> {
                        val tag = tags.firstOrNull { it.id == t.tagId }
                        Text(tag?.let { "${it.icon} ${it.name}" + if (it.location.isNotBlank()) " · ${it.location}" else "" } ?: "Tag removida", style = MaterialTheme.typography.bodyMedium)
                        if (tag != null) Text("Comportamento da tag: ${tag.behavior.label}", style = MaterialTheme.typography.bodySmall)
                    }
                    TriggerType.SCHEDULE -> {
                        OutlinedTextField(t.config["time"] ?: "", { v -> vm.updateTrigger(t.copy(config = t.config + ("time" to v))) }, label = { Text("Horário (HH:mm)") }, singleLine = true)
                        WeekdayPicker(t.config["days"] ?: "") { v -> vm.updateTrigger(t.copy(config = t.config + ("days" to v))) }
                        Text("Precisão depende da permissão de alarmes exatos.", style = MaterialTheme.typography.bodySmall)
                    }
                    TriggerType.TIMER_END -> OutlinedTextField(t.config["timer"] ?: "", { v -> vm.updateTrigger(t.copy(config = t.config + ("timer" to v))) },
                        label = { Text("Nome do temporizador (vazio = qualquer)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    TriggerType.AUTOMATION_END -> {
                        ChoiceField("Quando terminar", t.config["source"] ?: "", autos.filter { it.id != automationId }.map { ChoiceOption(it.id, it.name) }) { v ->
                            vm.updateTrigger(t.copy(config = t.config + ("source" to v)))
                        }
                        ChoiceField("Com resultado", t.config["status"] ?: "any", listOf(ChoiceOption("any", "Qualquer"), ChoiceOption("success", "Sucesso"), ChoiceOption("failure", "Falha"))) { v ->
                            vm.updateTrigger(t.copy(config = t.config + ("status" to v)))
                        }
                    }
                    TriggerType.SHORTCUT -> Unit
                }
            }
        }
    }
    if (pickTag) AlertDialog(
        onDismissRequest = { pickTag = false },
        title = { Text("Escolher tag") },
        text = {
            Column {
                if (tags.isEmpty()) Text("Nenhuma tag cadastrada. Cadastre em NFC › Minhas tags.")
                tags.filter { tg -> triggers.none { it.tagId == tg.id } }.forEach { tg ->
                    Row(Modifier.fillMaxWidth().clickable {
                        pickTag = false
                        vm.addTrigger(TriggerEntity(newId(), automationId, TriggerType.NFC_TAG, tagId = tg.id, sortOrder = 99))
                    }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        EmojiBadge(tg.icon, tg.color, 32); Spacer(Modifier.width(10.dp)); Text(tg.name)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { pickTag = false }) { Text("Fechar") } },
    )
}

@Composable
private fun AdvancedOptions(vm: EditorViewModel, variables: List<Pair<String, String>>) {
    val d by vm.draft.collectAsState()
    val a = d?.automation ?: return
    Text("Condição inicial", style = MaterialTheme.typography.labelLarge)
    Text("Se definida, a automação só roda quando a condição for verdadeira (também usada pelo comportamento \"Primeira cuja condição é satisfeita\" das tags).", style = MaterialTheme.typography.bodySmall)
    if (a.precondition == null) TextButton(onClick = { vm.editAutomation { it.copy(precondition = defaultCondition("time_between")) } }) { Text("＋ Definir condição inicial") }
    else {
        ConditionEditor(a.precondition, variables) { n -> vm.editAutomation { it.copy(precondition = n) } }
        TextButton(onClick = { vm.editAutomation { it.copy(precondition = null) } }) { Text("Remover condição inicial") }
    }
    ChoiceField("Se acionada durante a execução", a.concurrency.name, ConcurrencyPolicy.entries.map { ChoiceOption(it.name, it.label) }) { v ->
        vm.editAutomation { it.copy(concurrency = ConcurrencyPolicy.valueOf(v)) }
    }
    OutlinedTextField(a.timeoutMinutes.toString(), { v -> vm.editAutomation { it.copy(timeoutMinutes = v.toIntOrNull()?.coerceIn(1, 1440) ?: 120) } },
        label = { Text("Tempo máximo da automação (min)") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
    SwitchRow("Pedir confirmação antes de executar", null, a.requireConfirmation) { v -> vm.editAutomation { it.copy(requireConfirmation = v) } }
    SwitchRow("Exigir biometria ou bloqueio de tela", "Para automações sensíveis", a.requireBiometric) { v -> vm.editAutomation { it.copy(requireBiometric = v) } }
    SwitchRow("Favorita", null, a.favorite) { v -> vm.editAutomation { it.copy(favorite = v) } }
    SwitchRow("Ativa", null, a.enabled) { v -> vm.editAutomation { it.copy(enabled = v) } }
}
