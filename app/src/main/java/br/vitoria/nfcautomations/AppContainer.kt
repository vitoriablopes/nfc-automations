package br.vitoria.nfcautomations

import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import br.vitoria.nfcautomations.automation.actions.ActionCatalog
import br.vitoria.nfcautomations.automation.actions.ActionEnv
import br.vitoria.nfcautomations.automation.engine.AutomationDef
import br.vitoria.nfcautomations.automation.engine.AutomationEngine
import br.vitoria.nfcautomations.automation.engine.Clock
import br.vitoria.nfcautomations.automation.engine.EngineLimits
import br.vitoria.nfcautomations.automation.engine.ExecutionContext
import br.vitoria.nfcautomations.automation.engine.ExecutionRecorder
import br.vitoria.nfcautomations.automation.engine.ExecutionRunner
import br.vitoria.nfcautomations.automation.engine.ExecutionStatus
import br.vitoria.nfcautomations.automation.engine.LogKind
import br.vitoria.nfcautomations.automation.engine.ResourceLocks
import br.vitoria.nfcautomations.automation.engine.TriggerGate
import br.vitoria.nfcautomations.automation.engine.TriggerInfo
import br.vitoria.nfcautomations.automation.triggers.RunCoordinator
import br.vitoria.nfcautomations.core.data.AutomationRepository
import br.vitoria.nfcautomations.core.data.CredentialRepository
import br.vitoria.nfcautomations.core.data.HistoryRepository
import br.vitoria.nfcautomations.core.data.TagRepository
import br.vitoria.nfcautomations.core.data.VariableRepository
import br.vitoria.nfcautomations.core.database.AppDatabase
import br.vitoria.nfcautomations.core.model.newId
import br.vitoria.nfcautomations.core.settings.SettingsStore
import br.vitoria.nfcautomations.core.settings.UserSettings
import br.vitoria.nfcautomations.integration.android.ActivityLauncher
import br.vitoria.nfcautomations.integration.android.AlarmScheduler
import br.vitoria.nfcautomations.integration.android.AndroidDeviceState
import br.vitoria.nfcautomations.integration.android.DndController
import br.vitoria.nfcautomations.integration.android.ForegroundTracker
import br.vitoria.nfcautomations.integration.android.InteractionBroker
import br.vitoria.nfcautomations.integration.android.ScheduleManager
import br.vitoria.nfcautomations.integration.android.TimerManager
import br.vitoria.nfcautomations.integration.android.TorchController
import br.vitoria.nfcautomations.integration.http.HttpEngine
import br.vitoria.nfcautomations.integration.spotify.SpotifyBridgeFactory
import br.vitoria.nfcautomations.nfc.NfcSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Injeção de dependências manual (equivalente simples ao Hilt para o tamanho do projeto). */
class AppContainer(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = AppDatabase.build(app)
    val settings = SettingsStore(app)
    @Volatile var settingsCache = UserSettings()
        private set

    val tracker = ForegroundTracker()
    val nfcSession = NfcSession()
    val interaction = InteractionBroker(app, tracker)
    val launcher = ActivityLauncher(app, tracker)
    val dnd = DndController(app)
    val torch by lazy { TorchController(app) }
    val alarms = AlarmScheduler(app)
    val timers = TimerManager(app, db, alarms, scope)
    val schedules = ScheduleManager(db, alarms)
    val http = HttpEngine()
    val credentials = CredentialRepository(db)
    val spotify = SpotifyBridgeFactory.create(app)
    val variables = VariableRepository(db, scope)
    val history = HistoryRepository(db)
    val automations = AutomationRepository(db)
    val tags = TagRepository(db)
    val deviceState = AndroidDeviceState(app, db)
    val gate = TriggerGate()

    val catalog: ActionCatalog by lazy {
        ActionCatalog.create(
            ActionEnv(app, db, launcher, tracker, dnd, torch, timers, http, credentials, spotify, settings, variables, interaction),
        )
    }

    private val limits: () -> EngineLimits = {
        val s = settingsCache
        EngineLimits(
            maxIterations = s.maxIterations.coerceIn(1, 100_000),
            maxExecutionMs = s.maxExecutionMinutes.coerceIn(1, 24 * 60) * 60_000L,
            defaultActionTimeoutMs = s.actionTimeoutSeconds.coerceIn(5, 3600) * 1000L,
        )
    }

    val runner: ExecutionRunner by lazy {
        ExecutionRunner(
            automations = { id -> automations.def(id) },
            registry = catalog,
            variables = variables,
            recorder = history,
            device = deviceState,
            interaction = interaction,
            clock = Clock.SYSTEM,
            limitsProvider = limits,
            locks = ResourceLocks(),
            backgroundScope = scope,
            onFinished = { def, outcome -> coordinator.onAutomationFinished(def, outcome) },
        )
    }

    val engine: AutomationEngine by lazy { AutomationEngine(runner, scope) }

    /** Contexto "de avaliação" (sem execução) para checar condições iniciais. */
    private val noopRecorder = object : ExecutionRecorder {
        override suspend fun onStart(executionId: String, automation: AutomationDef, trigger: TriggerInfo, startedAt: Long) {}
        override suspend fun onStatus(executionId: String, status: ExecutionStatus) {}
        override suspend fun log(executionId: String, ts: Long, kind: LogKind, message: String, stepId: String?) {}
        override suspend fun onFinish(executionId: String, status: ExecutionStatus, endedAt: Long, message: String) {}
    }

    fun evaluationContext(def: AutomationDef) = ExecutionContext(
        newId(), def, TriggerInfo(TriggerInfo.TEST, "Avaliação"), variables, deviceState, Clock.SYSTEM, 0, emptySet(),
        System.currentTimeMillis(), noopRecorder,
    )

    val coordinator: RunCoordinator by lazy {
        RunCoordinator(
            app, db, automations, tags, history, variables, { engine }, settings, gate, schedules, tracker, interaction, scope,
            ::evaluationContext,
        )
    }

    fun start() {
        timers.onTimerFinished = { t -> coordinator.onTimerFinished(t) }
        scope.launch { settings.flow.collect { s -> settingsCache = s; applyUidAlias(s.uidBackgroundEnabled) } }
        scope.launch {
            variables.ensureLoaded()
            history.markInterrupted()
            history.prune(settings.current().historyDays)
            timers.restoreAll()
            schedules.rescheduleAll()
        }
    }

    /** Liga/desliga o reconhecimento de tags por UID com o app fechado (filtro TECH_DISCOVERED opcional). */
    fun applyUidAlias(enabled: Boolean) {
        val cn = ComponentName(app, "br.vitoria.nfcautomations.UidTagAlias")
        val state = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        runCatching {
            if (app.packageManager.getComponentEnabledSetting(cn) != state) {
                app.packageManager.setComponentEnabledSetting(cn, state, PackageManager.DONT_KILL_APP)
            }
        }
    }
}
