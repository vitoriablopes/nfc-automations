package br.vitoria.nfcautomations.nfc

import android.net.Uri
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import br.vitoria.nfcautomations.integration.spotify.SpotifyLinks
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Tipos de registro que o usuário pode gravar. */
enum class RecordKind(val label: String, val icon: String, val compatibility: String) {
    TEXT("Texto", "📝", "Lido por qualquer celular com NFC; normalmente apenas exibido."),
    URL("URL / site", "🔗", "Abre o navegador em Android e iPhone (iPhone XS ou mais novo), mesmo sem este app."),
    EMAIL("E-mail", "✉️", "Abre o app de e-mail com destinatário, assunto e mensagem preenchidos."),
    PHONE("Telefone", "📞", "Abre o discador com o número (a ligação não é feita automaticamente)."),
    SMS("SMS", "💬", "Abre o app de mensagens com número e texto; o envio é sempre manual. Suporte no iPhone é limitado."),
    VCARD("Contato (vCard)", "👤", "Android oferece salvar o contato. No iPhone, a leitura em segundo plano não suporta vCard."),
    GEO("Localização", "📍", "Abre o app de mapas no Android (URI geo:). iPhone não reconhece geo:; prefira um link do Google Maps (URL)."),
    WIFI("Rede Wi-Fi", "📶", "Android 5+ costuma oferecer a conexão, mas não é garantido em todos os aparelhos; iPhone não suporta. Use também o QR Code."),
    APP_URI("URI de aplicativo", "📲", "Abre o app que registrou o esquema (ex.: spotify:, obsidian://). Depende do app instalado no celular que lê."),
    SPOTIFY("Link do Spotify", "🎵", "Grava o link web oficial: abre no app do Spotify (se instalado) ou no navegador, em Android e iPhone."),
    DOCUMENT("Link de documento", "📄", "URL de documento (Google Docs, Notion, PDF…). Abre no app correspondente ou no navegador."),
    SOCIAL("Link de rede social", "🌐", "URL de perfil (Instagram, LinkedIn…). Abre no app ou no navegador."),
    AUTOMATION_ID("Identificador do NFC Automations", "⚡", "Reconhecido apenas por este app. Em outros celulares não faz nada."),
    MIME("MIME personalizado", "🧩", "Somente apps que registraram este tipo MIME reagem."),
    EXTERNAL("Tipo externo personalizado", "🧷", "Somente apps que registraram este tipo externo (domínio:tipo) reagem."),
    APP_RECORD("Android Application Record", "🤖", "Força a abertura de um app específico no Android (ou a Play Store, se não instalado). Ignorado pelo iPhone."),
    RAW("Registro NDEF bruto", "🛠️", "Para usuários avançados: TNF, tipo e payload em hexadecimal."),
}

@Serializable
data class RecordDraft(
    val kind: RecordKind,
    val fields: Map<String, String> = emptyMap(),
) {
    fun f(key: String) = fields[key].orEmpty()
}

object RecordFactory {

    /** Campos exibidos no formulário de cada tipo: (chave, rótulo, multilinha). */
    fun fieldsFor(kind: RecordKind): List<Triple<String, String, Boolean>> = when (kind) {
        RecordKind.TEXT -> listOf(Triple("text", "Texto", true), Triple("lang", "Idioma (ex.: pt)", false))
        RecordKind.URL, RecordKind.DOCUMENT, RecordKind.SOCIAL -> listOf(Triple("url", "Endereço (https://…)", false))
        RecordKind.EMAIL -> listOf(Triple("to", "Destinatário", false), Triple("subject", "Assunto", false), Triple("body", "Mensagem", true))
        RecordKind.PHONE -> listOf(Triple("number", "Número (com DDD)", false))
        RecordKind.SMS -> listOf(Triple("number", "Número", false), Triple("body", "Mensagem", true))
        RecordKind.VCARD -> listOf(Triple("name", "Nome", false), Triple("phone", "Telefone", false), Triple("email", "E-mail", false), Triple("org", "Empresa", false), Triple("url", "Site", false))
        RecordKind.GEO -> listOf(Triple("lat", "Latitude", false), Triple("lng", "Longitude", false), Triple("label", "Nome do local (opcional)", false))
        RecordKind.WIFI -> listOf(Triple("ssid", "Nome da rede (SSID)", false), Triple("password", "Senha", false), Triple("auth", "Segurança: OPEN, WPA2, WPA_WPA2", false))
        RecordKind.APP_URI -> listOf(Triple("uri", "URI (ex.: obsidian://open?vault=…)", false))
        RecordKind.SPOTIFY -> listOf(Triple("link", "Link ou URI do Spotify", false))
        RecordKind.AUTOMATION_ID -> listOf(Triple("id", "Identificador (gerado automaticamente)", false))
        RecordKind.MIME -> listOf(Triple("mime", "Tipo MIME (ex.: application/json)", false), Triple("payload", "Conteúdo (texto)", true))
        RecordKind.EXTERNAL -> listOf(Triple("domain", "Domínio (ex.: exemplo.com)", false), Triple("type", "Tipo", false), Triple("payload", "Conteúdo (texto)", true))
        RecordKind.APP_RECORD -> listOf(Triple("package", "Pacote do app (ex.: com.spotify.music)", false))
        RecordKind.RAW -> listOf(Triple("tnf", "TNF (0–6)", false), Triple("type", "Tipo (hex)", false), Triple("id", "ID (hex, opcional)", false), Triple("payload", "Payload (hex)", true))
    }

    fun build(d: RecordDraft): NdefRecord = when (d.kind) {
        RecordKind.TEXT -> {
            require(d.f("text").isNotEmpty()) { "Informe o texto" }
            NdefRecord(NdefRecord.TNF_WELL_KNOWN, NdefRecord.RTD_TEXT, ByteArray(0), NdefCodec.encodeText(d.f("text"), d.f("lang").ifBlank { "pt" }))
        }
        RecordKind.URL, RecordKind.DOCUMENT, RecordKind.SOCIAL -> {
            val url = d.f("url").trim()
            require(url.startsWith("https://") || url.startsWith("http://")) { "A URL deve começar com https://" }
            NdefRecord.createUri(url)
        }
        RecordKind.EMAIL -> {
            require(d.f("to").contains('@')) { "E-mail inválido" }
            val q = listOfNotNull(
                d.f("subject").takeIf { it.isNotBlank() }?.let { "subject=" + Uri.encode(it) },
                d.f("body").takeIf { it.isNotBlank() }?.let { "body=" + Uri.encode(it) },
            ).joinToString("&")
            NdefRecord.createUri("mailto:" + d.f("to").trim() + if (q.isNotEmpty()) "?$q" else "")
        }
        RecordKind.PHONE -> {
            require(d.f("number").any { it.isDigit() }) { "Número inválido" }
            NdefRecord.createUri("tel:" + d.f("number").filter { it.isDigit() || it == '+' })
        }
        RecordKind.SMS -> {
            require(d.f("number").any { it.isDigit() }) { "Número inválido" }
            val body = d.f("body").takeIf { it.isNotBlank() }?.let { "?body=" + Uri.encode(it) } ?: ""
            NdefRecord.createUri("sms:" + d.f("number").filter { it.isDigit() || it == '+' } + body)
        }
        RecordKind.VCARD -> {
            require(d.f("name").isNotBlank()) { "Informe o nome" }
            NdefRecord.createMime("text/vcard", NdefCodec.vcard(d.f("name"), d.f("phone"), d.f("email"), d.f("org"), d.f("url")).toByteArray(Charsets.UTF_8))
        }
        RecordKind.GEO -> {
            val lat = d.f("lat").replace(',', '.').toDoubleOrNull() ?: throw IllegalArgumentException("Latitude inválida")
            val lng = d.f("lng").replace(',', '.').toDoubleOrNull() ?: throw IllegalArgumentException("Longitude inválida")
            require(lat in -90.0..90.0 && lng in -180.0..180.0) { "Coordenadas fora do intervalo" }
            val label = d.f("label").takeIf { it.isNotBlank() }?.let { "?q=$lat,$lng(" + Uri.encode(it) + ")" } ?: ""
            NdefRecord.createUri("geo:$lat,$lng$label")
        }
        RecordKind.WIFI -> {
            require(d.f("ssid").isNotBlank()) { "Informe o nome da rede" }
            val auth = runCatching { NdefCodec.WifiAuth.valueOf(d.f("auth").ifBlank { "WPA2" }.uppercase()) }.getOrDefault(NdefCodec.WifiAuth.WPA2)
            NdefRecord.createMime("application/vnd.wfa.wsc", NdefCodec.buildWifiWsc(d.f("ssid"), d.f("password"), auth))
        }
        RecordKind.APP_URI -> {
            val u = d.f("uri").trim()
            require(Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:.+").matches(u)) { "URI inválida" }
            NdefRecord.createUri(u)
        }
        RecordKind.SPOTIFY -> {
            val p = SpotifyLinks.parse(d.f("link")) ?: throw IllegalArgumentException("Link do Spotify não reconhecido")
            NdefRecord.createUri(p.webUrl)
        }
        RecordKind.AUTOMATION_ID -> NdefRecord.createExternal(NdefCodec.EXTERNAL_DOMAIN, NdefCodec.EXTERNAL_TYPE, NdefCodec.encodeTagId(d.f("id")))
        RecordKind.MIME -> {
            val mime = d.f("mime").trim().lowercase()
            require(Regex("^[a-z0-9.+-]+/[a-z0-9.+-]+$").matches(mime)) { "Tipo MIME inválido" }
            NdefRecord.createMime(mime, d.f("payload").toByteArray(Charsets.UTF_8))
        }
        RecordKind.EXTERNAL -> {
            require(d.f("domain").isNotBlank() && d.f("type").isNotBlank()) { "Informe domínio e tipo" }
            NdefRecord.createExternal(d.f("domain").trim(), d.f("type").trim(), d.f("payload").toByteArray(Charsets.UTF_8))
        }
        RecordKind.APP_RECORD -> {
            require(Regex("^[a-zA-Z_][\\w]*(\\.[a-zA-Z_][\\w]*)+$").matches(d.f("package").trim())) { "Nome de pacote inválido" }
            NdefRecord.createApplicationRecord(d.f("package").trim())
        }
        RecordKind.RAW -> {
            val tnf = d.f("tnf").toShortOrNull() ?: throw IllegalArgumentException("TNF inválido")
            NdefRecord(tnf, NdefCodec.fromHex(d.f("type")), NdefCodec.fromHex(d.f("id")), NdefCodec.fromHex(d.f("payload")))
        }
    }

    fun message(drafts: List<RecordDraft>): NdefMessage {
        require(drafts.isNotEmpty()) { "Adicione pelo menos um registro" }
        return NdefMessage(drafts.map { build(it) }.toTypedArray())
    }

    fun automationRecord(tagId: String): NdefRecord =
        NdefRecord.createExternal(NdefCodec.EXTERNAL_DOMAIN, NdefCodec.EXTERNAL_TYPE, NdefCodec.encodeTagId(tagId))

    // -------- Exportação/importação do conteúdo de tags --------
    @Serializable
    data class ExportedRecord(val tnf: Int, val type: String, val id: String, val payload: String)

    @Serializable
    data class ExportedMessage(val format: String = "nfc-automations/ndef", val version: Int = 1, val records: List<ExportedRecord>)

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun export(message: NdefMessage): String = json.encodeToString(
        ExportedMessage.serializer(),
        ExportedMessage(records = message.records.map {
            ExportedRecord(it.tnf.toInt(), NdefCodec.toHex(it.type), NdefCodec.toHex(it.id ?: ByteArray(0)), NdefCodec.toHex(it.payload ?: ByteArray(0)))
        }),
    )

    fun import(text: String): NdefMessage {
        val m = json.decodeFromString(ExportedMessage.serializer(), text)
        require(m.format == "nfc-automations/ndef") { "Arquivo não reconhecido" }
        require(m.records.isNotEmpty()) { "Arquivo sem registros" }
        return NdefMessage(m.records.map { NdefRecord(it.tnf.toShort(), NdefCodec.fromHex(it.type), NdefCodec.fromHex(it.id), NdefCodec.fromHex(it.payload)) }.toTypedArray())
    }
}
