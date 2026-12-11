package br.vitoria.nfcautomations.automation.actions

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import br.vitoria.nfcautomations.automation.engine.ActionExecutor
import br.vitoria.nfcautomations.automation.engine.ActionResult
import br.vitoria.nfcautomations.automation.engine.parseKeyValueLines
import br.vitoria.nfcautomations.core.model.ActionCategory
import br.vitoria.nfcautomations.core.model.ActionDefinition
import br.vitoria.nfcautomations.core.model.EscapeMode
import br.vitoria.nfcautomations.core.model.ParamSpec
import br.vitoria.nfcautomations.core.model.ParamType
import br.vitoria.nfcautomations.core.model.choices
import br.vitoria.nfcautomations.integration.android.ActivityLauncher

/** Converte o resultado do lançador em resultado de ação (sempre "solicitada": o Android não confirma). */
fun ActivityLauncher.LaunchResult.toActionResult(what: String): ActionResult = when (this) {
    is ActivityLauncher.LaunchResult.Started -> ActionResult.requested("$what solicitado ao Android ($via)")
    is ActivityLauncher.LaunchResult.NotificationPosted -> ActionResult.requested("$what: $reason")
    is ActivityLauncher.LaunchResult.Failed -> ActionResult.failed(reason)
}

/** Construção e validação de Intents personalizados. */
object IntentBuilder {
    data class Spec(
        val action: String = "",
        val data: String = "",
        val mime: String = "",
        val pkg: String = "",
        val component: String = "",
        val categories: List<String> = emptyList(),
        val extras: List<Pair<String, String>> = emptyList(),
        val flags: List<String> = emptyList(),
    )

    private val FLAG_NAMES = mapOf(
        "NEW_TASK" to Intent.FLAG_ACTIVITY_NEW_TASK,
        "CLEAR_TOP" to Intent.FLAG_ACTIVITY_CLEAR_TOP,
        "SINGLE_TOP" to Intent.FLAG_ACTIVITY_SINGLE_TOP,
        "CLEAR_TASK" to Intent.FLAG_ACTIVITY_CLEAR_TASK,
        "NO_HISTORY" to Intent.FLAG_ACTIVITY_NO_HISTORY,
        "REORDER_TO_FRONT" to Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
        "MULTIPLE_TASK" to Intent.FLAG_ACTIVITY_MULTIPLE_TASK,
        "NO_ANIMATION" to Intent.FLAG_ACTIVITY_NO_ANIMATION,
        "EXCLUDE_FROM_RECENTS" to Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
        "INCLUDE_STOPPED_PACKAGES" to Intent.FLAG_INCLUDE_STOPPED_PACKAGES,
    )
    val flagNames get() = FLAG_NAMES.keys

    /** Extras no formato "tipo:chave=valor" (tipos: string, bool, int, long, float, double, strings, ints). */
    fun build(context: Context, s: Spec): Intent {
        val i = Intent()
        if (s.action.isNotBlank()) i.action = s.action.trim()
        val data = s.data.trim().takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }
        val mime = s.mime.trim().takeIf { it.isNotEmpty() }
        when {
            data != null && mime != null -> i.setDataAndType(data, mime)
            data != null -> i.data = data
            mime != null -> i.type = mime
        }
        if (s.pkg.isNotBlank()) i.setPackage(s.pkg.trim())
        if (s.component.isNotBlank()) {
            val c = s.component.trim()
            val cn = ComponentName.unflattenFromString(c) ?: throw IllegalArgumentException("Componente inválido (use pacote/.Classe)")
            i.component = cn
        }
        s.categories.filter { it.isNotBlank() }.forEach { i.addCategory(it.trim()) }
        for ((rawKey, value) in s.extras) {
            val type = rawKey.substringBefore(':', "string").lowercase()
            val key = if (rawKey.contains(':')) rawKey.substringAfter(':') else rawKey
            when (type) {
                "string" -> i.putExtra(key, value)
                "bool", "boolean" -> i.putExtra(key, value.equals("true", true) || value == "1")
                "int", "integer" -> i.putExtra(key, value.toIntOrNull() ?: throw IllegalArgumentException("Extra $key: inteiro inválido"))
                "long" -> i.putExtra(key, value.toLongOrNull() ?: throw IllegalArgumentException("Extra $key: long inválido"))
                "float" -> i.putExtra(key, value.toFloatOrNull() ?: throw IllegalArgumentException("Extra $key: float inválido"))
                "double" -> i.putExtra(key, value.toDoubleOrNull() ?: throw IllegalArgumentException("Extra $key: double inválido"))
                "strings" -> i.putExtra(key, ArrayList(value.split(',').map { it.trim() }))
                "ints" -> i.putIntegerArrayListExtra(key, ArrayList(value.split(',').map { it.trim().toInt() }))
                else -> throw IllegalArgumentException("Tipo de extra desconhecido: $type")
            }
        }
        s.flags.forEach { f -> FLAG_NAMES[f.trim().uppercase().removePrefix("FLAG_ACTIVITY_").removePrefix("FLAG_")]?.let { i.addFlags(it) } }
        // Nunca envia Intents para componentes internos deste app.
        if (i.`package` == context.packageName || i.component?.packageName == context.packageName) {
            throw SecurityException("Intents para componentes internos do NFC Automations não são permitidos")
        }
        return i
    }

    data class Resolution(val receivers: List<String>, val problems: List<String>)

    /** Verifica quem pode receber o Intent e se o componente é exportado e acessível. */
    fun resolve(context: Context, intent: Intent, method: String): Resolution {
        val pm = context.packageManager
        val problems = mutableListOf<String>()
        val receivers = when (method) {
            "broadcast" -> pm.queryBroadcastReceivers(intent, 0).map { it.activityInfo.packageName + "/" + it.activityInfo.name }
            "service" -> pm.queryIntentServices(intent, 0).map { it.serviceInfo.packageName + "/" + it.serviceInfo.name }
            else -> pm.queryIntentActivities(intent, 0).map { it.activityInfo.packageName + "/" + it.activityInfo.name }
        }
        intent.component?.let { cn ->
            try {
                val (exported, permission) = when (method) {
                    "service" -> pm.getServiceInfo(cn, 0).let { it.exported to it.permission }
                    "broadcast" -> pm.getReceiverInfo(cn, 0).let { it.exported to it.permission }
                    else -> pm.getActivityInfo(cn, 0).let { it.exported to it.permission }
                }
                if (!exported) problems += "O componente não é exportado (privado do app)"
                if (permission != null && context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                    problems += "Exige a permissão $permission, que este app não possui"
                }
            } catch (_: PackageManager.NameNotFoundException) {
                problems += "Componente não encontrado (ou oculto pelas regras de visibilidade de pacotes)"
            }
        }
        if (receivers.isEmpty() && intent.component == null) problems += "Nenhum app visível pode receber este Intent (pode ser restrição de visibilidade de pacotes)"
        return Resolution(receivers, problems)
    }
}

object AppActions {
    fun register(c: ActionCatalog, env: ActionEnv) {
        val ctx = env.context

        c.register(
            ActionDefinition(
                "app.open", "Abrir aplicativo", ActionCategory.APPS, "Abre um app instalado pela tela inicial dele.", "📱",
                params = listOf(
                    ParamSpec("package", "Aplicativo", ParamType.APP_PACKAGE, required = true),
                    ParamSpec("fallback", "Se não estiver instalado", ParamType.CHOICE, default = "none",
                        options = choices("none" to "Falhar", "store" to "Abrir a loja de apps"), advanced = true),
                ),
                restrictions = listOf("Abre a tela inicial do app; páginas internas exigem Deep Link ou atalho do próprio app."),
                resourceGroup = "ui",
            ),
        ) { call ->
            val pkg = call.str("package").trim()
            val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)
            if (intent == null) {
                if (call.str("fallback") == "store") {
                    val store = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
                    env.launcher.launch(store, "Loja: $pkg").toActionResult("Página na loja")
                } else ActionResult.failed("App $pkg não instalado ou sem tela inicial")
            } else env.launcher.launch(intent, "Abrir ${appLabel(ctx, pkg)}").toActionResult("Abertura de ${appLabel(ctx, pkg)}")
        }

        c.register(
            ActionDefinition(
                "app.open_url", "Abrir URL", ActionCategory.APPS, "Abre um endereço web no navegador ou no app associado (Android App Links).", "🔗",
                params = listOf(
                    ParamSpec("url", "URL", ParamType.URL, required = true, escape = EscapeMode.URL, placeholder = "https://"),
                    ParamSpec("package", "Abrir com o app (opcional)", ParamType.APP_PACKAGE, advanced = true),
                ),
                resourceGroup = "ui",
            ),
        ) { call ->
            val url = call.str("url").trim()
            if (!(url.startsWith("https://") || url.startsWith("http://"))) return@register ActionResult.failed("A URL deve começar com https://")
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
            call.strOrNull("package")?.let { i.setPackage(it) }
            env.launcher.launch(i, url).toActionResult("Página")
        }

        c.register(
            ActionDefinition(
                "app.deeplink", "Abrir Deep Link", ActionCategory.APPS,
                "Abre uma URI de app (ex.: spotify:track:…, obsidian://…, whatsapp://…) ou um Android App Link.", "🧭",
                params = listOf(
                    ParamSpec("uri", "Link ou URI", ParamType.URL, required = true, escape = EscapeMode.URL),
                    ParamSpec("package", "Restringir ao app", ParamType.APP_PACKAGE, advanced = true),
                    ParamSpec("fallbackUrl", "URL alternativa se nenhum app abrir", ParamType.URL, advanced = true, escape = EscapeMode.URL),
                ),
                restrictions = listOf("Só funciona se algum app instalado declarar suporte ao link."),
                resourceGroup = "ui",
            ),
        ) { call ->
            val uri = call.str("uri").trim()
            if (!Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:.+").matches(uri)) return@register ActionResult.failed("URI inválida")
            if (uri.startsWith("intent:", true) || uri.startsWith("file:", true) || uri.startsWith("javascript:", true)) {
                return@register ActionResult.failed("Esquema não permitido em Deep Link (use a ação Enviar Intent)")
            }
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addCategory(Intent.CATEGORY_BROWSABLE)
            call.strOrNull("package")?.let { i.setPackage(it) }
            val r = env.launcher.launch(i, uri)
            if (r is ActivityLauncher.LaunchResult.Failed) {
                val fb = call.strOrNull("fallbackUrl")
                if (fb != null) return@register env.launcher.launch(Intent(Intent.ACTION_VIEW, Uri.parse(fb)), fb)
                    .toActionResult("Link alternativo (o Deep Link não abriu: ${r.reason})")
            }
            r.toActionResult("Deep Link")
        }

        c.register(
            ActionDefinition(
                "app.intent", "Enviar Intent", ActionCategory.APPS,
                "Envia um Intent personalizado (activity, broadcast ou serviço exportado). Avançado.", "🛰️",
                params = listOf(
                    ParamSpec("method", "Método de envio", ParamType.CHOICE, default = "activity",
                        options = choices("activity" to "startActivity", "broadcast" to "sendBroadcast", "service" to "startService (serviço exportado)")),
                    ParamSpec("action", "Action", placeholder = "android.intent.action.VIEW"),
                    ParamSpec("data", "Data URI", escape = EscapeMode.URL),
                    ParamSpec("mime", "MIME type"),
                    ParamSpec("package", "Package name", ParamType.APP_PACKAGE),
                    ParamSpec("component", "Component name", placeholder = "com.app/.MinhaActivity", advanced = true),
                    ParamSpec("categories", "Categories (uma por linha)", ParamType.MULTILINE, advanced = true),
                    ParamSpec("extras", "Extras (tipo:chave=valor, um por linha)", ParamType.KEY_VALUE_LINES, advanced = true,
                        help = "Tipos: string, bool, int, long, float, double, strings (lista separada por vírgula), ints"),
                    ParamSpec("flags", "Flags (uma por linha)", ParamType.MULTILINE, advanced = true,
                        help = "Ex.: NEW_TASK, CLEAR_TOP, SINGLE_TOP, NO_HISTORY"),
                ),
                restrictions = listOf(
                    "Componentes privados, não exportados ou protegidos por permissão são recusados.",
                    "Serviços de outros apps raramente podem ser iniciados em segundo plano (Android 8+).",
                ),
                resourceGroup = "ui",
            ),
        ) { call ->
            val spec = IntentBuilder.Spec(
                action = call.str("action"), data = call.str("data"), mime = call.str("mime"), pkg = call.str("package"),
                component = call.str("component"), categories = call.str("categories").lines(),
                extras = parseKeyValueLines(call.str("extras")).map { it.first to it.second }, flags = call.str("flags").lines(),
            )
            val method = call.str("method")
            val intent = IntentBuilder.build(ctx, spec)
            val res = IntentBuilder.resolve(ctx, intent, method)
            if (intent.component != null && res.problems.isNotEmpty()) return@register ActionResult.failed(res.problems.joinToString("; "))
            when (method) {
                "broadcast" -> {
                    ctx.sendBroadcast(intent)
                    ActionResult.requested("Broadcast enviado (${res.receivers.size} receptor(es) visível(is))")
                }
                "service" -> try {
                    if (intent.component == null && intent.`package` == null) return@register ActionResult.failed("Serviços exigem package ou component explícito")
                    ctx.startService(intent) ?: return@register ActionResult.failed("Serviço não encontrado")
                    ActionResult.requested("Serviço iniciado")
                } catch (e: IllegalStateException) {
                    ActionResult.failed("O Android não permite iniciar este serviço em segundo plano")
                }
                else -> env.launcher.launch(intent, spec.action.ifBlank { "Intent" }).toActionResult("Intent")
            }
        }

        c.register(
            ActionDefinition(
                "app.shortcut", "Abrir atalho de aplicativo", ActionCategory.APPS,
                "Executa um atalho criado por outro app (ex.: \"Abrir conversa\", \"Nova nota\"), escolhido no editor.", "🪄",
                params = listOf(
                    ParamSpec("intentUri", "Atalho", ParamType.INTENT_URI, required = true, help = "Use \"Escolher atalho\" para selecionar um atalho oferecido pelos apps instalados."),
                    ParamSpec("label", "Nome do atalho", advanced = true),
                ),
                restrictions = listOf("Só aparecem apps que oferecem criação de atalhos (ACTION_CREATE_SHORTCUT)."),
                resourceGroup = "ui",
            ),
        ) { call ->
            val intent = try { Intent.parseUri(call.str("intentUri"), Intent.URI_INTENT_SCHEME) } catch (e: Exception) {
                return@register ActionResult.failed("Atalho inválido")
            }
            intent.selector = null
            if (intent.`package` == ctx.packageName || intent.component?.packageName == ctx.packageName) {
                return@register ActionResult.failed("Atalho aponta para componente interno do app")
            }
            env.launcher.launch(intent, call.str("label").ifBlank { "Atalho" }).toActionResult("Atalho")
        }

        c.register(
            ActionDefinition(
                "app.share_text", "Compartilhar texto", ActionCategory.APPS, "Abre a folha de compartilhamento com um texto.", "📤",
                params = listOf(ParamSpec("text", "Texto", ParamType.MULTILINE, required = true), ParamSpec("title", "Título da janela", default = "Compartilhar")),
                resourceGroup = "ui",
            ),
        ) { call ->
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, call.str("text"))
            env.launcher.launch(Intent.createChooser(send, call.str("title")), "Compartilhar").toActionResult("Compartilhamento")
        }

        c.register(
            ActionDefinition(
                "app.share_file", "Compartilhar arquivo", ActionCategory.APPS, "Compartilha um arquivo escolhido no editor.", "📎",
                params = listOf(ParamSpec("file", "Arquivo", ParamType.FILE, required = true), ParamSpec("mime", "Tipo", default = "*/*", advanced = true)),
                resourceGroup = "ui",
            ),
        ) { call ->
            val uri = Uri.parse(call.str("file"))
            val send = Intent(Intent.ACTION_SEND).setType(call.str("mime").ifBlank { "*/*" }).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            env.launcher.launch(Intent.createChooser(send, "Compartilhar"), "Compartilhar arquivo").toActionResult("Compartilhamento")
        }

        c.register(
            ActionDefinition(
                "app.open_document", "Abrir documento", ActionCategory.APPS, "Abre um arquivo escolhido no editor com o app padrão.", "📄",
                params = listOf(ParamSpec("file", "Documento", ParamType.FILE, required = true), ParamSpec("mime", "Tipo", default = "*/*", advanced = true)),
                resourceGroup = "ui",
            ),
        ) { call ->
            val uri = Uri.parse(call.str("file"))
            val mime = call.str("mime").takeIf { it.isNotBlank() && it != "*/*" } ?: ctx.contentResolver.getType(uri) ?: "*/*"
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            env.launcher.launch(i, "Documento").toActionResult("Documento")
        }

        c.register(
            ActionDefinition(
                "app.maps", "Abrir localização no mapa", ActionCategory.APPS, "Abre o app de mapas numa busca ou coordenada.", "🗺️",
                params = listOf(
                    ParamSpec("query", "Endereço ou busca", placeholder = "Ex.: Biblioteca do CT, UFRJ"),
                    ParamSpec("lat", "Latitude", ParamType.NUMBER, advanced = true),
                    ParamSpec("lng", "Longitude", ParamType.NUMBER, advanced = true),
                    ParamSpec("navigate", "Iniciar navegação (Google Maps)", ParamType.BOOLEAN, default = "false", advanced = true),
                ),
                resourceGroup = "ui",
            ),
        ) { call ->
            val q = call.str("query").trim()
            val lat = call.strOrNull("lat")
            val lng = call.strOrNull("lng")
            val uri = when {
                call.bool("navigate") -> Uri.parse("google.navigation:q=" + Uri.encode(if (lat != null && lng != null) "$lat,$lng" else q))
                lat != null && lng != null -> Uri.parse("geo:$lat,$lng?q=$lat,$lng" + if (q.isNotEmpty()) "(" + Uri.encode(q) + ")" else "")
                q.isNotEmpty() -> Uri.parse("geo:0,0?q=" + Uri.encode(q))
                else -> return@register ActionResult.failed("Informe um endereço ou coordenadas")
            }
            env.launcher.launch(Intent(Intent.ACTION_VIEW, uri), "Mapa").toActionResult("Mapa")
        }

        c.register(
            ActionDefinition(
                "app.compose", "Abrir composição de mensagem", ActionCategory.APPS,
                "Abre e-mail, SMS ou WhatsApp com a mensagem preenchida. O envio é sempre feito por você.", "✍️",
                params = listOf(
                    ParamSpec("kind", "Tipo", ParamType.CHOICE, default = "email", options = choices("email" to "E-mail", "sms" to "SMS", "whatsapp" to "WhatsApp")),
                    ParamSpec("to", "Destinatário"),
                    ParamSpec("subject", "Assunto", visibleWhenKey = "kind", visibleWhenValues = setOf("email")),
                    ParamSpec("body", "Mensagem", ParamType.MULTILINE),
                ),
                resourceGroup = "ui",
            ),
        ) { call ->
            val to = call.str("to").trim()
            val body = call.str("body")
            val i = when (call.str("kind")) {
                "sms" -> Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(to))).putExtra("sms_body", body)
                "whatsapp" -> Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + to.filter { it.isDigit() } + "?text=" + Uri.encode(body)))
                else -> Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
                    .putExtra(Intent.EXTRA_SUBJECT, call.str("subject")).putExtra(Intent.EXTRA_TEXT, body)
            }
            env.launcher.launch(i, "Mensagem").toActionResult("Composição de mensagem")
        }

        c.register(
            ActionDefinition(
                "app.settings", "Abrir configurações do Android", ActionCategory.SYSTEM,
                "Abre uma tela ou painel do sistema (Wi-Fi, Bluetooth, localização, economia de bateria…). Usado para funções que o Android não deixa apps alterarem diretamente.", "⚙️",
                params = listOf(
                    ParamSpec("screen", "Tela", ParamType.CHOICE, default = "wifi_panel", options = choices(
                        "wifi_panel" to "Painel Wi-Fi", "internet_panel" to "Painel de internet", "volume_panel" to "Painel de volume",
                        "nfc_panel" to "Painel NFC", "wifi" to "Configurações de Wi-Fi", "bluetooth" to "Bluetooth",
                        "location" to "Localização", "battery_saver" to "Economia de bateria", "nfc" to "NFC", "sound" to "Som",
                        "display" to "Tela", "dnd" to "Não Perturbe", "airplane" to "Modo avião", "data" to "Dados móveis",
                        "app_details" to "Detalhes deste app",
                    )),
                ),
                restrictions = listOf("Desde o Android 10, apps não podem ligar/desligar Wi-Fi, Bluetooth, modo avião ou dados móveis diretamente."),
                resourceGroup = "ui",
            ),
        ) { call ->
            val i = when (call.str("screen")) {
                "wifi_panel" -> Intent(Settings.Panel.ACTION_WIFI)
                "internet_panel" -> Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                "volume_panel" -> Intent(Settings.Panel.ACTION_VOLUME)
                "nfc_panel" -> Intent(Settings.Panel.ACTION_NFC)
                "wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
                "bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                "location" -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                "battery_saver" -> Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)
                "nfc" -> Intent(Settings.ACTION_NFC_SETTINGS)
                "sound" -> Intent(Settings.ACTION_SOUND_SETTINGS)
                "display" -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
                "dnd" -> Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)
                "airplane" -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
                "data" -> Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
                else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            }
            env.launcher.launch(i, "Configurações").toActionResult("Tela de configurações")
        }
    }

    fun appLabel(context: Context, pkg: String): String = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    @Suppress("unused")
    private val sdk = Build.VERSION.SDK_INT
}
