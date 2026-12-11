@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package br.vitoria.nfcautomations.feature.history

import android.content.Intent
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.automation.engine.ExecutionRunner
import br.vitoria.nfcautomations.automation.engine.ExecutionStatus
import br.vitoria.nfcautomations.automation.engine.LogKind
import br.vitoria.nfcautomations.service.RunActivity
import br.vitoria.nfcautomations.ui.components.AppCard
import br.vitoria.nfcautomations.ui.components.EmptyState
import br.vitoria.nfcautomations.ui.components.StatusPill
import br.vitoria.nfcautomations.ui.theme.MonoStyle
import br.vitoria.nfcautomations.ui.util.dateTime
import br.vitoria.nfcautomations.ui.util.relativeTime
import br.vitoria.nfcautomations.ui.util.timeOnly
import kotlinx.coroutines.launch

@Composable
fun HistoryScreen(nav: NavController, automationId: String?) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val scope = rememberCoroutineScope()
    val flow = remember(automationId) { if (automationId == null) c.history.recent(300) else c.history.forAutomation(automationId, 200) }
    val list by flow.collectAsState(initial = emptyList())
    var onlyFailures by remember { mutableStateOf(false) }
    val shown = if (onlyFailures) list.filter { it.status in setOf(ExecutionStatus.FAILED, ExecutionStatus.BLOCKED_PERMISSION, ExecutionStatus.INTERRUPTED, ExecutionStatus.PARTIAL) } else list
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (automationId == null) "Histórico" else "Histórico da automação") },
            navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
            actions = {
                IconButton(onClick = {
                    scope.launch {
                        val text = c.history.exportText()
                        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Exportar histórico"))
                    }
                }) { Icon(Icons.Default.Share, "Exportar (sem dados sensíveis)") }
            },
        )
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 40.dp)) {
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !onlyFailures, onClick = { onlyFailures = false }, label = { Text("Todas") })
                    FilterChip(selected = onlyFailures, onClick = { onlyFailures = true }, label = { Text("Com problemas") })
                }
            }
            if (shown.isEmpty()) item { EmptyState("🕘", "Sem execuções", "As execuções aparecem aqui com a linha do tempo de cada ação.") }
            items(shown, key = { it.id }) { e ->
                AppCard(Modifier.padding(bottom = 8.dp), onClick = { nav.navigate("history/${e.id}") }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.automationName, style = MaterialTheme.typography.titleSmall)
                            Text("${e.triggerLabel} · ${relativeTime(e.startedAt)}" + (e.endedAt?.let { " · " + ExecutionRunner.formatDuration(it - e.startedAt) } ?: ""),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (e.message.isNotBlank() && e.status != ExecutionStatus.COMPLETED) Text(e.message, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        }
                        StatusPill(e.status)
                    }
                }
            }
        }
    }
}

@Composable
fun ExecutionDetailScreen(nav: NavController, id: String) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val exec by remember(id) { c.history.observe(id) }.collectAsState(initial = null)
    val logs by remember(id) { c.history.logs(id) }.collectAsState(initial = emptyList())
    val running by c.engine.running.collectAsState()
    val isRunning = running.any { it.executionId == id }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(exec?.automationName ?: "Execução") },
            navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
        )
    }) { pad ->
        val e = exec
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 40.dp)) {
            if (e != null) item {
                AppCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(e.automationName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        StatusPill(e.status)
                    }
                    Text("Gatilho: ${e.triggerLabel}", style = MaterialTheme.typography.bodySmall)
                    Text("Início: ${dateTime(e.startedAt)}", style = MaterialTheme.typography.bodySmall)
                    e.endedAt?.let { Text("Duração: ${ExecutionRunner.formatDuration(it - e.startedAt)}", style = MaterialTheme.typography.bodySmall) }
                    if (e.message.isNotBlank()) Text(e.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        if (isRunning) OutlinedButton(onClick = { c.engine.cancel(id) }) { Text("Parar", color = MaterialTheme.colorScheme.error) }
                        else TextButton(onClick = { ctx.startActivity(RunActivity.manualIntent(ctx, e.automationId, "Reexecução pelo histórico")) }) { Text("Executar de novo") }
                        TextButton(onClick = { nav.navigate("editor/${e.automationId}") }) { Text("Abrir automação") }
                    }
                }
                Text(
                    "✓ verificada pelo app  ·  → solicitada ao sistema (sem confirmação)  ·  ✗ falha  ·  ! aviso  ·  – ignorada",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 10.dp),
                )
            }
            items(logs, key = { it.seq }) { l ->
                val (mark, color) = when (l.kind) {
                    LogKind.VERIFIED -> "✓" to MaterialTheme.colorScheme.tertiary
                    LogKind.REQUESTED -> "→" to MaterialTheme.colorScheme.primary
                    LogKind.ERROR -> "✗" to MaterialTheme.colorScheme.error
                    LogKind.WARNING -> "!" to Color(0xFFB7791F)
                    LogKind.SKIPPED -> "–" to MaterialTheme.colorScheme.onSurfaceVariant
                    LogKind.INFO -> "·" to MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(timeOnly(l.ts), style = MonoStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(mark, color = color, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Text(l.message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
