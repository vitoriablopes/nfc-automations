package br.vitoria.nfcautomations.nfc

import java.io.ByteArrayOutputStream

/**
 * Codificação/decodificação NDEF em nível de bytes, sem dependências do Android
 * (testável em JVM). As classes android.nfc usam estas funções.
 */
object NdefCodec {
    /** Tipo externo NFC Forum dos identificadores do NFC Automations. */
    const val EXTERNAL_DOMAIN = "nfcautomations.vitoria.br"
    const val EXTERNAL_TYPE = "tag"
    const val EXTERNAL_FULL = "$EXTERNAL_DOMAIN:$EXTERNAL_TYPE"
    private const val ID_PREFIX = "nfca:1:"

    private val UUID_RE = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    fun encodeTagId(uuid: String): ByteArray {
        require(UUID_RE.matches(uuid)) { "Identificador inválido" }
        return (ID_PREFIX + uuid.lowercase()).toByteArray(Charsets.US_ASCII)
    }

    /** Retorna o UUID se o payload for um identificador válido; nunca interpreta outro conteúdo. */
    fun decodeTagId(payload: ByteArray): String? {
        if (payload.size > 64) return null
        val s = runCatching { String(payload, Charsets.US_ASCII) }.getOrNull() ?: return null
        if (!s.startsWith(ID_PREFIX)) return null
        val id = s.removePrefix(ID_PREFIX)
        return id.takeIf { UUID_RE.matches(it) }?.lowercase()
    }

    /** Prefixos de URI (NFC Forum URI RTD). */
    val URI_PREFIXES = arrayOf(
        "", "http://www.", "https://www.", "http://", "https://", "tel:", "mailto:",
        "ftp://anonymous:anonymous@", "ftp://ftp.", "ftps://", "sftp://", "smb://", "nfs://", "ftp://",
        "dav://", "news:", "telnet://", "imap:", "rtsp://", "urn:", "pop:", "sip:", "sips:", "tftp:",
        "btspp://", "btl2cap://", "btgoep://", "tcpobex://", "irdaobex://", "file://", "urn:epc:id:",
        "urn:epc:tag:", "urn:epc:pat:", "urn:epc:raw:", "urn:epc:", "urn:nfc:",
    )

    fun decodeUriPayload(payload: ByteArray): String? {
        if (payload.isEmpty()) return null
        val code = payload[0].toInt() and 0xFF
        val prefix = URI_PREFIXES.getOrNull(code) ?: ""
        return prefix + String(payload, 1, payload.size - 1, Charsets.UTF_8)
    }

    fun encodeUriPayload(uri: String): ByteArray {
        var best = 0
        for (i in 1 until URI_PREFIXES.size) {
            val p = URI_PREFIXES[i]
            if (uri.startsWith(p) && p.length > URI_PREFIXES[best].length) best = i
        }
        val rest = uri.substring(URI_PREFIXES[best].length).toByteArray(Charsets.UTF_8)
        return byteArrayOf(best.toByte()) + rest
    }

    data class TextRecord(val language: String, val text: String)

    fun decodeText(payload: ByteArray): TextRecord? {
        if (payload.isEmpty()) return null
        val status = payload[0].toInt()
        val utf16 = status and 0x80 != 0
        val langLen = status and 0x3F
        if (1 + langLen > payload.size) return null
        val lang = String(payload, 1, langLen, Charsets.US_ASCII)
        val text = String(payload, 1 + langLen, payload.size - 1 - langLen, if (utf16) Charsets.UTF_16 else Charsets.UTF_8)
        return TextRecord(lang, text)
    }

    fun encodeText(text: String, language: String = "pt"): ByteArray {
        val lang = language.toByteArray(Charsets.US_ASCII)
        val body = text.toByteArray(Charsets.UTF_8)
        return byteArrayOf(lang.size.toByte()) + lang + body
    }

    fun toHex(bytes: ByteArray, separator: String = ""): String =
        bytes.joinToString(separator) { "%02X".format(it.toInt() and 0xFF) }

    fun fromHex(hex: String): ByteArray {
        val clean = hex.filter { it.isLetterOrDigit() }
        require(clean.length % 2 == 0) { "Hexadecimal com número ímpar de dígitos" }
        return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    /** Dump hexadecimal com endereço de página (4 bytes por linha, como em tags NTAG). */
    fun pageDump(bytes: ByteArray, pageSize: Int = 4): String = buildString {
        var page = 0
        var i = 0
        while (i < bytes.size) {
            val end = minOf(i + pageSize, bytes.size)
            val chunk = bytes.copyOfRange(i, end)
            val ascii = chunk.map { b -> val c = b.toInt() and 0xFF; if (c in 32..126) c.toChar() else '.' }.joinToString("")
            append("%03d  %s  %s\n".format(page, toHex(chunk, " "), ascii))
            page++
            i = end
        }
    }

    // ---------- Wi-Fi (Wi-Fi Simple Configuration, application/vnd.wfa.wsc) ----------

    enum class WifiAuth(val label: String, val authType: Int, val encType: Int, val qr: String) {
        OPEN("Aberta", 0x0001, 0x0001, "nopass"),
        WPA2("WPA2-Personal", 0x0020, 0x0008, "WPA"),
        WPA_WPA2("WPA/WPA2-Personal", 0x0022, 0x000C, "WPA"),
        WPA3("WPA3-Personal (via WPA2 no registro NFC)", 0x0020, 0x0008, "SAE"),
    }

    fun buildWifiWsc(ssid: String, password: String, auth: WifiAuth): ByteArray {
        val cred = ByteArrayOutputStream()
        fun tlv(out: ByteArrayOutputStream, type: Int, value: ByteArray) {
            out.write(type shr 8 and 0xFF); out.write(type and 0xFF)
            out.write(value.size shr 8 and 0xFF); out.write(value.size and 0xFF)
            out.write(value)
        }
        fun u16(v: Int) = byteArrayOf((v shr 8 and 0xFF).toByte(), (v and 0xFF).toByte())
        tlv(cred, 0x1026, byteArrayOf(1)) // Network Index
        tlv(cred, 0x1045, ssid.toByteArray(Charsets.UTF_8)) // SSID
        tlv(cred, 0x1003, u16(auth.authType)) // Authentication Type
        tlv(cred, 0x100F, u16(auth.encType)) // Encryption Type
        tlv(cred, 0x1027, password.toByteArray(Charsets.UTF_8)) // Network Key
        tlv(cred, 0x1020, ByteArray(6) { 0xFF.toByte() }) // MAC Address (broadcast)
        val out = ByteArrayOutputStream()
        tlv(out, 0x104A, byteArrayOf(0x10)) // Version
        tlv(out, 0x100E, cred.toByteArray()) // Credential
        return out.toByteArray()
    }

    data class WifiInfo(val ssid: String, val password: String, val authType: Int)

    fun parseWifiWsc(payload: ByteArray): WifiInfo? {
        fun walk(data: ByteArray, cb: (Int, ByteArray) -> Unit) {
            var i = 0
            while (i + 4 <= data.size) {
                val t = (data[i].toInt() and 0xFF shl 8) or (data[i + 1].toInt() and 0xFF)
                val l = (data[i + 2].toInt() and 0xFF shl 8) or (data[i + 3].toInt() and 0xFF)
                if (i + 4 + l > data.size) return
                cb(t, data.copyOfRange(i + 4, i + 4 + l))
                i += 4 + l
            }
        }
        var ssid: String? = null
        var key = ""
        var auth = 0
        walk(payload) { t, v ->
            if (t == 0x100E) walk(v) { t2, v2 ->
                when (t2) {
                    0x1045 -> ssid = String(v2, Charsets.UTF_8)
                    0x1027 -> key = String(v2, Charsets.UTF_8)
                    0x1003 -> auth = (v2[0].toInt() and 0xFF shl 8) or (v2[1].toInt() and 0xFF)
                }
            }
        }
        return ssid?.let { WifiInfo(it, key, auth) }
    }

    /** Texto para QR Code de Wi-Fi (formato reconhecido por Android e iOS). */
    fun wifiQrText(ssid: String, password: String, auth: WifiAuth, hidden: Boolean = false): String {
        fun esc(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:").replace("\"", "\\\"")
        return buildString {
            append("WIFI:T:").append(auth.qr).append(';')
            append("S:").append(esc(ssid)).append(';')
            if (auth != WifiAuth.OPEN) append("P:").append(esc(password)).append(';')
            if (hidden) append("H:true;")
            append(';')
        }
    }

    // ---------- vCard ----------

    fun vcard(name: String, phone: String, email: String, org: String, url: String): String = buildString {
        append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
        val n = name.trim()
        append("N:").append(n.substringAfterLast(' ', n)).append(';').append(n.substringBeforeLast(' ', "")).append(";;;\r\n")
        append("FN:").append(n).append("\r\n")
        if (org.isNotBlank()) append("ORG:").append(org).append("\r\n")
        if (phone.isNotBlank()) append("TEL;TYPE=CELL:").append(phone).append("\r\n")
        if (email.isNotBlank()) append("EMAIL:").append(email).append("\r\n")
        if (url.isNotBlank()) append("URL:").append(url).append("\r\n")
        append("END:VCARD\r\n")
    }
}
