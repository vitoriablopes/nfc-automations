@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package br.vitoria.nfcautomations.feature.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavController
import br.vitoria.nfcautomations.BuildConfig
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.automation.engine.VarScope
import br.vitoria.nfcautomations.core.settings.ThemeMode
import br.vitoria.nfcautomations.core.settings.UserSettings
import br.vitoria.nfcautomations.integration.android.GrantKind
import br.vitoria.nfcautomations.integration.android.Permissions
import br.vitoria.nfcautomations.nfc.NfcTools
import br.vitoria.nfcautomations.ui.components.AppCard
import br.vitoria.nfcautomations.ui.components.Banner
import br.vitoria.nfcautomations.ui.components.ColorPicker
import br.vitoria.nfcautomations.ui.components.ConfirmDialog
import br.vitoria.nfcautomations.ui.components.KeyValueRow
import br.vitoria.nfcautomations.ui.components.Pill
import br.vitoria.nfcautomations.ui.components.SectionTitle
import br.vitoria.nfcautomations.ui.components.SwitchRow
import br.vitoria.nfcautomations.ui.theme.AccentChoices
import kotlinx.coroutines.launch

@Composable
private fun Page(nav: NavController?, title: String, content: @Composable () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { Text(title) }, navigationIcon = {
            if (nav != null) IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") }
        })
    }) { pad -> Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) { content(); Spacer(Modifier.height(48.dp)) } }
}

@Composable
private fun NavRow(title: String, subtitle: String? = null, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NumberSetting(label: String, value: Long, onChange: (Long) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(text, { t -> text = t; t.toLongOrNull()?.let(onChange) }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
}

@Composable
fun SettingsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val scope = rememberCoroutineScope()
    val s by c.settings.flow.collectAsState(initial = c.settingsCache)
    var confirmClear by remember { mutableStateOf(false) }
    fun upd(f: (UserSettings) -> UserSettings) = scope.launch { c.settings.update(f) }

    Page(null, "Ajustes") {
        SectionTitle("Aparência")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ThemeMode.entries.forEach { m -> FilterChip(selected = s.theme == m, onClick = { upd { it.copy(theme = m) } }, label = { Text(m.label) }) }
        }
        Text("Cor de destaque", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
        ColorPicker(s.accent, AccentChoices) { col -> upd { it.copy(accent = col, dynamicColor = false) } }
        if (Build.VERSION.SDK_INT >= 31) SwitchRow("Cores do papel de parede (Material You)", null, s.dynamicColor) { v -> upd { it.copy(dynamicColor = v) } }
        NavRow("Idioma", "Português (Brasil). O app está preparado para traduções; idioma por app nas configurações do Android.") {
            if (Build.VERSION.SDK_INT >= 33) ctx.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        }

        SectionTitle("Execução")
        SwitchRow("Executar automações ao ler tags com o app aberto", null, s.runAutomationsInApp) { v -> upd { it.copy(runAutomationsInApp = v) } }
        SwitchRow("Reconhecer tags por UID com o app fechado",
            "Opcional. Faz o app receber tags genéricas (sem conteúdo reconhecido por outros apps). Tags não cadastradas são ignoradas.",
            s.uidBackgroundEnabled) { v -> upd { it.copy(uidBackgroundEnabled = v) } }
        NumberSetting("Intervalo mínimo entre leituras da mesma tag (ms)", s.defaultDebounceMs) { v -> upd { it.copy(defaultDebounceMs = v.coerceIn(0, 600_000)) } }
        NumberSetting("Limite de repetições em laços", s.maxIterations.toLong()) { v -> upd { it.copy(maxIterations = v.toInt().coerceIn(1, 100_000)) } }
        NumberSetting("Duração máxima de uma automação (min)", s.maxExecutionMinutes.toLong()) { v -> upd { it.copy(maxExecutionMinutes = v.toInt().coerceIn(1, 1440)) } }
        NumberSetting("Tempo limite padrão por ação (s)", s.actionTimeoutSeconds.toLong()) { v -> upd { it.copy(actionTimeoutSeconds = v.toInt().coerceIn(5, 3600)) } }
        SwitchRow("Fechar a tela de execução ao concluir com sucesso", null, s.closeRunScreenOnSuccess) { v -> upd { it.copy(closeRunScreenOnSuccess = v) } }
        SwitchRow("Manter a tela ligada durante a execução", null, s.keepScreenOnDuringRun) { v -> upd { it.copy(keepScreenOnDuringRun = v) } }
        SwitchRow("Incluir Android Application Record ao gravar identificadores",
            "Faz o Android abrir este app mesmo que outro app tente capturar a tag. Em celulares sem o app, abre a Play Store (o app não está lá).",
            s.writeAarRecord) { v -> upd { it.copy(writeAarRecord = v) } }

        SectionTitle("Notificações")
        SwitchRow("Avisar quando uma automação falhar em segundo plano", null, s.notifyOnFailure) { v -> upd { it.copy(notifyOnFailure = v) } }
        NavRow("Canais de notificação", "Escolha som e importância de cada tipo") {
            ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        }

        SectionTitle("Segurança e permissões")
        NavRow("Central de permissões", "O que cada permissão faz e como revogar") { nav.navigate("permissions") }
        NavRow("Credenciais", "Tokens e chaves criptografados (Android Keystore)") { nav.navigate("credentials") }
        NavRow("Diagnóstico", "NFC, bateria, alarmes, restrições da Samsung") { nav.navigate("diagnostics") }

        SectionTitle("Dados")
        NavRow("Variáveis", "Globais e persistentes") { nav.navigate("variables") }
        NavRow("Backup, exportação e importação", "JSON versionado, sem segredos") { nav.navigate("backup") }
        NavRow("Sincronização entre dispositivos", "Planejada (Fase 6). Hoje: exporte e importe o backup.") { nav.navigate("backup") }
        NumberSetting("Manter histórico por (dias)", s.historyDays.toLong()) { v -> upd { it.copy(historyDays = v.toInt().coerceIn(1, 3650)) } }
        NavRow("Limpar histórico", "Remove todas as execuções e registros") { confirmClear = true }

        SectionTitle("Sobre")
        NavRow("Documentação", "Guia de uso, NFC, integrações, permissões e segurança") { nav.navigate("docs") }
        KeyValueRow("Versão", "${runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()} (build ${BuildConfig.VERSION_CODE})")
        KeyValueRow("Spotify SDK", if (BuildConfig.HAS_SPOTIFY_SDK) "incluído" else "não incluído nesta compilação")
        KeyValueRow("Ações disponíveis", c.catalog.definitions().size.toString())
        Text("Sem anúncios, rastreadores ou analytics. Funciona offline e sem conta.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
    }
    if (confirmClear) ConfirmDialog("Limpar histórico?", "Todas as execuções registradas serão removidas.", confirmLabel = "Limpar", destructive = true,
        onConfirm = { confirmClear = false; scope.launch { c.history.clear(); Toast.makeText(ctx, "Histórico limpo", Toast.LENGTH_SHORT).show() } },
        onDismiss = { confirmClear = false })
}

@Composable
fun PermissionsScreen(nav: NavController) {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { refresh++; onPauseOrDispose { } }
    val runtime = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }
    Page(nav, "Permissões") {
        Text("Cada permissão é pedida só quando uma funcionalidade precisa dela. Negar não impede o uso do restante do app; o app nunca altera configurações de segurança ou bateria sozinho.",
            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
        Permissions.all.forEach { p ->
            val granted = remember(refresh) { Permissions.isGranted(ctx, p.key) }
            AppCard(Modifier.padding(bottom = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Pill(
                        when { p.kind == GrantKind.INFO && p.key != Permissions.ACCESSIBILITY -> "automática"; granted -> "concedida"; else -> "não concedida" },
                        color = if (granted || (p.kind == GrantKind.INFO && p.key != Permissions.ACCESSIBILITY)) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
                Text(p.purpose, style = MaterialTheme.typography.bodySmall)
                Text("Usada por: " + p.features.joinToString(", "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Revogar: ${p.revokeHint}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!granted && p.kind != GrantKind.INFO) TextButton(onClick = {
                    if (p.kind == GrantKind.RUNTIME && p.runtime.isNotEmpty()) runtime.launch(p.runtime.toTypedArray())
                    else runCatching { ctx.startActivity(Permissions.settingsIntent(ctx, p.key)) }
                }) { Text("Conceder") }
            }
        }
    }
}

@Composable
fun DiagnosticsScreen(nav: NavController) {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { refresh++; onPauseOrDispose { } }
    val adapter = remember { NfcTools.adapter(ctx) }
    Page(nav, "Diagnóstico") {
        SectionTitle("Aparelho")
        KeyValueRow("Fabricante / modelo", "${Build.MANUFACTURER} ${Build.MODEL}")
        KeyValueRow("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        KeyValueRow("NFC", when { adapter == null -> "ausente"; adapter.isEnabled -> "ligado"; else -> "desligado" })
        val checks = remember(refresh) {
            listOf(Permissions.NOTIFICATIONS, Permissions.EXACT_ALARMS, Permissions.BATTERY, Permissions.OVERLAY, Permissions.DND, Permissions.WRITE_SETTINGS)
                .map { Permissions.info(it)!! to Permissions.isGranted(ctx, it) }
        }
        checks.forEach { (p, ok) -> KeyValueRow(p.name, if (ok) "✓" else "✗ — toque em Permissões") }

        SectionTitle("Comportamento esperado das tags de automação")
        listOf(
            "App aberto" to "Lida pelo próprio app (reader mode). Tags por identificador ou UID funcionam.",
            "App minimizado / removido dos recentes" to "Tags com identificador gravado abrem a tela de execução automaticamente (filtro NDEF). Tags por UID só se a opção de UID em segundo plano estiver ativa.",
            "App interrompido à força (Forçar parada)" to "O Android bloqueia o app até que ele seja aberto manualmente. Abra o app uma vez para reativar.",
            "Tela bloqueada" to "O Android normalmente só lê tags com a tela desbloqueada (algumas Samsung leem na tela de bloqueio, mas abrem apps só após desbloquear).",
            "Tela desligada" to "O NFC fica inativo: nenhuma leitura acontece.",
            "NFC desativado" to "Nada é lido. Ative pelo painel rápido ou em Conexões.",
            "Outro app captura a tag" to "Se outro app tiver filtro para o mesmo conteúdo, o Android mostra um seletor. O registro AAR (Ajustes › Execução) força este app.",
            "Abrir apps a partir de automações" to "O Android só permite abrir outros apps quando este está visível. A tela de execução cuida disso; para gatilhos em segundo plano, conceda \"Sobrepor a outros apps\" ou use a notificação \"Toque para abrir\".",
            "Android 16 e URLs" to "Tags com URL http(s) abrem via ACTION_VIEW (navegador/App Links). As tags deste app usam um tipo externo próprio, então não dependem de URLs.",
        ).forEach { (t, d) -> Column(Modifier.padding(vertical = 4.dp)) { Text(t, fontWeight = FontWeight.SemiBold); Text(d, style = MaterialTheme.typography.bodySmall) } }

        SectionTitle("Restrições de segundo plano (Samsung)")
        if (Permissions.isSamsung) Banner("Aparelho Samsung detectado: o \"Device Care\" pode suspender apps pouco usados e atrasar horários e temporizadores.", "🔋",
            color = MaterialTheme.colorScheme.secondaryContainer)
        Text(
            "1. Configurações › Aplicativos › NFC Automations › Bateria › \"Sem restrições\".\n" +
                "2. Configurações › Assistência do aparelho › Bateria › Limites de uso em segundo plano: tire o app de \"Apps em suspensão\" e \"Apps em suspensão profunda\"; se quiser, adicione a \"Apps que nunca entram em suspensão\".\n" +
                "3. Desative \"Colocar apps não usados em suspensão\".\n" +
                "Nada disso é alterado automaticamente pelo app.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedButton(onClick = { runCatching { ctx.startActivity(Permissions.settingsIntent(ctx, Permissions.BATTERY)) } }) { Text("Otimização de bateria") }
            if (Permissions.isSamsung) OutlinedButton(onClick = { runCatching { ctx.startActivity(Permissions.samsungBatteryIntent(ctx)) } }) { Text("Device Care") }
        }
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        TextButton(onClick = { nav.navigate("permissions") }) { Text("Abrir Central de permissões") }
    }
}

@Composable
fun VariablesScreen(nav: NavController) {
    val c = LocalContext.current.appContainer
    val scope = rememberCoroutineScope()
    val persistent by c.variables.observePersistent.collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showInternal by remember { mutableStateOf(false) }
    val globals = remember(persistent) { c.variables.all(VarScope.GLOBAL) }
    Page(nav, "Variáveis") {
        Text("Persistentes continuam após fechar o app e reiniciar o celular. Globais duram até o app ser encerrado. Use \${nome} em textos, URLs e condições.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Persistentes", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { editing = "" to "" }) { Text("＋ Nova") }
        }
        persistent.filter { showInternal || !it.name.startsWith("__") }.forEach { v ->
            Row(Modifier.fillMaxWidth().clickable { editing = v.name to v.value }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(v.name, fontWeight = FontWeight.Medium); Text(v.value.take(120), style = MaterialTheme.typography.bodySmall) }
                IconButton(onClick = { scope.launch { c.variables.delete(VarScope.PERSISTENT, v.name) } }) { Icon(Icons.Default.Close, "Apagar") }
            }
        }
        SwitchRow("Mostrar estados internos (volume/brilho a restaurar)", null, showInternal) { showInternal = it }
        SectionTitle("Globais (nesta sessão)")
        if (globals.isEmpty()) Text("Nenhuma.", style = MaterialTheme.typography.bodySmall)
        globals.forEach { (k, v) -> KeyValueRow(k, v) }
    }
    editing?.let { (n0, v0) ->
        var n by remember(n0) { mutableStateOf(n0) }
        var v by remember(v0) { mutableStateOf(v0) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(if (n0.isEmpty()) "Nova variável" else "Editar variável") },
            text = {
                Column {
                    OutlinedTextField(n, { n = it.filter { ch -> ch.isLetterOrDigit() || ch in "_.-" } }, label = { Text("Nome") }, singleLine = true, enabled = n0.isEmpty())
                    OutlinedTextField(v, { v = it }, label = { Text("Valor") })
                }
            },
            confirmButton = { TextButton(enabled = n.isNotBlank() && n.first().isLetter(), onClick = { scope.launch { c.variables.set(VarScope.PERSISTENT, n, v) }; editing = null }) { Text("Salvar") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
fun BackupScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<ImportPreview?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try { preview = BackupIO.preview(ctx, BackupIO.readUri(ctx, uri)) } catch (e: Exception) { message = e.message }
        }
    }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            message = runCatching {
                val text = BackupIO.encode(BackupIO.build(ctx, null, true))
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                "Backup completo salvo."
            }.getOrElse { "Falha: ${it.message}" }
        }
    }
    Page(nav, "Backup e importação") {
        Text("Arquivos JSON versionados com automações, tags, apps web, categorias e variáveis. Credenciais (tokens) nunca são incluídas: apenas seus identificadores.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp))
        Button(onClick = { saver.launch("nfc-automations-backup.json") }, modifier = Modifier.fillMaxWidth()) { Text("Salvar backup completo") }
        OutlinedButton(onClick = { scope.launch { BackupIO.share(ctx, BackupIO.build(ctx, null, true), "nfc-automations-backup.json") } }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) { Text("Compartilhar backup completo") }
        OutlinedButton(onClick = { opener.launch(arrayOf("application/json", "*/*")) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) { Text("Importar arquivo…") }
        Text("Importações nunca executam nada: as automações chegam desativadas para você revisar permissões e destinos externos antes de ativar.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        SectionTitle("Sincronização")
        Text("A sincronização opcional entre dispositivos (Firebase com sua conta) está planejada para a Fase 6. Ela nunca é necessária para executar automações NFC e nunca sincronizará tokens ou credenciais.", style = MaterialTheme.typography.bodySmall)
        message?.let { Text(it, modifier = Modifier.padding(top = 12.dp)) }
    }
    preview?.let { p ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text("Prévia da importação") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    KeyValueRow("Versão do arquivo", "${p.file.version} (app ${p.file.appVersion.ifBlank { "?" }})")
                    KeyValueRow("Automações", "${p.file.automations.size} (${p.conflicts} já existem: receberão novo ID)")
                    KeyValueRow("Tags", p.tags.toString())
                    KeyValueRow("Apps web", p.webApps.toString())
                    if (p.hosts.isNotEmpty()) KeyValueRow("Servidores", p.hosts.joinToString())
                    if (p.packages.isNotEmpty()) KeyValueRow("Apps abertos", p.packages.joinToString())
                    if (p.permissions.isNotEmpty()) KeyValueRow("Permissões", p.permissions.mapNotNull { Permissions.info(it)?.name }.joinToString())
                    if (p.missingCredentials.isNotEmpty()) KeyValueRow("Credenciais a cadastrar", p.missingCredentials.joinToString())
                    p.warnings.forEach { Text("⚠️ $it", style = MaterialTheme.typography.bodySmall) }
                    Text("Tudo será importado DESATIVADO.", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(onClick = { val pp = p; preview = null; scope.launch { message = BackupIO.apply(ctx, pp) } }) { Text("Importar") } },
            dismissButton = { TextButton(onClick = { preview = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
fun DocsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val files = remember { runCatching { ctx.assets.list("docs")?.filter { it.endsWith(".md") }?.sorted() }.getOrNull().orEmpty() }
    var open by remember { mutableStateOf<String?>(null) }
    val text = remember(open) { open?.let { f -> runCatching { ctx.assets.open("docs/$f").use { it.readBytes().decodeToString() } }.getOrNull() } }
    Page(nav, open ?: "Documentação") {
        if (open == null) {
            if (files.isEmpty()) Text("Documentação não incluída nesta compilação.")
            files.forEach { f -> NavRow(f.removeSuffix(".md"), null) { open = f } }
        } else {
            TextButton(onClick = { open = null }) { Text("‹ Todos os documentos") }
            MarkdownText(text ?: "")
        }
    }
}

/** Renderização simples de Markdown (títulos, listas, código) para a documentação interna. */
@Composable
fun MarkdownText(md: String) {
    var inCode = false
    md.lines().forEach { line ->
        when {
            line.trim().startsWith("```") -> inCode = !inCode
            inCode -> Text(line, style = br.vitoria.nfcautomations.ui.theme.MonoStyle)
            line.startsWith("# ") -> Text(line.removePrefix("# "), fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
            line.startsWith("## ") -> Text(line.removePrefix("## "), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 10.dp))
            line.startsWith("### ") -> Text(line.removePrefix("### "), fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            line.isBlank() -> Spacer(Modifier.height(6.dp))
            else -> Text(line.replace("**", "").replace("`", ""), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
