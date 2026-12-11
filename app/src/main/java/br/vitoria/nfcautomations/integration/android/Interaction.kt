package br.vitoria.nfcautomations.integration.android

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import br.vitoria.nfcautomations.NfcAutomationsApp
import br.vitoria.nfcautomations.R
import br.vitoria.nfcautomations.automation.engine.ErrorDecision
import br.vitoria.nfcautomations.automation.engine.UserInteraction
import br.vitoria.nfcautomations.core.model.newId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

enum class InteractionKind { CONFIRM, CHOICE, INPUT, ERROR }

data class InteractionRequest(
    val id: String,
    val executionId: String,
    val kind: InteractionKind,
    val title: String,
    val message: String,
    val options: List<String> = emptyList(),
    val notificationId: Int = 0,
)

/**
 * Pergunta ao usuário durante uma execução. Se alguma tela do app estiver visível,
 * mostra um diálogo; senão, publica uma notificação com botões (ou campo de resposta).
 * A primeira resposta (diálogo ou notificação) vale.
 */
class InteractionBroker(private val context: Context, private val tracker: ForegroundTracker) : UserInteraction {
    private val pending = ConcurrentHashMap<String, CompletableDeferred<String?>>()
    private val _requests = MutableStateFlow<List<InteractionRequest>>(emptyList())
    val requests: StateFlow<List<InteractionRequest>> = _requests.asStateFlow()

    fun resolve(requestId: String, answer: String?) {
        pending.remove(requestId)?.complete(answer)
    }

    /** Cancela perguntas de uma execução encerrada. */
    fun cancelFor(executionId: String) {
        _requests.value.filter { it.executionId == executionId }.forEach { resolve(it.id, null) }
    }

    private suspend fun ask(req: InteractionRequest): String? {
        val d = CompletableDeferred<String?>()
        pending[req.id] = d
        val notifId = Notifier.nextId()
        val full = req.copy(notificationId = notifId)
        _requests.update { it + full }
        if (!tracker.isAppVisible) postNotification(full)
        return try {
            d.await()
        } finally {
            pending.remove(req.id)
            _requests.update { list -> list.filterNot { it.id == req.id } }
            Notifier.cancel(context, notifId)
        }
    }

    override suspend fun confirm(executionId: String, title: String, message: String): Boolean =
        ask(InteractionRequest(newId(), executionId, InteractionKind.CONFIRM, title, message, listOf("Continuar", "Cancelar"))) == "0"

    override suspend fun choose(executionId: String, title: String, options: List<String>): Int? =
        ask(InteractionRequest(newId(), executionId, InteractionKind.CHOICE, title, "", options.take(10)))?.toIntOrNull()

    override suspend fun input(executionId: String, title: String, hint: String): String? =
        ask(InteractionRequest(newId(), executionId, InteractionKind.INPUT, title, hint))

    override suspend fun onError(executionId: String, title: String, message: String): ErrorDecision =
        when (ask(InteractionRequest(newId(), executionId, InteractionKind.ERROR, title, message, listOf("Tentar novamente", "Continuar", "Encerrar")))) {
            "0" -> ErrorDecision.RETRY
            "1" -> ErrorDecision.CONTINUE
            else -> ErrorDecision.STOP
        }

    private fun answerIntent(req: InteractionRequest, answer: String, code: Int): PendingIntent {
        val i = Intent(context, InteractionReceiver::class.java)
            .setAction(InteractionReceiver.ACTION_ANSWER)
            .putExtra(InteractionReceiver.EXTRA_REQUEST, req.id)
            .putExtra(InteractionReceiver.EXTRA_ANSWER, answer)
        return PendingIntent.getBroadcast(context, req.notificationId * 16 + code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun postNotification(req: InteractionRequest) {
        val b = NotificationCompat.Builder(context, Channels.INTERACTION)
            .setSmallIcon(R.drawable.ic_stat_auto)
            .setContentTitle(req.title)
            .setContentText(req.message.ifBlank { "Toque para responder no app" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(req.message.ifBlank { "Toque para responder no app" }))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setContentIntent(Notifier.openAppIntent(context))
        when (req.kind) {
            InteractionKind.INPUT -> {
                val remote = RemoteInput.Builder(InteractionReceiver.KEY_TEXT).setLabel(req.message.ifBlank { "Resposta" }).build()
                val i = Intent(context, InteractionReceiver::class.java)
                    .setAction(InteractionReceiver.ACTION_ANSWER)
                    .putExtra(InteractionReceiver.EXTRA_REQUEST, req.id)
                // RemoteInput exige PendingIntent mutável para receber o texto.
                val pi = PendingIntent.getBroadcast(context, req.notificationId * 16, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                b.addAction(NotificationCompat.Action.Builder(R.drawable.ic_stat_auto, "Responder", pi).addRemoteInput(remote).build())
                b.addAction(0, "Cancelar", answerIntent(req, InteractionReceiver.CANCEL, 1))
            }
            else -> req.options.take(3).forEachIndexed { i, label -> b.addAction(0, label, answerIntent(req, i.toString(), i + 2)) }
        }
        if (req.kind == InteractionKind.CHOICE && req.options.size > 3) {
            b.setContentText("Há ${req.options.size} opções: toque para escolher no app")
        }
        Notifier.post(context, req.notificationId, b)
    }
}

class InteractionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ANSWER) return
        val id = intent.getStringExtra(EXTRA_REQUEST) ?: return
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_TEXT)?.toString()
        val answer = text ?: intent.getStringExtra(EXTRA_ANSWER)?.takeIf { it != CANCEL }
        (context.applicationContext as NfcAutomationsApp).container.interaction.resolve(id, answer)
    }

    companion object {
        const val ACTION_ANSWER = "br.vitoria.nfcautomations.INTERACTION_ANSWER"
        const val EXTRA_REQUEST = "request"
        const val EXTRA_ANSWER = "answer"
        const val KEY_TEXT = "text"
        const val CANCEL = "__cancel__"
    }
}
