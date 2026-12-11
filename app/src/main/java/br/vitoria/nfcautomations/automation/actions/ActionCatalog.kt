package br.vitoria.nfcautomations.automation.actions

import android.content.Context
import br.vitoria.nfcautomations.automation.engine.ActionExecutor
import br.vitoria.nfcautomations.automation.engine.ActionRegistry
import br.vitoria.nfcautomations.core.data.CredentialRepository
import br.vitoria.nfcautomations.core.data.VariableRepository
import br.vitoria.nfcautomations.core.database.AppDatabase
import br.vitoria.nfcautomations.core.model.ActionDefinition
import br.vitoria.nfcautomations.core.settings.SettingsStore
import br.vitoria.nfcautomations.integration.android.ActivityLauncher
import br.vitoria.nfcautomations.integration.android.DndController
import br.vitoria.nfcautomations.integration.android.ForegroundTracker
import br.vitoria.nfcautomations.integration.android.InteractionBroker
import br.vitoria.nfcautomations.integration.android.TimerManager
import br.vitoria.nfcautomations.integration.android.TorchController
import br.vitoria.nfcautomations.integration.http.HttpEngine
import br.vitoria.nfcautomations.integration.spotify.SpotifyBridge

/** Dependências Android disponíveis para os executores de ação. */
class ActionEnv(
    val context: Context,
    val db: AppDatabase,
    val launcher: ActivityLauncher,
    val tracker: ForegroundTracker,
    val dnd: DndController,
    val torch: TorchController,
    val timers: TimerManager,
    val http: HttpEngine,
    val credentials: CredentialRepository,
    val spotify: SpotifyBridge,
    val settings: SettingsStore,
    val variables: VariableRepository,
    val interaction: InteractionBroker,
)

/** Catálogo de ações: cada módulo registra definições (metadados) e executores separadamente. */
class ActionCatalog : ActionRegistry {
    private val defs = LinkedHashMap<String, ActionDefinition>()
    private val execs = HashMap<String, ActionExecutor>()

    fun register(def: ActionDefinition, exec: ActionExecutor) {
        require(def.type !in defs) { "Ação duplicada: ${def.type}" }
        defs[def.type] = def
        execs[def.type] = exec
    }

    override fun definition(type: String) = defs[type]
    override fun executor(type: String) = execs[type]
    override fun definitions(): List<ActionDefinition> = defs.values.toList()

    companion object {
        fun create(env: ActionEnv): ActionCatalog = ActionCatalog().apply {
            AppActions.register(this, env)
            WebAppActions.register(this, env)
            AudioActions.register(this, env)
            SpotifyActions.register(this, env)
            SystemActions.register(this, env)
            TimeActions.register(this, env)
            NotifyActions.register(this, env)
            DataActions.register(this, env)
            HttpActions.register(this, env)
        }
    }
}
