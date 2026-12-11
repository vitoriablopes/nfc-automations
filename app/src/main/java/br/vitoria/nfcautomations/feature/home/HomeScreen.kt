@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package br.vitoria.nfcautomations.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.integration.android.Permissions
import br.vitoria.nfcautomations.core.model.allActionSteps
import br.vitoria.nfcautomations.nfc.NfcTools
import br.vitoria.nfcautomations.service.RunActivity
import br.vitoria.nfcautomations.ui.components.AppCard
import br.vitoria.nfcautomations.ui.components.Banner
import br.vitoria.nfcautomations.ui.components.EmojiBadge
import br.vitoria.nfcautomations.ui.components.SectionTitle
import br.vitoria.nfcautomations.ui.components.StatusPill
import br.vitoria.nfcautomations.ui.util.relativeTime

@Composable
fun HomeScreen(nav: NavController) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val automations by c.automations.all.collectAsState(initial = emptyList())
    val tags by c.tags.all.collectAsState(initial = emptyList())
    val recent by c.history.recent(8).collectAsState(initial = emptyList())
    val running by c.engine.running.collectAsState()
    val failures by remember { c.history.failuresSince(System.currentTimeMillis() - 24 * 3600_000L) }.collectAsState(initial = 0)
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { refresh++; onPauseOrDispose { } }
    val nfcOn = remember(refresh) { Permissions.isGranted(ctx, Permissions.NFC) }
    val hasNfc = remember { NfcTools.adapter(ctx) != null }
    val notifOk = remember(refresh) { Permissions.isGranted(ctx, Permissions.NOTIFICATIONS) }
    val active = automations.count { it.enabled && !it.archived }
    val favorites = automations.filter { it.favorite && !it.archived }
    val neededPerms = remember(automations, refresh) {
        val used = automations.filter { it.enabled }.flatMap { a -> a.flow.steps.allActionSteps() }
            .mapNotNull { c.catalog.definition(it.type) }.flatMap { it.permissions }.toSet()
        used.filter { !Permissions.isGranted(ctx, it) }.mapNotNull { Permissions.info(it) }
    }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("NFC Automations") })
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
            item {
                if (!hasNfc) Banner("Este aparelho não tem NFC. Você ainda pode criar automações e executá-las manualmente, por atalho ou horário.", "📵")
                else if (!nfcOn) Banner("O NFC está desligado. Toque para abrir as configurações.", "📴",
                    onClick = { ctx.startActivity(Permissions.settingsIntent(ctx, Permissions.NFC)) })
                if (!notifOk) Banner("Notificações desativadas: temporizadores, confirmações e avisos de falha não aparecerão.", "🔕",
                    color = MaterialTheme.colorScheme.secondaryContainer, onClick = { nav.navigate("permissions") })
                neededPerms.take(3).forEach { p ->
                    Banner("Permissão pendente: ${p.name} (usada por suas automações)", "🔐", color = MaterialTheme.colorScheme.secondaryContainer, onClick = { nav.navigate("permissions") })
                }
                if (failures > 0) Banner("$failures execução(ões) falharam nas últimas 24 h. Toque para ver o histórico.", "⚠️", onClick = { nav.navigate("history") })
            }
            item {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Stat("Automações ativas", active.toString(), Modifier.weight(1f)) { nav.navigate("automations") }
                    Stat("Tags", tags.size.toString(), Modifier.weight(1f)) { nav.navigate("nfc") }
                    Stat("NFC", if (!hasNfc) "—" else if (nfcOn) "Ligado" else "Desligado", Modifier.weight(1f)) {
                        ctx.startActivity(Permissions.settingsIntent(ctx, Permissions.NFC))
                    }
                }
            }
            item {
                SectionTitle("Ações rápidas")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { nav.navigate("editor/new") }, label = { Text("＋ Criar automação") })
                    AssistChip(onClick = { nav.navigate("nfc/1") }, label = { Text("Ler tag") })
                    AssistChip(onClick = { nav.navigate("nfc/2") }, label = { Text("Gravar tag") })
                    AssistChip(onClick = { nav.navigate("register_tag") }, label = { Text("Registrar tag") })
                    AssistChip(onClick = { nav.navigate("automations") }, label = { Text("Executar manualmente") })
                    AssistChip(onClick = { nav.navigate("history") }, label = { Text("Histórico") })
                }
            }
            if (running.isNotEmpty()) {
                item { SectionTitle("Em execução") }
                items(running, key = { "r" + it.executionId }) { r ->
                    AppCard(Modifier.padding(bottom = 8.dp), onClick = { nav.navigate("history/${r.executionId}") }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(r.automationName, style = MaterialTheme.typography.titleSmall)
                                Text(r.triggerLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { c.engine.cancel(r.executionId) }) { Text("Parar", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
            item { SectionTitle("Favoritas") }
            if (favorites.isEmpty()) item {
                Text("Marque automações com ☆ para executá-las daqui.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(favorites, key = { "f" + it.id }) { a ->
                AppCard(Modifier.padding(bottom = 8.dp), onClick = { nav.navigate("editor/${a.id}") }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        EmojiBadge(a.icon, a.color)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.name, style = MaterialTheme.typography.titleSmall)
                            Text(a.lastRunAt?.let { "Última: " + relativeTime(it) } ?: "Nunca executada", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        FilledTonalIconButton(onClick = { ctx.startActivity(RunActivity.manualIntent(ctx, a.id, "Favorita (tela inicial)")) }, enabled = a.enabled) {
                            Icon(Icons.Default.PlayArrow, "Executar")
                        }
                    }
                }
            }
            item {
                SectionTitle("Últimas execuções") { TextButton(onClick = { nav.navigate("history") }) { Text("Ver tudo") } }
                if (recent.isEmpty()) Text("Nenhuma execução ainda.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(recent, key = { "h" + it.id }) { e ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 6.dp).let { m -> m },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        TextButton(onClick = { nav.navigate("history/${e.id}") }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                            Text(e.automationName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        }
                        Text("${e.triggerLabel} · ${relativeTime(e.startedAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StatusPill(e.status)
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier, onClick: () -> Unit) {
    AppCard(modifier, onClick = onClick) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
