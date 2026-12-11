package br.vitoria.nfcautomations.automation.triggers

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.Tag
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import br.vitoria.nfcautomations.R
import br.vitoria.nfcautomations.automation.engine.AutomationDef
import br.vitoria.nfcautomations.automation.engine.AutomationEngine
import br.vitoria.nfcautomations.automation.engine.ConditionEvaluator
import br.vitoria.nfcautomations.automation.engine.ExecutionContext
import br.vitoria.nfcautomations.automation.engine.ExecutionOutcome
import br.vitoria.nfcautomations.automation.engine.ExecutionStatus
import br.vitoria.nfcautomations.automation.engine.StartResult
import br.vitoria.nfcautomations.automation.engine.TagDispatchPlanner
import br.vitoria.nfcautomations.automation.engine.TagPlan
import br.vitoria.nfcautomations.automation.engine.TriggerGate
import br.vitoria.nfcautomations.automation.engine.TriggerInfo
import br.vitoria.nfcautomations.core.data.AutomationRepository
import br.vitoria.nfcautomations.core.data.HistoryRepository
import br.vitoria.nfcautomations.core.data.TagRepository
import br.vitoria.nfcautomations.core.data.VariableRepository
import br.vitoria.nfcautomations.core.database.AppDatabase
import br.vitoria.nfcautomations.core.database.AutomationEntity
import br.vitoria.nfcautomations.core.database.TagEntity
import br.vitoria.nfcautomations.core.database.TimerEntity
import br.vitoria.nfcautomations.core.database.TriggerType
import br.vitoria.nfcautomations.core.settings.SettingsStore
import br.vitoria.nfcautomations.integration.android.Channels
import br.vitoria.nfcautomations.integration.android.ForegroundTracker
import br.vitoria.nfcautomations.integration.android.InteractionBroker
import br.vitoria.nfcautomations.integration.android.Notifier
import br.vitoria.nfcautomations.integration.android.ScheduleManager
import br.vitoria.nfcautomations.nfc.NfcTools
import br.vitoria.nfcautomations.service.ExecutionService
import br.vitoria.nfcautomations.service.RunActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Resultado da identificação de uma tag lida. */
data class TagResolution(
    val tag: TagEntity?,
    val uid: String?,
    val ndefId: String?,
    val summary: String,
)

sealed class TagDecision {
    data class Run(val tag: TagEntity, val automations: List<AutomationEntity>) : TagDecision()
    data class Menu(val tag: TagEntity, val automations: List<AutomationEntity>) : TagDecision()
    data class NoAction(val tag: TagEntity?, val reason: String) : TagDecision()
    data class Debounced(val tag: TagEntity) : TagDecision()
}

/**
 * Liga gatilhos ao motor: resolve tags, aplica debounce e comportamento da tag,
 * inicia execuções (com o serviço em primeiro plano) e trata gatilhos de horário,
 * término de temporizador e término de automação.
 */
class RunCoordinator(
    private val context: Context,
    private val db: AppDatabase,
    private val automations: AutomationRepository,
    private val tags: TagRepository,
    private val history: HistoryRepository,
    private val variables: VariableRepository,
    private val engineProvider: () -> AutomationEngine,
    private val settings: SettingsStore,
    private val gate: TriggerGate,
    private val schedules: ScheduleManager,
    private val tracker: ForegroundTracker,
    private val interaction: InteractionBroker,
    private val scope: CoroutineScope,
    private val contextFactory: (AutomationDef) -> ExecutionContext,
) {
    private val engine get() = engineProvider()

    /** Identifica uma tag: primeiro pelo identificador gravado (NDEF), depois pelo UID. */
    suspend fun resolve(tagObj: Tag?, message: NdefMessage?): TagResolution {
        val uid = tagObj?.let { NfcTools.uidHex(it) }
        val msg = message ?: tagObj?.let { t -> android.nfc.tech.Ndef.get(t)?.cachedNdefMessage }
        val ndefId = NfcTools.findAutomationId(msg)
        if (ndefId != null) {
            val t = tags.get(ndefId)
            if (t != null) return TagResolution(t, uid, ndefId, "Identificador NFC Automations")
            return TagResolution(null, uid, ndefId, "Identificador NFC Automations não cadastrado neste aparelho")
        }
        if (uid != null) {
            tags.findByUid(uid)?.let { return TagResolution(it, uid, null, "UID") }
        }
        return TagResolution(null, uid, null, if (uid != null) "Tag não cadastrada" else "Tag sem identificação")
    }

    /** Decide o que fazer com uma tag cadastrada (debounce, comportamento, condições iniciais). */
    suspend fun decide(tag: TagEntity): TagDecision {
        if (!tag.enabled) return TagDecision.NoAction(tag, "Tag desativada")
        val s = settings.current()
        val cfg = TriggerGate.Config(minIntervalMs = tag.debounceMs ?: s.defaultDebounceMs, maxPerWindow = tag.maxPerMinute, windowMs = 60_000)
        if (!gate.tryPass("tag:" + tag.id, cfg)) return TagDecision.Debounced(tag)
        tags.touch(tag.id)
        val links = tags.links(tag.id).filter { it.enabled }
        val autos = links.mapNotNull { automations.get(it.automationId) }.filter { it.enabled && !it.archived }
        variables.ensureLoaded()
        val plan = TagDispatchPlanner.plan(tag.behavior, autos.map { it.id }, tag.cycleIndex) { id ->
            val a = autos.first { it.id == id }
            val pre = a.precondition ?: return@plan true
            ConditionEvaluator(contextFactory(a.toDef())).evaluate(pre)
        }
        return when (plan) {
            is TagPlan.Run -> {
                plan.nextCycleIndex?.let { tags.setCycle(tag.id, it) }
                TagDecision.Run(tag, plan.automationIds.mapNotNull { id -> autos.firstOrNull { it.id == id } })
            }
            is TagPlan.Menu -> TagDecision.Menu(tag, plan.automationIds.mapNotNull { id -> autos.firstOrNull { it.id == id } })
            is TagPlan.NoAction -> TagDecision.NoAction(tag, plan.reason)
        }
    }

    fun ensureService() {
        try {
            ContextCompat.startForegroundService(context, Intent(context, ExecutionService::class.java))
        } catch (_: Exception) {
            // O Android pode recusar iniciar o serviço em segundo plano; a execução segue sem ele.
        }
    }

    fun start(a: AutomationEntity, trigger: TriggerInfo): StartResult {
        val r = engine.start(a.toDef(), trigger, a.concurrency)
        if (r is StartResult.Started) ensureService()
        return r
    }

    /** Executa várias automações em sequência (comportamento "todas em ordem"). */
    fun startSequence(list: List<AutomationEntity>, trigger: TriggerInfo, onStarted: (String) -> Unit = {}) {
        scope.launch {
            for (a in list) {
                val r = start(a, trigger)
                if (r is StartResult.Started) {
                    onStarted(r.executionId)
                    r.completion.await()
                }
            }
        }
    }

    /**
     * Gatilhos sem interface (horário, temporizador, término de automação).
     * Automações que exigem confirmação/biometria geram uma notificação para o usuário concluir.
     */
    suspend fun runBackground(a: AutomationEntity, trigger: TriggerInfo) {
        if (!a.enabled || a.archived) return
        if (a.requireBiometric || a.requireConfirmation) {
            val id = Notifier.nextId()
            val pi = PendingIntent.getActivity(
                context, id, RunActivity.manualIntent(context, a.id, trigger.label, trigger.type),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val b = NotificationCompat.Builder(context, Channels.INTERACTION)
                .setSmallIcon(R.drawable.ic_stat_auto)
                .setContentTitle("Confirmar: ${a.name}")
                .setContentText("${trigger.label}. Esta automação exige confirmação. Toque para continuar.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
            Notifier.post(context, id, b)
            return
        }
        start(a, trigger)
    }

    suspend fun onScheduleAlarm(triggerId: String) {
        val trig = db.triggers().ofType(TriggerType.SCHEDULE).firstOrNull { it.id == triggerId } ?: return
        val a = automations.get(trig.automationId) ?: return
        schedules.reschedule(trig.id, trig.config)
        runBackground(a, TriggerInfo(TriggerInfo.SCHEDULE, "Horário programado ${trig.config["time"] ?: ""}"))
    }

    suspend fun onTimerFinished(t: TimerEntity) {
        t.thenAutomationId?.let { id -> automations.get(id)?.let { runBackground(it, TriggerInfo(TriggerInfo.TIMER_END, "Fim do temporizador ${t.name}")) } }
        for (trig in db.triggers().ofType(TriggerType.TIMER_END)) {
            val name = trig.config["timer"].orEmpty()
            if (name.isNotBlank() && !name.equals(t.name, true)) continue
            automations.get(trig.automationId)?.let { runBackground(it, TriggerInfo(TriggerInfo.TIMER_END, "Fim do temporizador ${t.name}")) }
        }
    }

    suspend fun onAutomationFinished(def: AutomationDef, outcome: ExecutionOutcome) {
        interaction.cancelFor(outcome.executionId)
        val s = settings.current()
        if (s.notifyOnFailure && outcome.status == ExecutionStatus.FAILED && !tracker.isAppVisible) {
            Notifier.failure(context, "Falha: ${def.name}", outcome.message, outcome.executionId)
        }
        for (trig in db.triggers().ofType(TriggerType.AUTOMATION_END)) {
            if (trig.config["source"] != def.id || trig.automationId == def.id) continue
            val want = trig.config["status"] ?: "any"
            val ok = outcome.status == ExecutionStatus.COMPLETED || outcome.status == ExecutionStatus.PARTIAL
            if (want == "success" && !ok) continue
            if (want == "failure" && ok) continue
            automations.get(trig.automationId)?.let { runBackground(it, TriggerInfo(TriggerInfo.AUTOMATION_END, "Após \"${def.name}\"")) }
        }
    }
}
