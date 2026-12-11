@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package br.vitoria.nfcautomations.feature.editor

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.automation.engine.ExecutionContext
import br.vitoria.nfcautomations.automation.engine.VarScope
import br.vitoria.nfcautomations.automation.engine.parseKeyValueLines
import br.vitoria.nfcautomations.core.model.ChoiceOption
import br.vitoria.nfcautomations.core.model.ParamSpec
import br.vitoria.nfcautomations.core.model.ParamType
import br.vitoria.nfcautomations.integration.spotify.SpotifyLinks
import br.vitoria.nfcautomations.ui.components.ChoiceField
import br.vitoria.nfcautomations.ui.components.SwitchRow

/** Aplicativos com tela inicial visíveis para o app (respeita a visibilidade de pacotes). */
data class AppEntry(val label: String, val pkg: String)

fun launcherApps(ctx: Context): List<AppEntry> {
    val pm = ctx.packageManager
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(i, 0)
        .map { AppEntry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .filter { it.pkg != ctx.packageName }
        .distinctBy { it.pkg }
        .sortedBy { it.label.lowercase() }
}

/** Apps que oferecem atalhos (ACTION_CREATE_SHORTCUT). */
fun shortcutProviders(ctx: Context): List<Pair<String, android.content.ComponentName>> {
    val pm = ctx.packageManager
    return pm.queryIntentActivities(Intent(Intent.ACTION_CREATE_SHORTCUT), 0)
        .filter { it.activityInfo.packageName != ctx.packageName && it.activityInfo.exported }
        .map { "${it.loadLabel(pm)} (${it.activityInfo.applicationInfo.loadLabel(pm)})" to android.content.ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
        .sortedBy { it.first.lowercase() }
}

/** Variáveis conhecidas para o seletor visual. */
@Composable
fun rememberVariableNames(extra: List<String>): List<Pair<String, String>> {
    val c = LocalContext.current.appContainer
    val persistent by c.variables.observePersistent.collectAsState(initial = emptyList())
    return remember(persistent, extra) {
        ExecutionContext.CONTEXT_VARIABLES +
            extra.distinct().map { it to "Saída de ação" } +
            c.variables.all(VarScope.GLOBAL).keys.map { it to "Global" } +
            persistent.filterNot { it.name.startsWith("__") }.map { it.name to "Persistente" }
    }
}

@Composable
fun VariableInsertButton(names: List<Pair<String, String>>, onInsert: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) { Text("\${…}") }
    DropdownMenu(open, { open = false }) {
        names.forEach { (n, d) ->
            DropdownMenuItem(text = { Column { Text("\${$n}"); Text(d, style = MaterialTheme.typography.bodySmall) } }, onClick = { open = false; onInsert("\${$n}") })
        }
    }
}

/**
 * Campo de um parâmetro de ação, conforme o tipo. [values] dá acesso aos demais
 * parâmetros (ex.: rota depende do app escolhido).
 */
@Composable
fun ParamField(spec: ParamSpec, value: String, values: Map<String, String>, variables: List<Pair<String, String>>, onChange: (String) -> Unit, onSetOther: (String, String) -> Unit) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val label = spec.label + if (spec.required) " *" else ""
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        when (spec.type) {
            ParamType.BOOLEAN -> SwitchRow(spec.label, spec.help, value == "true") { onChange(it.toString()) }
            ParamType.CHOICE -> ChoiceField(label, value, spec.options) { onChange(it) }
            ParamType.APP_PACKAGE -> AppPicker(label, value, onChange)
            ParamType.AUTOMATION -> {
                val autos by c.automations.all.collectAsState(initial = emptyList())
                ChoiceField(label, value, listOf(ChoiceOption("", "— nenhuma —")) + autos.map { ChoiceOption(it.id, "${it.icon} ${it.name}") }) { onChange(it) }
            }
            ParamType.CREDENTIAL -> {
                val creds by c.credentials.all.collectAsState(initial = emptyList())
                ChoiceField(label, value, listOf(ChoiceOption("", "Sem autenticação")) + creds.map { ChoiceOption(it.id, "🔑 ${it.label} (${it.id})") }) { onChange(it) }
                if (creds.isEmpty()) Text("Cadastre credenciais em Integrações › Credenciais.", style = MaterialTheme.typography.bodySmall)
            }
            ParamType.WEBAPP -> {
                val apps by c.db.webApps().observeAll().collectAsState(initial = emptyList())
                ChoiceField(label, value, apps.map { ChoiceOption(it.id, "${it.icon} ${it.name}") }) { onChange(it) }
                if (apps.isEmpty()) Text("Cadastre seus apps web em Integrações › Apps web personalizados.", style = MaterialTheme.typography.bodySmall)
            }
            ParamType.WEBAPP_ROUTE -> {
                val apps by c.db.webApps().observeAll().collectAsState(initial = emptyList())
                val app = apps.firstOrNull { it.id == values["app"] }
                ChoiceField(label, value, app?.routes?.map { ChoiceOption(it.id, "${it.name}  (${it.path})") } ?: emptyList()) { onChange(it) }
            }
            ParamType.WEBAPP_COMMAND -> {
                val apps by c.db.webApps().observeAll().collectAsState(initial = emptyList())
                val app = apps.firstOrNull { it.id == values["app"] }
                ChoiceField(label, value, app?.commands?.map { ChoiceOption(it.id, it.name) } ?: emptyList()) { onChange(it) }
                val cmd = app?.commands?.firstOrNull { it.id == value }
                if (cmd != null) {
                    if (cmd.description.isNotBlank()) Text(cmd.description, style = MaterialTheme.typography.bodySmall)
                    // Campos amigáveis: cada parâmetro do comando vira um campo; o valor é salvo em "values".
                    val current = parseKeyValueLines(values["values"] ?: "").toMap()
                    cmd.params.forEach { p ->
                        OutlinedTextField(
                            value = current[p.key] ?: p.default,
                            onValueChange = { nv ->
                                val m = LinkedHashMap(current); m[p.key] = nv
                                onSetOther("values", m.entries.joinToString("\n") { "${it.key}=${it.value}" })
                            },
                            label = { Text(p.label) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = if (p.type == "number") KeyboardType.Number else KeyboardType.Text),
                        )
                    }
                }
            }
            ParamType.SPOTIFY_URI -> {
                TextWithVars(label, value, spec, variables, onChange)
                val p = SpotifyLinks.parse(value)
                Text(
                    when {
                        value.isBlank() -> "Cole um link do Spotify (Compartilhar › Copiar link)"
                        p != null -> "✓ ${p.typeLabel}: ${p.uri}"
                        value.contains("\${") -> "Valor com variável: será convertido na execução"
                        else -> "Link não reconhecido"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (p == null && value.isNotBlank() && !value.contains("\${")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ParamType.INTENT_URI -> ShortcutPicker(value, onChange, onLabel = { onSetOther("label", it) })
            ParamType.FILE -> FilePicker(label, value, onChange)
            ParamType.WEEKDAYS -> WeekdayPicker(value, onChange)
            ParamType.MULTILINE, ParamType.KEY_VALUE_LINES -> TextWithVars(label, value, spec, variables, onChange, multiline = true)
            else -> TextWithVars(label, value, spec, variables, onChange)
        }
        if (spec.help != null && spec.type != ParamType.BOOLEAN) {
            Text(spec.help, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
fun TextWithVars(label: String, value: String, spec: ParamSpec?, variables: List<Pair<String, String>>, onChange: (String) -> Unit, multiline: Boolean = false) {
    val kb = when (spec?.type) {
        ParamType.NUMBER, ParamType.PERCENT -> KeyboardType.Decimal
        ParamType.INTEGER -> KeyboardType.Number
        ParamType.URL, ParamType.SPOTIFY_URI -> KeyboardType.Uri
        else -> KeyboardType.Text
    }
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) },
        placeholder = { spec?.placeholder?.let { Text(it) } },
        singleLine = !multiline, minLines = if (multiline) 3 else 1,
        keyboardOptions = KeyboardOptions(keyboardType = kb),
        modifier = Modifier.fillMaxWidth(),
        trailingIcon = { VariableInsertButton(variables) { onChange(value + it) } },
    )
}

@Composable
private fun AppPicker(label: String, value: String, onChange: (String) -> Unit) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    val apps = remember(open) { if (open) launcherApps(ctx) else emptyList() }
    val name = remember(value) { if (value.isBlank()) "" else runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(value, 0)).toString() }.getOrDefault(value) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Text(if (value.isBlank()) "Escolher aplicativo ($label)" else "📱 $name")
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Aplicativo") },
        text = {
            Column {
                OutlinedTextField(filter, { filter = it }, placeholder = { Text("Pesquisar") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(apps.filter { filter.isBlank() || it.label.contains(filter, true) || it.pkg.contains(filter, true) }) { a ->
                        Column(Modifier.fillMaxWidth().clickable { onChange(a.pkg); open = false }.padding(vertical = 8.dp)) {
                            Text(a.label)
                            Text(a.pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Fechar") } },
    )
}

@Composable
private fun ShortcutPicker(value: String, onChange: (String) -> Unit, onLabel: (String) -> Unit) {
    val ctx = LocalContext.current
    var choose by remember { mutableStateOf(false) }
    var pendingLabel by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val data = r.data
            @Suppress("DEPRECATION")
            val target: Intent? = data?.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT)
            @Suppress("DEPRECATION")
            val name = data?.getStringExtra(Intent.EXTRA_SHORTCUT_NAME)
            if (target != null) {
                onChange(target.toUri(Intent.URI_INTENT_SCHEME))
                onLabel(name ?: pendingLabel)
            }
        }
    }
    OutlinedButton(onClick = { choose = true }, modifier = Modifier.fillMaxWidth()) { Text(if (value.isBlank()) "Escolher atalho de um app" else "🪄 Atalho escolhido (trocar)") }
    if (choose) {
        val providers = remember { shortcutProviders(ctx) }
        AlertDialog(
            onDismissRequest = { choose = false },
            title = { Text("Atalhos disponíveis") },
            text = {
                if (providers.isEmpty()) Text("Nenhum app instalado oferece atalhos por este método.")
                else LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(providers) { (label, cn) ->
                        Text(label, Modifier.fillMaxWidth().clickable {
                            choose = false; pendingLabel = label
                            runCatching { launcher.launch(Intent(Intent.ACTION_CREATE_SHORTCUT).setComponent(cn)) }
                        }.padding(vertical = 10.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choose = false }) { Text("Fechar") } },
        )
    }
}

@Composable
private fun FilePicker(label: String, value: String, onChange: (String) -> Unit) {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            onChange(uri.toString())
        }
    }
    val name = remember(value) {
        if (value.isBlank()) "" else runCatching {
            ctx.contentResolver.query(Uri.parse(value), arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) cur.getString(0) else null
            }
        }.getOrNull() ?: "arquivo"
    }
    OutlinedButton(onClick = { launcher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
        Text(if (value.isBlank()) "Escolher arquivo ($label)" else "📄 $name")
    }
}

@Composable
fun WeekdayPicker(value: String, onChange: (String) -> Unit) {
    val days = value.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    val names = listOf("seg", "ter", "qua", "qui", "sex", "sáb", "dom")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        names.forEachIndexed { i, n ->
            val d = i + 1
            FilterChip(selected = d in days, onClick = {
                val nd = if (d in days) days - d else days + d
                onChange(nd.sorted().joinToString(","))
            }, label = { Text(n) })
        }
    }
}

