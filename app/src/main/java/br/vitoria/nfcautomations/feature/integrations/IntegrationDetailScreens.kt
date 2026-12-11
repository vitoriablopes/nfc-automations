@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package br.vitoria.nfcautomations.feature.integrations

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import br.vitoria.nfcautomations.appContainer
import br.vitoria.nfcautomations.automation.actions.HttpSupport
import br.vitoria.nfcautomations.automation.actions.IntentBuilder
import br.vitoria.nfcautomations.automation.actions.WebAppActions
import br.vitoria.nfcautomations.automation.engine.ExecutionRunner
import br.vitoria.nfcautomations.automation.engine.JsonPath
import br.vitoria.nfcautomations.automation.engine.parseKeyValueLines
import br.vitoria.nfcautomations.core.database.AutomationEntity
import br.vitoria.nfcautomations.core.database.CredentialType
import br.vitoria.nfcautomations.core.database.WebAppEntity
import br.vitoria.nfcautomations.core.database.WebCommand
import br.vitoria.nfcautomations.core.database.WebCommandParam
import br.vitoria.nfcautomations.core.database.WebOpenMode
import br.vitoria.nfcautomations.core.database.WebRoute
import br.vitoria.nfcautomations.core.model.ActionStep
import br.vitoria.nfcautomations.core.model.ChoiceOption
import br.vitoria.nfcautomations.core.model.Flow
import br.vitoria.nfcautomations.core.model.newId
import br.vitoria.nfcautomations.feature.editor.CurlDialog
import br.vitoria.nfcautomations.integration.http.BodyType
import br.vitoria.nfcautomations.integration.http.CurlParser
import br.vitoria.nfcautomations.integration.http.HttpRequestSpec
import br.vitoria.nfcautomations.integration.http.HttpResult
import br.vitoria.nfcautomations.integration.spotify.SpotifyLinks
import br.vitoria.nfcautomations.ui.components.AppCard
import br.vitoria.nfcautomations.ui.components.ChoiceField
import br.vitoria.nfcautomations.ui.components.ConfirmDialog
import br.vitoria.nfcautomations.ui.components.EmojiBadge
import br.vitoria.nfcautomations.ui.components.EmojiPicker
import br.vitoria.nfcautomations.ui.components.EmptyState
import br.vitoria.nfcautomations.ui.components.Expandable
import br.vitoria.nfcautomations.ui.components.KeyValueRow
import br.vitoria.nfcautomations.ui.components.SectionTitle
import br.vitoria.nfcautomations.ui.components.SwitchRow
import br.vitoria.nfcautomations.ui.theme.MonoStyle
import kotlinx.coroutines.launch

@Composable
private fun BackScaffold(nav: NavController, title: String, actions: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title) },
            navigationIcon = { IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
            actions = { actions() },
        )
    }) { pad -> Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp)) { content(); Spacer(Modifier.height(48.dp)) } }
}

// ---------------------------------------------------------------- Spotify

@Composable
fun SpotifyScreen(nav: NavController) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val settings by c.settings.flow.collectAsState(initial = c.settingsCache)
    var clientId by remember(settings.spotifyClientId) { mutableStateOf(settings.spotifyClientId) }
    var redirect by remember(settings.spotifyRedirectUri) { mutableStateOf(settings.spotifyRedirectUri) }
    var status by remember { mutableStateOf<String?>(null) }
    var testLink by remember { mutableStateOf("") }
    val sha1 = remember { signingSha1(ctx) }
    BackScaffold(nav, "Spotify") {
        AppCard {
            Text("Estado", style = MaterialTheme.typography.titleSmall)
            KeyValueRow("SDK nesta compilação", if (c.spotify.sdkAvailable) "Sim (App Remote 0.8.0)" else "Não")
            KeyValueRow("App do Spotify", if (c.spotify.isSpotifyInstalled()) "Instalado" else "Não instalado")
            KeyValueRow("Client ID", if (settings.spotifyClientId.isBlank()) "Não configurado" else "Configurado")
            KeyValueRow("Conexão", if (c.spotify.isConnected()) "Conectado" else "Desconectado")
        }
        SectionTitle("Configuração")
        OutlinedTextField(clientId, { clientId = it.trim() }, label = { Text("Client ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(redirect, { redirect = it.trim() }, label = { Text("Redirect URI") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        Button(onClick = { scope.launch { c.settings.update { it.copy(spotifyClientId = clientId, spotifyRedirectUri = redirect) }; Toast.makeText(ctx, "Salvo", Toast.LENGTH_SHORT).show() } }, modifier = Modifier.padding(top = 8.dp)) { Text("Salvar") }
        Text("O Client Secret nunca é necessário nem armazenado: o App Remote autoriza pelo próprio app do Spotify.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))

        SectionTitle("Dados para o painel do Spotify")
        KeyValueRow("Package name", ctx.packageName, copyable = true)
        KeyValueRow("SHA-1 da assinatura", sha1, copyable = true)
        KeyValueRow("Redirect URI", redirect, copyable = true)
        Text(
            "1. Em developer.spotify.com › Dashboard, crie um app e marque \"Android\".\n" +
                "2. Cadastre o package name e o SHA-1 acima, e a Redirect URI.\n" +
                "3. Copie o Client ID para cá e toque em Conectar (o Spotify pedirá autorização uma vez).\n" +
                "4. Em modo de desenvolvimento, adicione sua conta em \"User Management\".\n" +
                "Atenção: se o APK for assinado com outra chave, o SHA-1 muda e precisa ser recadastrado (veja BUILD.md).",
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://developer.spotify.com/dashboard"))) }) { Text("Abrir painel do Spotify") }

        SectionTitle("Testes")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                status = "Conectando…"
                scope.launch { status = c.spotify.connect(settings.spotifyClientId, settings.spotifyRedirectUri, true).exceptionOrNull()?.message ?: "Conectado ✓" }
            }) { Text("Conectar / testar") }
            OutlinedButton(onClick = { c.spotify.disconnect(); status = "Desconectado" }) { Text("Desconectar") }
        }
        OutlinedTextField(testLink, { testLink = it }, label = { Text("Link para testar reprodução") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        SpotifyLinks.parse(testLink)?.let { Text("${it.typeLabel}: ${it.uri}", style = MaterialTheme.typography.bodySmall) }
        OutlinedButton(onClick = {
            val p = SpotifyLinks.parse(testLink) ?: run { status = "Link não reconhecido"; return@OutlinedButton }
            status = "Reproduzindo…"
            scope.launch {
                val conn = c.spotify.connect(settings.spotifyClientId, settings.spotifyRedirectUri, true)
                if (conn.isFailure) { status = conn.exceptionOrNull()?.message; return@launch }
                val r = c.spotify.play(p.uri)
                status = r.exceptionOrNull()?.message ?: run {
                    kotlinx.coroutines.delay(1200)
                    c.spotify.nowPlaying().getOrNull()?.let { "Tocando: ${it.trackName} — ${it.artist}" } ?: "Comando aceito"
                }
            }
        }, modifier = Modifier.padding(top = 6.dp)) { Text("Testar reprodução") }
        status?.let { Text(it, modifier = Modifier.padding(top = 8.dp)) }
        TextButton(onClick = { clip.setText(AnnotatedString(sha1)) }) { Text("Copiar SHA-1") }
    }
}

// ---------------------------------------------------------------- Credenciais

@Composable
fun CredentialsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val scope = rememberCoroutineScope()
    val creds by c.credentials.all.collectAsState(initial = emptyList())
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }
    BackScaffold(nav, "Credenciais", actions = { TextButton(onClick = { adding = true }) { Text("＋ Nova") } }) {
        Text("Tokens e chaves ficam criptografados com uma chave do Android Keystore, nunca aparecem nas automações exportadas, no histórico ou em backups. As automações guardam só o identificador (ex.: oficina-api).",
            style = MaterialTheme.typography.bodySmall)
        if (creds.isEmpty()) EmptyState("🔑", "Nenhuma credencial", "Cadastre um token para usar em requisições HTTP e comandos dos seus apps.")
        creds.forEach { cr ->
            AppCard(Modifier.padding(top = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(cr.label, style = MaterialTheme.typography.titleSmall)
                        Text("${cr.id} · ${cr.type.label}" + if (cr.allowedHosts.isNotBlank()) " · hosts: ${cr.allowedHosts}" else "", style = MaterialTheme.typography.bodySmall)
                        Text("Valor: ••••••••", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { deleting = cr.id }) { Icon(Icons.Default.Close, "Excluir") }
                }
            }
        }
    }
    if (adding) CredentialDialog(onDismiss = { adding = false }) { id, label, type, secret, keyName, placement, user, hosts ->
        scope.launch { c.credentials.save(id, label, type, secret, keyName, placement, user, hosts); adding = false }
    }
    deleting?.let { id ->
        ConfirmDialog("Excluir credencial \"$id\"?", "Automações que a usam passarão a falhar com \"credencial não encontrada\".", confirmLabel = "Excluir", destructive = true,
            onConfirm = { scope.launch { c.credentials.delete(id) }; deleting = null }, onDismiss = { deleting = null })
    }
}

@Composable
private fun CredentialDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, CredentialType, String, String, String, String, String) -> Unit,
) {
    var id by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(CredentialType.BEARER) }
    var secret by remember { mutableStateOf("") }
    var keyName by remember { mutableStateOf("X-API-Key") }
    var placement by remember { mutableStateOf("header") }
    var user by remember { mutableStateOf("") }
    var hosts by remember { mutableStateOf("") }
    val idOk = Regex("^[a-z0-9][a-z0-9_.-]{1,40}$").matches(id)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nova credencial") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(id, { id = it.lowercase().replace(' ', '-') }, label = { Text("Identificador (ex.: oficina-api)") }, singleLine = true, isError = id.isNotEmpty() && !idOk)
                OutlinedTextField(label, { label = it }, label = { Text("Nome") }, singleLine = true)
                ChoiceField("Tipo", type.name, CredentialType.entries.map { ChoiceOption(it.name, it.label) }) { type = CredentialType.valueOf(it) }
                if (type == CredentialType.API_KEY) {
                    OutlinedTextField(keyName, { keyName = it }, label = { Text("Nome do cabeçalho/parâmetro") }, singleLine = true)
                    ChoiceField("Enviar em", placement, listOf(ChoiceOption("header", "Cabeçalho"), ChoiceOption("query", "Parâmetro da URL"))) { placement = it }
                }
                if (type == CredentialType.BASIC) OutlinedTextField(user, { user = it }, label = { Text("Usuário") }, singleLine = true)
                OutlinedTextField(secret, { secret = it }, label = { Text(if (type == CredentialType.BASIC) "Senha" else "Token / chave") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                OutlinedTextField(hosts, { hosts = it }, label = { Text("Hosts permitidos (opcional)") }, placeholder = { Text("api.exemplo.com, workers.dev") }, singleLine = true)
                Text("Restringir hosts impede que a credencial seja enviada a outro servidor por engano. Só é enviada por HTTPS.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(enabled = idOk && label.isNotBlank() && secret.isNotBlank(), onClick = { onSave(id, label, type, secret, keyName, placement, user, hosts) }) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

// ---------------------------------------------------------------- Apps web

@Composable
fun WebAppsScreen(nav: NavController) {
    val c = LocalContext.current.appContainer
    val apps by c.db.webApps().observeAll().collectAsState(initial = emptyList())
    BackScaffold(nav, "Apps web personalizados", actions = { TextButton(onClick = { nav.navigate("webapp/new") }) { Text("＋ Novo") } }) {
        Text("Cadastre seus apps (ex.: hospedados no GitHub Pages) com as rotas que podem ser abertas e os comandos que eles aceitam via API. Os exemplos são ilustrativos: use as rotas e endpoints reais dos seus apps.",
            style = MaterialTheme.typography.bodySmall)
        if (apps.isEmpty()) EmptyState("🧩", "Nenhum app cadastrado", "Ex.: Oficina, com as rotas /#/study/calculo-3 e /#/timer?duration=45.")
        apps.forEach { a ->
            AppCard(Modifier.padding(top = 8.dp), onClick = { nav.navigate("webapp/${a.id}") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EmojiBadge(a.icon, a.color, 36)
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(a.name, style = MaterialTheme.typography.titleSmall)
                        Text("${a.baseUrl} · ${a.routes.size} rotas · ${a.commands.size} comandos", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun WebAppEditorScreen(nav: NavController, id: String) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val scope = rememberCoroutineScope()
    var app by remember { mutableStateOf<WebAppEntity?>(null) }
    var editCmd by remember { mutableStateOf<WebCommand?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val creds by c.credentials.all.collectAsState(initial = emptyList())
    LaunchedEffect(id) { app = if (id == "new") WebAppEntity(newId(), "", "https://") else c.db.webApps().get(id) }
    val a = app ?: return
    fun upd(f: (WebAppEntity) -> WebAppEntity) { app = f(a) }
    BackScaffold(nav, if (id == "new") "Novo app web" else a.name, actions = {
        TextButton(enabled = a.name.isNotBlank() && a.baseUrl.startsWith("https://"), onClick = {
            scope.launch { c.db.webApps().upsert(a.copy(updatedAt = System.currentTimeMillis())); nav.popBackStack() }
        }) { Text("Salvar") }
    }) {
        OutlinedTextField(a.name, { v -> upd { it.copy(name = v) } }, label = { Text("Nome *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(a.baseUrl, { v -> upd { it.copy(baseUrl = v.trim()) } }, label = { Text("URL base *") }, placeholder = { Text("https://usuario.github.io/oficina") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        OutlinedTextField(a.apiBaseUrl, { v -> upd { it.copy(apiBaseUrl = v.trim()) } }, label = { Text("URL da API (opcional)") }, placeholder = { Text("https://oficina-api.usuario.workers.dev") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        ChoiceField("Abrir páginas", a.openMode.name, WebOpenMode.entries.map { ChoiceOption(it.name, it.label) }) { v -> upd { it.copy(openMode = WebOpenMode.valueOf(v)) } }
        ChoiceField("Credencial padrão dos comandos", a.defaultCredentialId ?: "", listOf(ChoiceOption("", "Nenhuma")) + creds.map { ChoiceOption(it.id, it.label) }) { v -> upd { it.copy(defaultCredentialId = v.ifBlank { null }) } }
        Expandable("Ícone") { EmojiPicker(a.icon) { e -> upd { it.copy(icon = e) } } }

        SectionTitle("Rotas (páginas)") { TextButton(onClick = { upd { it.copy(routes = it.routes + WebRoute(newId(), "", "/#/")) } }) { Text("＋ Rota") } }
        a.routes.forEachIndexed { i, r ->
            AppCard(Modifier.padding(bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        OutlinedTextField(r.name, { v -> upd { it.copy(routes = it.routes.toMutableList().also { l -> l[i] = r.copy(name = v) }) } }, label = { Text("Nome (ex.: Cálculo 3)") }, singleLine = true)
                        OutlinedTextField(r.path, { v -> upd { it.copy(routes = it.routes.toMutableList().also { l -> l[i] = r.copy(path = v) }) } }, label = { Text("Caminho (ex.: /#/study/calculo-3)") }, singleLine = true)
                    }
                    IconButton(onClick = { upd { it.copy(routes = it.routes.filterIndexed { j, _ -> j != i }) } }) { Icon(Icons.Default.Close, "Remover") }
                }
                TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(WebAppActions.routeUrl(a, r.path, "")))) }) { Text("Abrir para testar") }
            }
        }

        SectionTitle("Comandos (API)") { TextButton(onClick = { editCmd = WebCommand(newId(), "", endpoint = "/") }) { Text("＋ Comando") } }
        a.commands.forEach { cmd ->
            AppCard(Modifier.padding(bottom = 6.dp), onClick = { editCmd = cmd }) {
                Text(cmd.name.ifBlank { "(sem nome)" }, style = MaterialTheme.typography.titleSmall)
                Text("${cmd.method} ${cmd.endpoint} · ${cmd.params.size} parâmetro(s)" + if (cmd.requireConfirmation) " · pede confirmação" else "", style = MaterialTheme.typography.bodySmall)
            }
        }
        Text("Veja INTEGRATIONS.md (Ajustes › Documentação) para adaptar seus apps: rotas em SPA, Worker com Firebase Auth, idempotência.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        if (id != "new") TextButton(onClick = { confirmDelete = true }) { Text("Excluir app", color = MaterialTheme.colorScheme.error) }
    }
    editCmd?.let { cmd ->
        CommandDialog(cmd, creds.map { ChoiceOption(it.id, it.label) }, onDismiss = { editCmd = null }, onDelete = {
            upd { it.copy(commands = it.commands.filterNot { x -> x.id == cmd.id }) }; editCmd = null
        }) { n ->
            upd { it.copy(commands = if (it.commands.any { x -> x.id == n.id }) it.commands.map { x -> if (x.id == n.id) n else x } else it.commands + n) }
            editCmd = null
        }
    }
    if (confirmDelete) ConfirmDialog("Excluir ${a.name}?", "Ações que usam este app passarão a falhar.", confirmLabel = "Excluir", destructive = true,
        onConfirm = { scope.launch { c.db.webApps().delete(a.id); nav.popBackStack() } }, onDismiss = { confirmDelete = false })
}

@Composable
private fun CommandDialog(cmd: WebCommand, creds: List<ChoiceOption>, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (WebCommand) -> Unit) {
    var c by remember { mutableStateOf(cmd) }
    var paramsText by remember { mutableStateOf(cmd.params.joinToString("\n") { "${it.key}|${it.label}|${it.default}|${it.type}" }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Comando") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(c.name, { c = c.copy(name = it) }, label = { Text("Nome (ex.: Iniciar sessão de estudos)") }, singleLine = true)
                OutlinedTextField(c.description, { c = c.copy(description = it) }, label = { Text("Descrição") })
                ChoiceField("Método", c.method, listOf("GET", "POST", "PUT", "PATCH", "DELETE").map { ChoiceOption(it, it) }) { c = c.copy(method = it) }
                OutlinedTextField(c.endpoint, { c = c.copy(endpoint = it.trim()) }, label = { Text("Endpoint (ex.: /automations/start-study)") }, singleLine = true)
                OutlinedTextField(paramsText, { paramsText = it }, label = { Text("Parâmetros: chave|Rótulo|padrão|tipo") }, minLines = 3,
                    placeholder = { Text("subject|Matéria|calculo-3|text\nduration|Duração (min)|45|number\nsource|Origem|nfc|text") })
                Expandable("Avançado") {
                    OutlinedTextField(c.bodyTemplate, { c = c.copy(bodyTemplate = it) }, label = { Text("Corpo JSON (opcional, aceita \${parametro})") }, minLines = 3)
                    ChoiceField("Credencial", c.credentialId ?: "", listOf(ChoiceOption("", "Padrão do app")) + creds) { c = c.copy(credentialId = it.ifBlank { null }) }
                    SwitchRow("Pedir confirmação ao executar", null, c.requireConfirmation) { c = c.copy(requireConfirmation = it) }
                    OutlinedTextField(c.successMessage, { c = c.copy(successMessage = it) }, label = { Text("Mensagem de sucesso") }, singleLine = true)
                    OutlinedTextField(c.errorMessage, { c = c.copy(errorMessage = it) }, label = { Text("Mensagem de erro") }, singleLine = true)
                    OutlinedTextField(c.responseFields, { c = c.copy(responseFields = it) }, label = { Text("Campos da resposta (variavel=caminho)") }, minLines = 2)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = c.name.isNotBlank() && c.endpoint.isNotBlank(), onClick = {
                val params = paramsText.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
                    val p = line.split('|')
                    WebCommandParam(p[0].trim(), p.getOrElse(1) { p[0] }.trim(), p.getOrElse(2) { "" }.trim(), p.getOrElse(3) { "text" }.trim())
                }
                onSave(c.copy(params = params))
            }) { Text("OK") }
        },
        dismissButton = { Row { TextButton(onClick = onDelete) { Text("Excluir") }; TextButton(onClick = onDismiss) { Text("Cancelar") } } },
    )
}

// ---------------------------------------------------------------- Construtor HTTP

@Composable
fun HttpBuilderScreen(nav: NavController) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val creds by c.credentials.all.collectAsState(initial = emptyList())
    var method by remember { mutableStateOf("GET") }
    var url by remember { mutableStateOf("https://") }
    var cred by remember { mutableStateOf("") }
    var headers by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var bodyType by remember { mutableStateOf("none") }
    var body by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<HttpResult?>(null) }
    var running by remember { mutableStateOf(false) }
    var curl by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    fun params() = mapOf(
        "method" to method, "url" to url, "credential" to cred, "headers" to headers, "query" to query,
        "bodyType" to bodyType, if (bodyType == "json") "bodyJson" to body else "bodyText" to body,
    )

    BackScaffold(nav, "Requisição HTTP", actions = { TextButton(onClick = { curl = true }) { Text("cURL") } }) {
        ChoiceField("Método", method, listOf("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD").map { ChoiceOption(it, it) }) { method = it }
        OutlinedTextField(url, { url = it.trim() }, label = { Text("URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        ChoiceField("Credencial", cred, listOf(ChoiceOption("", "Sem autenticação")) + creds.map { ChoiceOption(it.id, it.label) }) { cred = it }
        OutlinedTextField(query, { query = it }, label = { Text("Query (chave=valor por linha)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(headers, { headers = it }, label = { Text("Headers (Nome: valor por linha)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        if (method !in setOf("GET", "HEAD")) {
            ChoiceField("Corpo", bodyType, listOf(ChoiceOption("none", "Sem corpo"), ChoiceOption("json", "JSON"), ChoiceOption("text", "Texto"))) { bodyType = it }
            if (bodyType != "none") OutlinedTextField(body, { body = it }, label = { Text("Corpo") }, minLines = 4, modifier = Modifier.fillMaxWidth(), textStyle = MonoStyle)
        }
        Text("Variáveis \${…} só são substituídas durante a execução de automações; aqui os valores são enviados como estão.", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            Button(enabled = !running, onClick = {
                running = true; err = null; result = null
                scope.launch {
                    when (val auth = HttpSupport.resolveAuth(c.credentials, cred.ifBlank { null }, url)) {
                        is HttpSupport.AuthResolution.Error -> err = auth.message
                        is HttpSupport.AuthResolution.Ok -> {
                            val bt = when (bodyType) { "json" -> BodyType.JSON; "text" -> BodyType.TEXT; else -> BodyType.NONE }
                            if (bt == BodyType.JSON && body.isNotBlank() && JsonPath.parse(body) == null) err = "JSON inválido"
                            else result = c.http.execute(HttpRequestSpec(method, url, parseKeyValueLines(query), parseKeyValueLines(headers), bt, body, auth = auth.auth))
                        }
                    }
                    running = false
                }
            }) { Text(if (running) "Enviando…" else "Testar") }
            OutlinedButton(onClick = {
                val hs = parseKeyValueLines(headers) + (if (cred.isNotBlank()) listOf("Authorization" to "<credencial $cred>") else emptyList())
                clip.setText(AnnotatedString(CurlParser.toCurl(method, url, hs, if (bodyType == "none") "" else body)))
                Toast.makeText(ctx, "cURL copiado (sem segredos)", Toast.LENGTH_SHORT).show()
            }) { Text("Copiar cURL") }
            OutlinedButton(onClick = {
                scope.launch {
                    val a = AutomationEntity(id = newId(), name = "Requisição ${method} ${Uri.parse(url).host ?: ""}", icon = "🌐", category = "HTTP",
                        flow = Flow(listOf(ActionStep(type = "http.request", params = params().filterValues { it.isNotBlank() }, outputVar = "http"))))
                    c.automations.save(a, emptyList())
                    nav.navigate("editor/${a.id}")
                }
            }) { Text("Salvar como automação") }
        }
        err?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
        result?.let { r ->
            SectionTitle("Resposta")
            AppCard {
                Text(if (r.error != null) "Erro: ${r.error}" else "HTTP ${r.status} ${r.statusMessage}", style = MaterialTheme.typography.titleSmall,
                    color = if (r.isSuccess) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error)
                Text("Duração: ${ExecutionRunner.formatDuration(r.durationMs)} · tentativas: ${r.attempts}", style = MaterialTheme.typography.bodySmall)
                Expandable("Headers (${r.headers.size})") { r.headers.forEach { (k, v) -> KeyValueRow(k, v) } }
                val pretty = remember(r.body) { JsonPath.parse(r.body)?.let { kotlinx.serialization.json.Json { prettyPrint = true }.encodeToString(kotlinx.serialization.json.JsonElement.serializer(), it) } ?: r.body }
                Text(pretty.take(20_000), style = MonoStyle, modifier = Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState()).clickable { clip.setText(AnnotatedString(r.body)) })
            }
        }
    }
    if (curl) CurlDialog(onDismiss = { curl = false }) { r ->
        method = r.method; url = r.url
        headers = r.headers.filterNot { it.first.equals("authorization", true) }.joinToString("\n") { "${it.first}: ${it.second}" }
        body = r.body
        bodyType = if (r.body.isEmpty()) "none" else if (r.headers.any { it.second.contains("json", true) }) "json" else "text"
        curl = false
    }
}

// ---------------------------------------------------------------- Testador de Intents

private data class IntentTemplate(val name: String, val action: String, val data: String = "", val mime: String = "", val extras: String = "", val categories: String = "")

private val INTENT_TEMPLATES = listOf(
    IntentTemplate("Discador com número", Intent.ACTION_DIAL, "tel:+5521999999999"),
    IntentTemplate("Abrir site", Intent.ACTION_VIEW, "https://www.ufrj.br"),
    IntentTemplate("Mapa: busca", Intent.ACTION_VIEW, "geo:0,0?q=Centro+de+Tecnologia+UFRJ"),
    IntentTemplate("Compartilhar texto", Intent.ACTION_SEND, mime = "text/plain", extras = "string:android.intent.extra.TEXT=Olá"),
    IntentTemplate("Câmera (foto)", "android.media.action.STILL_IMAGE_CAMERA"),
    IntentTemplate("Alarme no Relógio", "android.intent.action.SET_ALARM", extras = "int:android.intent.extra.alarm.HOUR=7\nint:android.intent.extra.alarm.MINUTES=0\nbool:android.intent.extra.alarm.SKIP_UI=false"),
    IntentTemplate("Configurações de Wi-Fi", "android.settings.WIFI_SETTINGS"),
    IntentTemplate("Configurações de Bluetooth", "android.settings.BLUETOOTH_SETTINGS"),
    IntentTemplate("Nova nota no Keep (texto)", Intent.ACTION_SEND, mime = "text/plain", extras = "string:android.intent.extra.TEXT=Nota"),
    IntentTemplate("Pesquisa na web", Intent.ACTION_WEB_SEARCH, extras = "string:query=NFC Forum"),
)

@Composable
fun IntentTesterScreen(nav: NavController) {
    val ctx = LocalContext.current
    val c = ctx.appContainer
    val scope = rememberCoroutineScope()
    var method by remember { mutableStateOf("activity") }
    var action by remember { mutableStateOf(Intent.ACTION_VIEW) }
    var data by remember { mutableStateOf("") }
    var mime by remember { mutableStateOf("") }
    var pkg by remember { mutableStateOf("") }
    var component by remember { mutableStateOf("") }
    var categories by remember { mutableStateOf("") }
    var extras by remember { mutableStateOf("") }
    var flags by remember { mutableStateOf("") }
    var report by remember { mutableStateOf<String?>(null) }
    fun spec() = IntentBuilder.Spec(action, data, mime, pkg, component, categories.lines(), parseKeyValueLines(extras), flags.lines())

    BackScaffold(nav, "Testar Intent") {
        ChoiceField("Modelo", "", INTENT_TEMPLATES.mapIndexed { i, t -> ChoiceOption(i.toString(), t.name) }) { v ->
            val t = INTENT_TEMPLATES[v.toInt()]
            action = t.action; data = t.data; mime = t.mime; extras = t.extras; categories = t.categories; pkg = ""; component = ""
        }
        ChoiceField("Método", method, listOf(ChoiceOption("activity", "startActivity"), ChoiceOption("broadcast", "sendBroadcast"), ChoiceOption("service", "startService"))) { method = it }
        OutlinedTextField(action, { action = it.trim() }, label = { Text("Action") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(data, { data = it.trim() }, label = { Text("Data URI") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(mime, { mime = it.trim() }, label = { Text("MIME type") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pkg, { pkg = it.trim() }, label = { Text("Package") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(component, { component = it.trim() }, label = { Text("Component (pacote/.Classe)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(categories, { categories = it }, label = { Text("Categories (uma por linha)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(extras, { extras = it }, label = { Text("Extras (tipo:chave=valor)") }, minLines = 2, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(flags, { flags = it }, label = { Text("Flags (" + IntentBuilder.flagNames.take(4).joinToString() + "…)") }, modifier = Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            Button(onClick = {
                report = try {
                    val i = IntentBuilder.build(ctx, spec())
                    val res = IntentBuilder.resolve(ctx, i, method)
                    buildString {
                        appendLine("Intent: ${i.toUri(Intent.URI_INTENT_SCHEME)}")
                        appendLine()
                        appendLine("Pode ser recebido por (${res.receivers.size}):")
                        res.receivers.take(15).forEach { appendLine("• $it") }
                        if (res.problems.isNotEmpty()) { appendLine(); appendLine("Problemas:"); res.problems.forEach { appendLine("• $it") } }
                        if (method == "activity" && i.component == null && i.`package` == null && res.receivers.size > 1) appendLine("\nVárias opções: o Android pode mostrar um seletor.")
                    }
                } catch (e: Exception) { "Erro: ${e.message}" }
            }) { Text("Testar (resolver)") }
            OutlinedButton(onClick = {
                report = try {
                    val i = IntentBuilder.build(ctx, spec())
                    when (method) {
                        "broadcast" -> { ctx.sendBroadcast(i); "Broadcast enviado" }
                        "service" -> { ctx.startService(i); "Serviço iniciado" }
                        else -> { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "Activity iniciada" }
                    }
                } catch (e: Exception) { "Erro ao enviar: ${e.message}" }
            }) { Text("Enviar agora") }
            OutlinedButton(onClick = {
                scope.launch {
                    val p = mapOf("method" to method, "action" to action, "data" to data, "mime" to mime, "package" to pkg, "component" to component,
                        "categories" to categories, "extras" to extras, "flags" to flags).filterValues { it.isNotBlank() }
                    val a = AutomationEntity(id = newId(), name = "Intent: ${action.substringAfterLast('.')}", icon = "🛰️", category = "Intents",
                        flow = Flow(listOf(ActionStep(type = "app.intent", params = p))))
                    c.automations.save(a, emptyList())
                    nav.navigate("editor/${a.id}")
                }
            }) { Text("Salvar como automação") }
        }
        report?.let { AppCard(Modifier.padding(top = 10.dp)) { Text(it, style = MonoStyle) } }
    }
}
