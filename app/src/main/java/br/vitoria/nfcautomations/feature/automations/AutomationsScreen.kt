@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package br.vitoria.nfcautomations.feature.automations

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.navigation.NavController
import br.vitoria.nfcautomations.R
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.core.database.AutomationEntity
import br.vitoria.nfcautomations.core.database.TriggerType
import br.vitoria.nfcautomations.core.model.countActions
import br.vitoria.nfcautomations.feature.settings.BackupIO
import br.vitoria.nfcautomations.service.RunActivity
import br.vitoria.nfcautomations.ui.components.AppCard
import br.vitoria.nfcautomations.ui.components.ConfirmDialog
import br.vitoria.nfcautomations.ui.components.EmojiBadge
import br.vitoria.nfcautomations.ui.components.EmptyState
import br.vitoria.nfcautomations.ui.components.Pill
import br.vitoria.nfcautomations.ui.components.StatusPill
import br.vitoria.nfcautomations.ui.util.relativeTime
import kotlinx.coroutines.launch

private enum class Filter(val label: String) { ALL("Todas"), ACTIVE("Ativas"), FAVORITES("Favoritas"), ERRORS("Com erro"), ARCHIVED("Arquivadas") }

@Composable
fun AutomationsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val scope = rememberCoroutineScope()
    val all by c.automations.all.collectAsState(initial = emptyList())
    val triggers by c.db.triggers().observeAll().collectAsState(initial = emptyList())
    val tags by c.tags.all.collectAsState(initial = emptyList())
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(Filter.ALL) }
    var category by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<AutomationEntity?>(null) }
    var showSearch by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }


    val categories = all.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
    val shown = all.filter { a ->
        val f = when (filter) {
            Filter.ALL -> !a.archived
            Filter.ACTIVE -> a.enabled && !a.archived
            Filter.FAVORITES -> a.favorite && !a.archived
            Filter.ERRORS -> !a.archived && a.lastStatus?.let { it.name in setOf("FAILED", "BLOCKED_PERMISSION", "INTERRUPTED") } == true
            Filter.ARCHIVED -> a.archived
        }
        f && (category == null || a.category == category) &&
            (query.isBlank() || a.name.contains(query, true) || a.description.contains(query, true) || a.category.contains(query, true))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Automações") },
                actions = {
                    IconButton(onClick = { showSearch = !showSearch }) { Icon(Icons.Default.Search, "Pesquisar") }
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, "Mais") }
                    DropdownMenu(menuOpen, { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Importar automações") }, onClick = { menuOpen = false; nav.navigate("backup") })
                        DropdownMenuItem(text = { Text("Exportar todas") }, onClick = {
                            menuOpen = false
                            scope.launch { BackupIO.shareAutomations(ctx, all.filter { !it.archived }.map { it.id }) }
                        })
                        DropdownMenuItem(text = { Text("Modelos prontos") }, onClick = { menuOpen = false; nav.navigate("editor/new?template=__pick__") })
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { nav.navigate("editor/new") }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Nova") })
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 96.dp)) {
            item {
                if (showSearch) OutlinedTextField(query, { query = it }, placeholder = { Text("Pesquisar por nome, descrição ou categoria") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Filter.entries.forEach { f -> FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) }) }
                }
                if (categories.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { cat -> FilterChip(selected = category == cat, onClick = { category = if (category == cat) null else cat }, label = { Text("📁 $cat") }) }
                }
            }
            if (shown.isEmpty()) item {
                EmptyState("⚡", if (all.isEmpty()) "Nenhuma automação ainda" else "Nada encontrado",
                    if (all.isEmpty()) "Crie do zero ou a partir de um modelo (Modo estudo, Pomodoro, Webhook…)." else "Ajuste a pesquisa ou os filtros.") {
                    if (all.isEmpty()) androidx.compose.material3.Button(onClick = { nav.navigate("editor/new?template=__pick__") }) { Text("Ver modelos") }
                }
            }
            val grouped = shown.groupBy { it.category.ifBlank { "" } }.toSortedMap(compareBy { if (it.isEmpty()) "￿" else it.lowercase() })
            grouped.forEach { (cat, list) ->
                if (grouped.size > 1) item(key = "cat-$cat") {
                    Text(cat.ifBlank { "Sem categoria" }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
                }
                items(list, key = { it.id }) { a ->
                    val trig = triggers.filter { it.automationId == a.id }
                    val trigText = buildList {
                        trig.filter { it.type == TriggerType.NFC_TAG }.mapNotNull { t -> tags.firstOrNull { it.id == t.tagId }?.let { "🏷️ ${it.name}" } }.let { addAll(it) }
                        trig.filter { it.type == TriggerType.SCHEDULE }.forEach { add("🕒 ${it.config["time"] ?: ""}") }
                        if (trig.any { it.type == TriggerType.TIMER_END }) add("⏲️ fim de temporizador")
                        if (trig.any { it.type == TriggerType.AUTOMATION_END }) add("🔗 após automação")
                        add("▶ manual")
                    }
                    AutomationCard(
                        a, trigText,
                        onOpen = { nav.navigate("editor/${a.id}") },
                        onRun = { ctx.startActivity(RunActivity.manualIntent(ctx, a.id, "Execução manual")) },
                        onToggle = { v -> scope.launch { c.automations.update(a.copy(enabled = v)); c.schedules.rescheduleAll() } },
                        onFavorite = { scope.launch { c.automations.update(a.copy(favorite = !a.favorite)) } },
                        onDuplicate = { scope.launch { c.automations.duplicate(a.id)?.let { Toast.makeText(ctx, "Duplicada", Toast.LENGTH_SHORT).show() } } },
                        onArchive = { scope.launch { c.automations.update(a.copy(archived = !a.archived, favorite = false)); c.schedules.rescheduleAll() } },
                        onDelete = { deleting = a },
                        onExport = { scope.launch { BackupIO.shareAutomations(ctx, listOf(a.id)) } },
                        onShortcut = { pinShortcut(ctx, a) },
                        onHistory = { nav.navigate("history/automation/${a.id}") },
                    )
                }
            }
        }
    }

    deleting?.let { a ->
        ConfirmDialog(
            "Excluir \"${a.name}\"?",
            "A automação e suas associações serão removidas. O conteúdo gravado nas tags físicas não é alterado.",
            confirmLabel = "Excluir", destructive = true,
            onConfirm = { scope.launch { c.automations.delete(a.id); c.schedules.rescheduleAll() }; deleting = null },
            onDismiss = { deleting = null },
        )
    }
}

fun pinShortcut(ctx: android.content.Context, a: AutomationEntity) {
    if (!ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)) {
        Toast.makeText(ctx, "A tela inicial não aceita atalhos fixados", Toast.LENGTH_LONG).show(); return
    }
    val intent = RunActivity.manualIntent(ctx, a.id, "Atalho na tela inicial", br.vitoria.nfcautomations.automation.engine.TriggerInfo.SHORTCUT)
        .setAction(Intent.ACTION_VIEW)
    val info = ShortcutInfoCompat.Builder(ctx, "auto-${a.id}")
        .setShortLabel(a.name.take(24))
        .setLongLabel(a.name)
        .setIcon(IconCompat.createWithResource(ctx, R.mipmap.ic_launcher))
        .setIntent(intent)
        .build()
    ShortcutManagerCompat.requestPinShortcut(ctx, info, null)
}

@Composable
private fun AutomationCard(
    a: AutomationEntity, triggers: List<String>,
    onOpen: () -> Unit, onRun: () -> Unit, onToggle: (Boolean) -> Unit, onFavorite: () -> Unit,
    onDuplicate: () -> Unit, onArchive: () -> Unit, onDelete: () -> Unit, onExport: () -> Unit,
    onShortcut: () -> Unit, onHistory: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    AppCard(Modifier.padding(bottom = 10.dp), onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            EmojiBadge(a.icon, a.color)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (a.favorite) Icon(Icons.Default.Star, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 4.dp))
                    Text(a.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (a.description.isNotBlank()) Text(a.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Switch(checked = a.enabled, onCheckedChange = onToggle)
        }
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            triggers.take(4).forEach { Pill(it) }
            Pill("${a.flow.steps.countActions()} ações")
            if (a.category.isNotBlank()) Pill("📁 ${a.category}")
            if (a.requireBiometric) Pill("🔒 biometria")
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(a.lastRunAt?.let { "Última execução: ${relativeTime(it)}" } ?: "Nunca executada", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (a.lastStatus != null) StatusPill(a.lastStatus)
            }
            FilledTonalIconButton(onClick = onRun, enabled = a.enabled && !a.archived) { Icon(Icons.Default.PlayArrow, "Executar") }
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Opções") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("Editar") }, onClick = { menu = false; onOpen() })
                DropdownMenuItem(text = { Text(if (a.favorite) "Remover dos favoritos" else "Favoritar") }, onClick = { menu = false; onFavorite() })
                DropdownMenuItem(text = { Text("Duplicar") }, onClick = { menu = false; onDuplicate() })
                DropdownMenuItem(text = { Text("Criar atalho na tela inicial") }, onClick = { menu = false; onShortcut() })
                DropdownMenuItem(text = { Text("Histórico") }, onClick = { menu = false; onHistory() })
                DropdownMenuItem(text = { Text("Exportar") }, onClick = { menu = false; onExport() })
                DropdownMenuItem(text = { Text(if (a.archived) "Desarquivar" else "Arquivar") }, onClick = { menu = false; onArchive() })
                DropdownMenuItem(text = { Text("Excluir", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}
