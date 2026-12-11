package br.vitoria.nfcautomations.feature.nfc

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.vitoria.nfcautomations.AppContainer
import br.vitoria.nfcautomations.nfc.NfcTools
import br.vitoria.nfcautomations.nfc.TagSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface NfcOp {
    data object Idle : NfcOp
    data class Waiting(val prompt: String) : NfcOp
    data class Busy(val text: String) : NfcOp
    data class Read(val snapshot: TagSnapshot) : NfcOp
    data class ConfirmWrite(val current: TagSnapshot, val message: NdefMessage, val title: String, val lock: Boolean = false) : NfcOp
    data class Done(val ok: Boolean, val title: String, val message: String, val snapshot: TagSnapshot? = null) : NfcOp
}

/** Operações NFC da tela NFC (independentes do motor de automações). */
class NfcViewModel(private val c: AppContainer) : ViewModel() {
    private val _op = MutableStateFlow<NfcOp>(NfcOp.Idle)
    val op: StateFlow<NfcOp> = _op.asStateFlow()
    private var job: Job? = null
    /** Conteúdo copiado de uma tag (ferramenta "Copiar"). */
    var clipboard: NdefMessage? = null
        private set

    fun cancel() {
        job?.cancel()
        c.nfcSession.cancelAwait()
        _op.value = NfcOp.Idle
    }

    fun reset() { _op.value = NfcOp.Idle }

    private fun launchOp(block: suspend () -> Unit) {
        job?.cancel()
        job = viewModelScope.launch {
            try { block() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                _op.value = NfcOp.Done(false, "Erro", e.message ?: e::class.java.simpleName)
            }
        }
    }

    private suspend fun waitTag(prompt: String): Tag {
        _op.value = NfcOp.Waiting(prompt)
        return c.nfcSession.awaitTag()
    }

    fun read(deep: Boolean = true) = launchOp {
        val tag = waitTag("Aproxime a tag para ler")
        _op.value = NfcOp.Busy("Lendo…")
        val snap = withContext(Dispatchers.IO) { NfcTools.inspect(tag, deep) }
        _op.value = NfcOp.Read(snap)
    }

    /** Passo 1 da gravação: lê o conteúdo atual para mostrar a comparação antes de sobrescrever. */
    fun prepareWrite(message: NdefMessage, title: String = "Gravar") = launchOp {
        val tag = waitTag("Aproxime a tag que será gravada")
        val snap = withContext(Dispatchers.IO) { NfcTools.inspect(tag, false) }
        _op.value = NfcOp.ConfirmWrite(snap, message, title)
    }

    /** Passo 2: grava após confirmação e relê para verificar. */
    fun confirmWrite(expectedUid: String?, message: NdefMessage) = launchOp {
        val tag = waitTag("Aproxime a tag novamente para gravar (mantenha parada)")
        val uid = NfcTools.uidHex(tag)
        if (expectedUid != null && uid != null && uid != expectedUid) {
            _op.value = NfcOp.Done(false, "Tag diferente", "A tag aproximada não é a mesma que foi lida antes. Nada foi gravado.")
            return@launchOp
        }
        _op.value = NfcOp.Busy("Gravando…")
        val r = withContext(Dispatchers.IO) { NfcTools.write(tag, message) }
        val after = withContext(Dispatchers.IO) { runCatching { NfcTools.inspect(tag, false) }.getOrNull() }
        _op.value = when (r) {
            is NfcTools.WriteResult.Ok -> NfcOp.Done(true, if (r.verified) "Gravado e verificado" else "Gravado", r.message, after)
            is NfcTools.WriteResult.Error -> NfcOp.Done(false, "Falha na gravação", r.message, after)
        }
    }

    fun erase() = prepareWrite(NfcTools.emptyMessage(), "Apagar conteúdo NDEF")

    fun format() = launchOp {
        val tag = waitTag("Aproxime a tag a formatar")
        _op.value = NfcOp.Busy("Formatando…")
        val r = withContext(Dispatchers.IO) { NfcTools.formatEmpty(tag) }
        _op.value = when (r) {
            is NfcTools.WriteResult.Ok -> NfcOp.Done(true, "Formatação", r.message)
            is NfcTools.WriteResult.Error -> NfcOp.Done(false, "Formatação", r.message)
        }
    }

    fun copySource() = launchOp {
        val tag = waitTag("Aproxime a tag de ORIGEM")
        val snap = withContext(Dispatchers.IO) { NfcTools.inspect(tag, false) }
        val m = snap.message
        if (m == null || m.records.all { it.tnf == NdefRecord.TNF_EMPTY }) {
            _op.value = NfcOp.Done(false, "Nada para copiar", "A tag de origem não tem conteúdo NDEF.")
            return@launchOp
        }
        clipboard = m
        _op.value = NfcOp.Done(true, "Conteúdo copiado", "${m.records.size} registro(s), ${m.byteArrayLength} bytes. Agora use \"Colar na tag de destino\".", snap)
    }

    fun pasteToTarget() {
        val m = clipboard ?: run { _op.value = NfcOp.Done(false, "Nada copiado", "Copie uma tag antes."); return }
        prepareWrite(m, "Colar conteúdo copiado")
    }

    fun prepareLock() = launchOp {
        val tag = waitTag("Aproxime a tag que será BLOQUEADA")
        val snap = withContext(Dispatchers.IO) { NfcTools.inspect(tag, false) }
        _op.value = NfcOp.ConfirmWrite(snap, snap.message ?: NfcTools.emptyMessage(), "Tornar somente leitura", lock = true)
    }

    fun confirmLock(expectedUid: String?) = launchOp {
        val tag = waitTag("Aproxime a mesma tag para bloquear")
        if (expectedUid != null && NfcTools.uidHex(tag) != expectedUid) {
            _op.value = NfcOp.Done(false, "Tag diferente", "Nada foi alterado."); return@launchOp
        }
        val r = withContext(Dispatchers.IO) { NfcTools.makeReadOnly(tag) }
        _op.value = when (r) {
            is NfcTools.WriteResult.Ok -> NfcOp.Done(true, "Tag bloqueada", r.message)
            is NfcTools.WriteResult.Error -> NfcOp.Done(false, "Bloqueio", r.message)
        }
    }

    fun readForExport(onMessage: (NdefMessage) -> Unit) = launchOp {
        val tag = waitTag("Aproxime a tag para exportar o conteúdo")
        val snap = withContext(Dispatchers.IO) { NfcTools.inspect(tag, false) }
        val m = snap.message
        if (m == null) { _op.value = NfcOp.Done(false, "Sem conteúdo", "A tag não tem conteúdo NDEF."); return@launchOp }
        onMessage(m)
        _op.value = NfcOp.Done(true, "Conteúdo lido", "Escolha onde salvar o arquivo.", snap)
    }

    override fun onCleared() {
        c.nfcSession.cancelAwait()
        super.onCleared()
    }
}
