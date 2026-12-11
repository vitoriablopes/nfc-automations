package br.vitoria.nfcautomations.automation.actions

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import br.vitoria.nfcautomations.automation.engine.ActionCall
import br.vitoria.nfcautomations.automation.engine.ActionResult
import br.vitoria.nfcautomations.automation.engine.ExecutionRunner
import br.vitoria.nfcautomations.automation.engine.Interpolator
import br.vitoria.nfcautomations.automation.engine.JsonPath
import br.vitoria.nfcautomations.automation.engine.parseKeyValueLines
import br.vitoria.nfcautomations.core.data.CredentialRepository
import br.vitoria.nfcautomations.core.database.CredentialType
import br.vitoria.nfcautomations.core.database.WebAppEntity
import br.vitoria.nfcautomations.core.database.WebOpenMode
import br.vitoria.nfcautomations.core.model.ActionCategory
import br.vitoria.nfcautomations.core.model.ActionDefinition
import br.vitoria.nfcautomations.core.model.EscapeMode
import br.vitoria.nfcautomations.core.model.ParamSpec
import br.vitoria.nfcautomations.core.model.ParamType
import br.vitoria.nfcautomations.core.model.choices
import br.vitoria.nfcautomations.integration.http.BodyType
import br.vitoria.nfcautomations.integration.http.HttpAuth
import br.vitoria.nfcautomations.integration.http.HttpEngine
import br.vitoria.nfcautomations.integration.http.HttpRequestSpec
import br.vitoria.nfcautomations.integration.http.HttpResult
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Utilitários compartilhados entre a ação HTTP, os comandos de apps web e o construtor de requisições. */
object HttpSupport {

    sealed class AuthResolution {
        data class Ok(val auth: HttpAuth) : AuthResolution()
        data class Error(val message: String) : AuthResolution()
    }

    suspend fun resolveAuth(credentials: CredentialRepository, credentialId: String?, url: String): AuthResolution {
        if (credentialId.isNullOrBlank()) return AuthResolution.Ok(HttpAuth.None)
        val r = credentials.resolve(credentialId) ?: return AuthResolution.Error("Credencial \"$credentialId\" não encontrada (ou não pôde ser descriptografada; cadastre-a novamente)")
        val host = url.toHttpUrlOrNull()?.host ?: return AuthResolution.Error("URL inválida")
        val allowed = r.entity.allowedHosts.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (allowed.isNotEmpty() && allowed.none { host == it || host.endsWith(".$it") }) {
            return AuthResolution.Error("A credencial \"$credentialId\" não está autorizada para o host $host")
        }
        if (!url.trim().startsWith("https://")) return AuthResolution.Error("Credenciais só são enviadas por HTTPS")
        val auth = when (r.entity.type) {
            CredentialType.BEARER, CredentialType.OAUTH_TOKEN -> HttpAuth.Bearer(r.secret)
            CredentialType.API_KEY -> HttpAuth.ApiKey(r.entity.keyName.ifBlank { "X-API-Key" }, r.secret, r.entity.placement == "query")
            CredentialType.BASIC -> HttpAuth.Basic(r.entity.username, r.secret)
        }
        return AuthResolution.Ok(auth)
    }

    fun statusRange(spec: String): (Int) -> Boolean {
        val parts = spec.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return { it in 200..299 }
        return { code ->
            parts.any { p ->
                if (p.contains('-')) {
                    val a = p.substringBefore('-').trim().toIntOrNull() ?: 0
                    val b = p.substringAfter('-').trim().toIntOrNull() ?: 0
                    code in a..b
                } else p.toIntOrNull() == code
            }
        }
    }

    fun hintFor(status: Int): String = when (status) {
        0 -> ""
        401 -> " — autenticação recusada: revise a credencial"
        403 -> " — acesso negado: verifique permissões/regras de segurança"
        404 -> " — endereço não encontrado"
        408, 504 -> " — o servidor demorou demais"
        409 -> " — conflito (talvez a ação já tenha sido registrada)"
        422, 400 -> " — dados enviados inválidos"
        429 -> " — limite de requisições atingido"
        in 500..599 -> " — erro no servidor"
        else -> ""
    }

    /** Aplica extrações "variavel=caminho.json" nas variáveis locais. */
    fun extract(call: ActionCall, body: String, lines: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((name, path) in parseKeyValueLines(lines)) {
            val v = JsonPath.extract(body, path) ?: ""
            call.ctx.locals[name] = v
            out[name] = v
        }
        return out
    }

    fun toResult(call: ActionCall, res: HttpResult, ok: (Int) -> Boolean, extractLines: String, label: String): ActionResult {
        val outputs = linkedMapOf(
            "status" to res.status.toString(),
            "body" to res.body.take(20_000),
            "duration_ms" to res.durationMs.toString(),
            "content_type" to (res.headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value ?: ""),
            "attempts" to res.attempts.toString(),
        )
        if (res.error != null) return ActionResult.failed("$label: ${res.error}", outputs)
        val extracted = extract(call, res.body, extractLines)
        outputs.putAll(extracted.mapKeys { "extract.${it.key}" })
        val summary = "$label: HTTP ${res.status} ${res.statusMessage} em ${ExecutionRunner.formatDuration(res.durationMs)}" +
            (if (res.attempts > 1) " (${res.attempts} tentativas)" else "")
        return if (ok(res.status)) ActionResult.verified(summary, outputs, main = res.body.take(20_000))
        else ActionResult.failed(summary + hintFor(res.status), outputs)
    }
}

object HttpActions {
    fun register(c: ActionCatalog, env: ActionEnv) {
        c.register(
            ActionDefinition(
                "http.request", "Requisição HTTP", ActionCategory.HTTP,
                "Chama qualquer API REST ou webhook (GET, POST, PUT, PATCH, DELETE, HEAD) com autenticação por credencial cadastrada.", "🌐",
                params = listOf(
                    ParamSpec("method", "Método", ParamType.CHOICE, default = "GET", options = choices("GET" to "GET", "POST" to "POST", "PUT" to "PUT", "PATCH" to "PATCH", "DELETE" to "DELETE", "HEAD" to "HEAD")),
                    ParamSpec("url", "URL", ParamType.URL, required = true, escape = EscapeMode.URL, placeholder = "https://api.exemplo.com/…"),
                    ParamSpec("credential", "Credencial", ParamType.CREDENTIAL, help = "Tokens nunca ficam na automação: ela guarda só o identificador da credencial."),
                    ParamSpec("bodyType", "Corpo", ParamType.CHOICE, default = "none", visibleWhenKey = "method", visibleWhenValues = setOf("POST", "PUT", "PATCH", "DELETE"),
                        options = choices("none" to "Sem corpo", "json" to "JSON", "text" to "Texto", "form" to "Form URL Encoded", "multipart" to "Multipart")),
                    ParamSpec("bodyJson", "JSON", ParamType.MULTILINE, escape = EscapeMode.JSON, visibleWhenKey = "bodyType", visibleWhenValues = setOf("json"),
                        placeholder = "{\n  \"subject\": \"\${materia}\"\n}", help = "Variáveis dentro de aspas são escapadas para JSON automaticamente."),
                    ParamSpec("bodyText", "Texto", ParamType.MULTILINE, visibleWhenKey = "bodyType", visibleWhenValues = setOf("text")),
                    ParamSpec("formFields", "Campos (chave=valor)", ParamType.KEY_VALUE_LINES, visibleWhenKey = "bodyType", visibleWhenValues = setOf("form", "multipart")),
                    ParamSpec("query", "Query parameters (chave=valor)", ParamType.KEY_VALUE_LINES, advanced = true),
                    ParamSpec("headers", "Headers (Nome: valor)", ParamType.KEY_VALUE_LINES, escape = EscapeMode.HEADER, advanced = true),
                    ParamSpec("contentType", "Content-Type personalizado", advanced = true),
                    ParamSpec("timeout", "Timeout (segundos)", ParamType.INTEGER, default = "20", min = 1, max = 300, advanced = true),
                    ParamSpec("success", "Status considerados sucesso", default = "200-299", advanced = true, help = "Ex.: 200-299, 304"),
                    ParamSpec("retries", "Tentativas extras", ParamType.INTEGER, default = "0", min = 0, max = 5, advanced = true,
                        help = "Para POST/PATCH só repete se \"Permitir repetir\" estiver ativo."),
                    ParamSpec("retryOn", "Repetir nos status", default = "429,502,503,504", advanced = true),
                    ParamSpec("allowUnsafeRetry", "Permitir repetir POST/PATCH (o servidor deve ser idempotente)", ParamType.BOOLEAN, default = "false", advanced = true),
                    ParamSpec("idempotency", "Enviar Idempotency-Key", ParamType.BOOLEAN, default = "true", advanced = true),
                    ParamSpec("allowHttp", "Permitir HTTP sem criptografia", ParamType.BOOLEAN, default = "false", advanced = true),
                    ParamSpec("extract", "Extrair do JSON (variavel=caminho)", ParamType.KEY_VALUE_LINES, advanced = true, placeholder = "sessao=data.session.id"),
                ),
                outputs = listOf("status", "body", "duration_ms", "content_type", "attempts"),
                errors = listOf("Falha de rede", "HTTP 4xx/5xx", "Credencial ausente ou não autorizada para o host"),
                retrySafe = false,
                integration = "http",
                timeoutMs = 0,
                docs = "Defina \"Variável de saída\" (ex.: http) para usar \${http.status} e \${http.body} nas próximas ações e na condição \"Resultado de requisição HTTP\".",
            ),
        ) { call -> executeHttp(call, env) }
    }

    private suspend fun executeHttp(call: ActionCall, env: ActionEnv): ActionResult {
        val url = call.str("url").trim()
        val method = call.str("method").ifBlank { "GET" }.uppercase()
        val auth = when (val a = HttpSupport.resolveAuth(env.credentials, call.strOrNull("credential"), url)) {
            is HttpSupport.AuthResolution.Error -> return ActionResult.blocked(a.message)
            is HttpSupport.AuthResolution.Ok -> a.auth
        }
        val bodyType = when (call.str("bodyType")) {
            "json" -> BodyType.JSON; "text" -> BodyType.TEXT; "form" -> BodyType.FORM; "multipart" -> BodyType.MULTIPART
            else -> BodyType.NONE
        }
        val body = when (bodyType) { BodyType.JSON -> call.str("bodyJson"); BodyType.TEXT -> call.str("bodyText"); else -> "" }
        if (bodyType == BodyType.JSON && body.isNotBlank() && JsonPath.parse(body) == null) {
            return ActionResult.failed("O corpo JSON é inválido após substituir as variáveis")
        }
        val engine: HttpEngine = env.http
        val idem = if (call.bool("idempotency", true) && !engine.isIdempotent(method)) "${call.ctx.executionId}:${call.step.id}" else null
        val spec = HttpRequestSpec(
            method = method, url = url,
            query = call.keyValues("query"), headers = call.keyValues("headers"),
            bodyType = bodyType, body = body, formFields = call.keyValues("formFields"),
            contentType = call.strOrNull("contentType"), auth = auth,
            timeoutSeconds = call.long("timeout", 20), retries = call.int("retries", 0),
            retryOnStatus = call.str("retryOn").split(',').mapNotNull { it.trim().toIntOrNull() }.toSet(),
            allowUnsafeRetry = call.bool("allowUnsafeRetry"), idempotencyKey = idem, allowHttp = call.bool("allowHttp"),
        )
        val res = engine.execute(spec)
        return HttpSupport.toResult(call, res, HttpSupport.statusRange(call.str("success")), call.str("extract"), "$method ${url.toHttpUrlOrNull()?.host ?: url}")
    }
}

object WebAppActions {

    /** Monta a URL de uma rota (suporta rotas com hash, ex.: /#/study/calculo-3). */
    fun routeUrl(app: WebAppEntity, path: String, extraQuery: String): String {
        val base = app.baseUrl.trimEnd('/')
        val p = if (path.startsWith("http")) path else base + (if (path.startsWith("/")) path else "/$path")
        if (extraQuery.isBlank()) return p
        val q = extraQuery.trim().removePrefix("?").removePrefix("&")
        return p + (if (p.contains('?')) "&" else "?") + q
    }

    fun register(c: ActionCatalog, env: ActionEnv) {
        val ctx = env.context

        c.register(
            ActionDefinition(
                "webapp.open", "Abrir página de app web", ActionCategory.WEBAPPS,
                "Abre uma rota cadastrada de um app web seu (ex.: Oficina → Cálculo 3), no app instalado (PWA) quando possível.", "🧭",
                params = listOf(
                    ParamSpec("app", "App web", ParamType.WEBAPP, required = true),
                    ParamSpec("route", "Página", ParamType.WEBAPP_ROUTE, required = true),
                    ParamSpec("query", "Parâmetros extras (ex.: duration=45)", escape = EscapeMode.URL, advanced = true),
                ),
                restrictions = listOf("A abertura no PWA depende do navegador ter instalado o app como WebAPK; caso contrário, abre no navegador."),
                resourceGroup = "ui",
                integration = "webapps",
            ),
        ) { call ->
            val app = env.db.webApps().get(call.str("app")) ?: return@register ActionResult.failed("App web não encontrado")
            val route = app.routes.firstOrNull { it.id == call.str("route") } ?: return@register ActionResult.failed("Página não encontrada no app ${app.name}")
            val path = call.ctx.interpolate(route.path, EscapeMode.URL).text
            val url = routeUrl(app, path, call.str("query"))
            if (!url.startsWith("https://") && !url.startsWith("http://")) return@register ActionResult.failed("URL base inválida: ${app.baseUrl}")
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
            var where = "navegador"
            when (app.openMode) {
                WebOpenMode.PREFER_PWA -> {
                    val webApk = ctx.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                        .map { it.activityInfo.packageName }.firstOrNull { it.contains(".webapk") }
                    if (webApk != null) { intent.setPackage(webApk); where = "app instalado (PWA)" }
                }
                WebOpenMode.CUSTOM_TAB -> {
                    val chooser = Intent.createChooser(intent, "Abrir ${app.name} com")
                    return@register env.launcher.launch(chooser, "${app.name}: ${route.name}").toActionResult("Página ${route.name}")
                }
                WebOpenMode.BROWSER -> Unit
            }
            env.launcher.launch(intent, "${app.name}: ${route.name}").toActionResult("Página \"${route.name}\" ($where)")
        }

        c.register(
            ActionDefinition(
                "webapp.command", "Executar comando de app web", ActionCategory.WEBAPPS,
                "Chama um comando autorizado de um app seu (ex.: iniciar sessão de estudos, registrar hábito) via API.", "🚀",
                params = listOf(
                    ParamSpec("app", "App web", ParamType.WEBAPP, required = true),
                    ParamSpec("command", "Comando", ParamType.WEBAPP_COMMAND, required = true),
                    ParamSpec("values", "Parâmetros (chave=valor)", ParamType.KEY_VALUE_LINES, help = "Preenchidos pelos campos do comando."),
                    ParamSpec("extract", "Extrair do JSON (variavel=caminho)", ParamType.KEY_VALUE_LINES, advanced = true),
                ),
                outputs = listOf("status", "body", "duration_ms"),
                retrySafe = false,
                integration = "webapps",
                timeoutMs = 0,
            ),
        ) { call -> executeCommand(call, env) }
    }

    private suspend fun executeCommand(call: ActionCall, env: ActionEnv): ActionResult {
        val app = env.db.webApps().get(call.str("app")) ?: return ActionResult.failed("App web não encontrado")
        val cmd = app.commands.firstOrNull { it.id == call.str("command") } ?: return ActionResult.failed("Comando não encontrado em ${app.name}")
        val values = LinkedHashMap<String, String>()
        cmd.params.forEach { p -> values[p.key] = p.default }
        call.keyValues("values").forEach { (k, v) -> values[k] = v }
        if (cmd.requireConfirmation) {
            val ok = env.interaction.confirm(call.ctx.executionId, "Confirmar comando", "Executar \"${cmd.name}\" em ${app.name}?")
            if (!ok) return ActionResult.failed("Comando não confirmado pelo usuário")
        }
        val apiBase = app.apiBaseUrl.ifBlank { app.baseUrl }.trimEnd('/')
        val url = if (cmd.endpoint.startsWith("http")) cmd.endpoint else apiBase + (if (cmd.endpoint.startsWith("/")) cmd.endpoint else "/${cmd.endpoint}")
        val lookup: (String) -> String? = { name -> values[name] ?: call.ctx.lookup(name) }
        val finalUrl = Interpolator.interpolate(url, EscapeMode.URL, lookup).text
        val method = cmd.method.uppercase()
        val body = if (method == "GET" || method == "HEAD") "" else if (cmd.bodyTemplate.isNotBlank()) {
            Interpolator.interpolate(cmd.bodyTemplate, EscapeMode.JSON, lookup).text
        } else {
            // Corpo gerado a partir dos parâmetros: números e booleanos sem aspas.
            values.entries.joinToString(",", "{", "}") { (k, v) ->
                val typ = cmd.params.firstOrNull { it.key == k }?.type ?: "text"
                val jv = when {
                    typ == "number" && v.toDoubleOrNull() != null -> v
                    typ == "boolean" && (v == "true" || v == "false") -> v
                    else -> "\"" + Interpolator.jsonEscape(v) + "\""
                }
                "\"" + Interpolator.jsonEscape(k) + "\":" + jv
            }
        }
        val query = if (method == "GET" || method == "HEAD") values.entries.map { it.key to it.value } else emptyList()
        val auth = when (val a = HttpSupport.resolveAuth(env.credentials, cmd.credentialId ?: app.defaultCredentialId, finalUrl)) {
            is HttpSupport.AuthResolution.Error -> return ActionResult.blocked(a.message)
            is HttpSupport.AuthResolution.Ok -> a.auth
        }
        val spec = HttpRequestSpec(
            method = method, url = finalUrl, query = query,
            bodyType = if (body.isEmpty()) BodyType.NONE else BodyType.JSON, body = body, auth = auth,
            idempotencyKey = if (!env.http.isIdempotent(method)) "${call.ctx.executionId}:${call.step.id}" else null,
            headers = listOf("X-NFC-Automations-Source" to call.ctx.trigger.type),
        )
        val res = env.http.execute(spec)
        val extractLines = listOf(cmd.responseFields, call.str("extract")).filter { it.isNotBlank() }.joinToString("\n")
        val r = HttpSupport.toResult(call, res, { it in 200..299 }, extractLines, cmd.name)
        val custom = if (r.ok) cmd.successMessage else cmd.errorMessage
        return if (custom.isNotBlank()) r.copy(message = call.ctx.interpolateText(custom) + " (${r.message})") else r
    }
}
