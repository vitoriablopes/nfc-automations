package br.vitoria.nfcautomations.nfc

import android.app.Activity
import android.content.Context
import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import android.nfc.tech.NfcF
import android.nfc.tech.NfcV
import android.os.Bundle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.nio.charset.Charset

data class RecordInfo(
    val index: Int,
    val tnf: String,
    val type: String,
    val id: String,
    val payloadHex: String,
    val payloadSize: Int,
    val summary: String,
    val raw: NdefRecord? = null,
)

/** Fotografia de uma tag lida. */
data class TagSnapshot(
    val uidHex: String?,
    val techs: List<String>,
    val typeLabel: String,
    val ndefType: String?,
    val isNdef: Boolean,
    val isFormatable: Boolean,
    val maxSize: Int,
    val usedSize: Int,
    val writable: Boolean,
    val canMakeReadOnly: Boolean,
    val records: List<RecordInfo>,
    val message: NdefMessage?,
    val hexDump: String?,
    /** Identificador do NFC Automations gravado na tag, se houver. */
    val automationTagId: String?,
    val readError: String? = null,
) {
    val freeSize get() = (maxSize - usedSize).coerceAtLeast(0)

    fun asText(): String = buildString {
        appendLine("UID: ${uidHex ?: "indisponível"}")
        appendLine("Tipo: $typeLabel")
        appendLine("Tecnologias: ${techs.joinToString()}")
        if (isNdef) {
            appendLine("NDEF: ${ndefType ?: "-"}")
            appendLine("Capacidade: $maxSize bytes · usado: $usedSize · livre: $freeSize")
            appendLine("Gravável: ${if (writable) "sim" else "não"} · Pode bloquear: ${if (canMakeReadOnly) "sim" else "não"}")
        } else appendLine(if (isFormatable) "Sem NDEF (pode ser formatada)" else "Sem NDEF")
        records.forEach { appendLine("Registro ${it.index + 1}: [${it.tnf}] ${it.type} — ${it.summary}") }
        automationTagId?.let { appendLine("Identificador NFC Automations: $it") }
        hexDump?.let { appendLine(); appendLine("Memória:"); append(it) }
    }
}

object NfcTools {

    fun adapter(context: Context): NfcAdapter? = NfcAdapter.getDefaultAdapter(context)

    fun uidHex(tag: Tag): String? = tag.id?.takeIf { it.isNotEmpty() }?.let { NdefCodec.toHex(it) }

    private fun tnfName(tnf: Short): String = when (tnf) {
        NdefRecord.TNF_EMPTY -> "Vazio"
        NdefRecord.TNF_WELL_KNOWN -> "Well-known"
        NdefRecord.TNF_MIME_MEDIA -> "MIME"
        NdefRecord.TNF_ABSOLUTE_URI -> "URI absoluta"
        NdefRecord.TNF_EXTERNAL_TYPE -> "Tipo externo"
        NdefRecord.TNF_UNKNOWN -> "Desconhecido"
        NdefRecord.TNF_UNCHANGED -> "Inalterado"
        else -> "TNF $tnf"
    }

    fun describeRecord(r: NdefRecord, index: Int): RecordInfo {
        val type = String(r.type, Charsets.US_ASCII)
        val payload = r.payload ?: ByteArray(0)
        val summary: String = try {
            when {
                r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_TEXT) ->
                    NdefCodec.decodeText(payload)?.let { "Texto (${it.language}): ${it.text}" } ?: "Texto inválido"
                r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_URI) -> "URI: ${r.toUri()}"
                r.tnf == NdefRecord.TNF_ABSOLUTE_URI -> "URI: ${String(r.type, Charsets.UTF_8)}"
                r.tnf == NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(NdefRecord.RTD_SMART_POSTER) -> "Smart Poster (${payload.size} bytes)"
                r.tnf == NdefRecord.TNF_EXTERNAL_TYPE && type == "android.com:pkg" -> "Android Application Record: ${String(payload, Charsets.US_ASCII)}"
                r.tnf == NdefRecord.TNF_EXTERNAL_TYPE && type == NdefCodec.EXTERNAL_FULL ->
                    NdefCodec.decodeTagId(payload)?.let { "Identificador NFC Automations: $it" } ?: "Identificador NFC Automations inválido"
                r.tnf == NdefRecord.TNF_MIME_MEDIA && type.equals("application/vnd.wfa.wsc", true) ->
                    NdefCodec.parseWifiWsc(payload)?.let { "Wi-Fi: ${it.ssid} (senha oculta)" } ?: "Wi-Fi (formato não reconhecido)"
                r.tnf == NdefRecord.TNF_MIME_MEDIA && (type.startsWith("text/") || type.contains("json")) -> "$type: ${String(payload, Charsets.UTF_8).take(300)}"
                r.tnf == NdefRecord.TNF_MIME_MEDIA -> "$type (${payload.size} bytes)"
                r.tnf == NdefRecord.TNF_EMPTY -> "Registro vazio"
                else -> printable(payload)
            }
        } catch (e: Exception) { "Não decodificado: ${e.message}" }
        return RecordInfo(
            index = index, tnf = tnfName(r.tnf), type = type, id = r.id?.let { NdefCodec.toHex(it) } ?: "",
            payloadHex = NdefCodec.toHex(payload, " "), payloadSize = payload.size, summary = summary, raw = r,
        )
    }

    private fun printable(b: ByteArray): String {
        val s = runCatching { String(b, Charset.forName("UTF-8")) }.getOrDefault("")
        return if (s.isNotEmpty() && s.all { it.isLetterOrDigit() || it.isWhitespace() || it in ".,:;/-_@#?=&%+!()[]{}'\"" }) s.take(300)
        else "${b.size} bytes"
    }

    fun findAutomationId(message: NdefMessage?): String? = message?.records?.firstNotNullOfOrNull { r ->
        if (r.tnf == NdefRecord.TNF_EXTERNAL_TYPE && String(r.type, Charsets.US_ASCII).equals(NdefCodec.EXTERNAL_FULL, true)) NdefCodec.decodeTagId(r.payload) else null
    }

    fun messageFromIntentExtras(raw: Array<android.os.Parcelable>?): NdefMessage? =
        raw?.firstOrNull() as? NdefMessage

    /** Lê informações da tag. [deep] também lê a memória bruta (MIFARE Ultralight/NTAG) e identifica o modelo. */
    fun inspect(tag: Tag, deep: Boolean): TagSnapshot {
        val techs = tag.techList.map { it.substringAfterLast('.') }
        var typeLabel = guessType(tag)
        var ndefType: String? = null
        var maxSize = 0
        var used = 0
        var writable = false
        var canLock = false
        var message: NdefMessage? = null
        var err: String? = null
        val ndef = Ndef.get(tag)
        if (ndef != null) {
            ndefType = ndef.type
            maxSize = ndef.maxSize
            writable = ndef.isWritable
            canLock = runCatching { ndef.canMakeReadOnly() }.getOrDefault(false)
            message = ndef.cachedNdefMessage
            if (message == null) {
                try {
                    ndef.connect()
                    message = ndef.ndefMessage
                } catch (e: Exception) {
                    if (e !is FormatException) err = "Falha ao ler NDEF: ${e.message ?: e::class.java.simpleName}"
                } finally { runCatching { ndef.close() } }
            }
            used = message?.byteArrayLength ?: 0
        }
        var dump: String? = null
        if (deep) {
            ntagModel(tag)?.let { typeLabel = it.first }
            dump = runCatching { readMemory(tag) }.getOrNull()
        }
        val records = message?.records?.mapIndexed { i, r -> describeRecord(r, i) } ?: emptyList()
        return TagSnapshot(
            uidHex = uidHex(tag), techs = techs, typeLabel = typeLabel, ndefType = ndefType,
            isNdef = ndef != null, isFormatable = NdefFormatable.get(tag) != null,
            maxSize = maxSize, usedSize = used, writable = writable, canMakeReadOnly = canLock,
            records = records, message = message, hexDump = dump, automationTagId = findAutomationId(message), readError = err,
        )
    }

    private fun guessType(tag: Tag): String {
        val t = tag.techList.toSet()
        return when {
            MifareClassic::class.java.name in t -> "MIFARE Classic"
            MifareUltralight::class.java.name in t -> when (MifareUltralight.get(tag)?.type) {
                MifareUltralight.TYPE_ULTRALIGHT_C -> "MIFARE Ultralight C"
                else -> "MIFARE Ultralight / NTAG"
            }
            IsoDep::class.java.name in t -> "ISO-DEP (ISO 14443-4)"
            NfcV::class.java.name in t -> "NFC-V (ISO 15693)"
            NfcF::class.java.name in t -> "NFC-F (FeliCa)"
            NfcB::class.java.name in t -> "NFC-B"
            NfcA::class.java.name in t -> "NFC-A"
            else -> "Desconhecido"
        }
    }

    /** NTAG213/215/216 via comando GET_VERSION. Retorna (nome, total de páginas). */
    fun ntagModel(tag: Tag): Pair<String, Int>? {
        val nfcA = NfcA.get(tag) ?: return null
        if (MifareUltralight::class.java.name !in tag.techList) return null
        return try {
            nfcA.connect()
            val v = nfcA.transceive(byteArrayOf(0x60))
            if (v.size >= 8 && v[1] == 0x04.toByte() && v[2] == 0x04.toByte()) {
                when (v[6].toInt() and 0xFF) {
                    0x0F -> "NTAG213 (144 bytes)" to 45
                    0x11 -> "NTAG215 (504 bytes)" to 135
                    0x13 -> "NTAG216 (888 bytes)" to 231
                    else -> "NTAG (modelo ${"%02X".format(v[6])})" to 0
                }
            } else if (v.size >= 8 && v[2] == 0x03.toByte()) "MIFARE Ultralight EV1" to (if ((v[6].toInt() and 0xFF) == 0x0B) 20 else 41)
            else null
        } catch (_: Exception) { null } finally { runCatching { nfcA.close() } }
    }

    /** Lê a memória acessível de tags MIFARE Ultralight/NTAG (páginas protegidas encerram a leitura). */
    fun readMemory(tag: Tag): String? {
        val mu = MifareUltralight.get(tag) ?: return null
        val pages = ntagModel(tag)?.second?.takeIf { it > 0 } ?: 64
        val out = java.io.ByteArrayOutputStream()
        try {
            mu.connect()
            var p = 0
            while (p < pages) {
                val data = try { mu.readPages(p) } catch (e: IOException) { break }
                val take = minOf(4, pages - p) * 4
                out.write(data, 0, minOf(take, data.size))
                p += 4
            }
        } catch (_: Exception) {
        } finally { runCatching { mu.close() } }
        val bytes = out.toByteArray()
        return if (bytes.isEmpty()) null else NdefCodec.pageDump(bytes)
    }

    sealed class WriteResult {
        data class Ok(val verified: Boolean, val message: String) : WriteResult()
        data class Error(val message: String) : WriteResult()
    }

    /** Grava a mensagem (formatando se necessário) e relê para verificar. */
    fun write(tag: Tag, message: NdefMessage, allowFormat: Boolean = true): WriteResult {
        val size = message.byteArrayLength
        val ndef = Ndef.get(tag)
        try {
            if (ndef != null) {
                ndef.connect()
                try {
                    if (!ndef.isWritable) return WriteResult.Error("Tag protegida contra gravação")
                    if (size > ndef.maxSize) return WriteResult.Error("Conteúdo ($size bytes) maior que a capacidade (${ndef.maxSize} bytes)")
                    ndef.writeNdefMessage(message)
                } finally { runCatching { ndef.close() } }
            } else {
                val fmt = NdefFormatable.get(tag) ?: return WriteResult.Error("Esta tag não suporta NDEF")
                if (!allowFormat) return WriteResult.Error("A tag precisa ser formatada para NDEF")
                fmt.connect()
                try { fmt.format(message) } finally { runCatching { fmt.close() } }
            }
        } catch (e: TagLostException) {
            return WriteResult.Error("A tag foi afastada durante a gravação. Mantenha o celular parado e tente de novo.")
        } catch (e: Exception) {
            return WriteResult.Error("Falha na gravação: ${e.message ?: e::class.java.simpleName}")
        }
        return verify(tag, message)
    }

    fun verify(tag: Tag, expected: NdefMessage): WriteResult {
        val ndef = Ndef.get(tag) ?: return WriteResult.Ok(false, "Gravado; verificação indisponível nesta tag")
        return try {
            ndef.connect()
            val read = ndef.ndefMessage
            if (read != null && read.toByteArray().contentEquals(expected.toByteArray())) WriteResult.Ok(true, "Gravado e verificado (${expected.byteArrayLength} bytes)")
            else WriteResult.Error("A releitura não corresponde ao conteúdo gravado")
        } catch (e: Exception) {
            WriteResult.Ok(false, "Gravado, mas a releitura falhou (${e.message ?: "tag afastada"}). Leia a tag novamente para conferir.")
        } finally { runCatching { ndef.close() } }
    }

    fun emptyMessage() = NdefMessage(NdefRecord(NdefRecord.TNF_EMPTY, null, null, null))

    fun makeReadOnly(tag: Tag): WriteResult {
        val ndef = Ndef.get(tag) ?: return WriteResult.Error("A tag não é NDEF")
        return try {
            ndef.connect()
            if (!ndef.canMakeReadOnly()) WriteResult.Error("Esta tag não permite bloqueio")
            else if (ndef.makeReadOnly()) WriteResult.Ok(true, "Tag bloqueada permanentemente (somente leitura)")
            else WriteResult.Error("O bloqueio não foi aceito pela tag")
        } catch (e: Exception) {
            WriteResult.Error("Falha ao bloquear: ${e.message ?: e::class.java.simpleName}")
        } finally { runCatching { ndef.close() } }
    }

    fun formatEmpty(tag: Tag): WriteResult {
        val fmt = NdefFormatable.get(tag) ?: return if (Ndef.get(tag) != null) WriteResult.Ok(true, "A tag já está formatada para NDEF") else WriteResult.Error("A tag não pode ser formatada para NDEF")
        return try {
            fmt.connect(); fmt.format(emptyMessage()); WriteResult.Ok(true, "Tag formatada para NDEF")
        } catch (e: Exception) {
            WriteResult.Error("Falha ao formatar: ${e.message ?: e::class.java.simpleName}")
        } finally { runCatching { fmt.close() } }
    }
}

/**
 * Leitura NFC com o app aberto (reader mode). Quando uma tela pede uma tag
 * ([awaitTag]), a próxima leitura vai para ela; caso contrário, vai para [defaultHandler]
 * (que executa automações de tags cadastradas).
 */
class NfcSession {
    @Volatile private var pending: CompletableDeferred<Tag>? = null
    var defaultHandler: ((Tag) -> Unit)? = null
    private val _waiting = MutableStateFlow(false)
    val waiting: StateFlow<Boolean> = _waiting.asStateFlow()

    fun enable(activity: Activity) {
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or
            NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NFC_BARCODE
        val extras = Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 250) }
        runCatching { adapter.enableReaderMode(activity, { tag -> onTag(tag) }, flags, extras) }
    }

    fun disable(activity: Activity) {
        runCatching { NfcAdapter.getDefaultAdapter(activity)?.disableReaderMode(activity) }
    }

    suspend fun awaitTag(): Tag {
        pending?.cancel()
        val d = CompletableDeferred<Tag>()
        pending = d
        _waiting.value = true
        try {
            return d.await()
        } finally {
            if (pending === d) pending = null
            _waiting.value = pending != null
        }
    }

    fun cancelAwait() {
        pending?.cancel()
        pending = null
        _waiting.value = false
    }

    private fun onTag(tag: Tag) {
        val p = pending
        if (p != null && !p.isCompleted) {
            pending = null
            p.complete(tag)
        } else defaultHandler?.invoke(tag)
    }
}
