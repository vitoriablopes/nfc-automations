package br.vitoria.nfcautomations.core.data

import br.vitoria.nfcautomations.automation.engine.AutomationDef
import br.vitoria.nfcautomations.automation.engine.ExecutionRecorder
import br.vitoria.nfcautomations.automation.engine.ExecutionStatus
import br.vitoria.nfcautomations.automation.engine.LogKind
import br.vitoria.nfcautomations.automation.engine.TriggerInfo
import br.vitoria.nfcautomations.automation.engine.VarScope
import br.vitoria.nfcautomations.automation.engine.VariableStore
import br.vitoria.nfcautomations.core.database.AppDatabase
import br.vitoria.nfcautomations.core.database.AutomationEntity
import br.vitoria.nfcautomations.core.database.CredentialEntity
import br.vitoria.nfcautomations.core.database.CredentialType
import br.vitoria.nfcautomations.core.database.ExecutionEntity
import br.vitoria.nfcautomations.core.database.ExecutionLogEntity
import br.vitoria.nfcautomations.core.database.TagEntity
import br.vitoria.nfcautomations.core.database.TriggerEntity
import br.vitoria.nfcautomations.core.database.TriggerType
import br.vitoria.nfcautomations.core.database.VariableEntity
import br.vitoria.nfcautomations.core.model.deepCopyWithNewIds
import br.vitoria.nfcautomations.core.model.newId
import br.vitoria.nfcautomations.core.security.Crypto
import br.vitoria.nfcautomations.core.security.Redactor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class AutomationRepository(private val db: AppDatabase) {
    val all = db.automations().observeAll()
    fun observe(id: String) = db.automations().observe(id)
    suspend fun get(id: String) = db.automations().get(id)
    suspend fun list() = db.automations().all()
    suspend fun triggers(id: String) = db.triggers().forAutomation(id)

    suspend fun save(a: AutomationEntity, triggers: List<TriggerEntity>) {
        db.automations().upsert(a.copy(updatedAt = System.currentTimeMillis()))
        db.triggers().replaceForAutomation(a.id, triggers.mapIndexed { i, t -> t.copy(automationId = a.id, sortOrder = if (t.type == TriggerType.NFC_TAG) t.sortOrder else i) })
    }

    suspend fun update(a: AutomationEntity) = db.automations().upsert(a.copy(updatedAt = System.currentTimeMillis()))

    /** Excluir uma automação não altera o conteúdo físico das tags. */
    suspend fun delete(id: String) {
        db.triggers().deleteForAutomation(id)
        db.automations().delete(id)
    }

    suspend fun duplicate(id: String): String? {
        val a = get(id) ?: return null
        val newIdValue = newId()
        val copy = a.copy(
            id = newIdValue, name = a.name + " (cópia)", favorite = false,
            flow = a.flow.copy(steps = a.flow.steps.map { it.deepCopyWithNewIds() }),
            createdAt = System.currentTimeMillis(), lastRunAt = null, lastStatus = null, lastMessage = null,
        )
        // A cópia não herda gatilhos de tag (evita execuções duplicadas na mesma tag).
        val trig = triggers(id).filter { it.type != TriggerType.NFC_TAG }.map { it.copy(id = newId(), automationId = newIdValue) }
        save(copy, trig)
        return newIdValue
    }

    suspend fun def(id: String): AutomationDef? = get(id)?.toDef()
}

class TagRepository(private val db: AppDatabase) {
    val all = db.tags().observeAll()
    fun observe(id: String) = db.tags().observe(id)
    suspend fun get(id: String) = db.tags().get(id)
    suspend fun list() = db.tags().all()
    suspend fun findByUid(uid: String) = db.tags().findByUid(uid)
    suspend fun findAnyByUid(uid: String) = db.tags().findAnyByUid(uid)
    suspend fun save(t: TagEntity) = db.tags().upsert(t.copy(updatedAt = System.currentTimeMillis()))
    suspend fun setCycle(id: String, index: Int) = db.tags().setCycle(id, index)
    suspend fun touch(id: String) = db.tags().touch(id)

    /** Remove o cadastro e as associações; o conteúdo gravado na tag física permanece. */
    suspend fun delete(id: String) {
        db.triggers().deleteForTag(id)
        db.tags().delete(id)
    }

    suspend fun links(tagId: String) = db.triggers().forTag(tagId)

    suspend fun setLinks(tagId: String, automationIds: List<String>) {
        val triggers = automationIds.mapIndexed { i, aid ->
            TriggerEntity(id = newId(), automationId = aid, type = TriggerType.NFC_TAG, tagId = tagId, sortOrder = i)
        }
        db.triggers().replaceTagLinks(tagId, triggers)
    }
}

/** Variáveis globais (memória) e persistentes (Room, com cache em memória). */
class VariableRepository(private val db: AppDatabase, private val scope: CoroutineScope) : VariableStore {
    private val global = ConcurrentHashMap<String, String>()
    private val persistent = ConcurrentHashMap<String, String>()
    @Volatile private var loaded = false

    val observePersistent = db.variables().observeAll()

    suspend fun ensureLoaded() {
        if (loaded) return
        db.variables().all().forEach { persistent[it.name] = it.value }
        loaded = true
    }

    override fun get(scope: VarScope, name: String): String? = when (scope) {
        VarScope.GLOBAL -> global[name]
        VarScope.PERSISTENT -> persistent[name]
        VarScope.LOCAL -> null
    }

    override suspend fun set(scope: VarScope, name: String, value: String) {
        when (scope) {
            VarScope.GLOBAL -> global[name] = value
            VarScope.PERSISTENT -> {
                persistent[name] = value
                db.variables().upsert(VariableEntity(name, value))
            }
            VarScope.LOCAL -> Unit
        }
    }

    override suspend fun delete(scope: VarScope, name: String) {
        when (scope) {
            VarScope.GLOBAL -> global.remove(name)
            VarScope.PERSISTENT -> { persistent.remove(name); db.variables().delete(name) }
            VarScope.LOCAL -> Unit
        }
    }

    override fun all(scope: VarScope): Map<String, String> = when (scope) {
        VarScope.GLOBAL -> global.toMap()
        VarScope.PERSISTENT -> persistent.toMap()
        VarScope.LOCAL -> emptyMap()
    }

    fun setPersistentAsync(name: String, value: String) = scope.launch { set(VarScope.PERSISTENT, name, value) }
}

/** Histórico de execuções no Room, com remoção de dados sensíveis nas mensagens. */
class HistoryRepository(private val db: AppDatabase) : ExecutionRecorder {
    fun recent(limit: Int = 200) = db.executions().observeRecent(limit)
    fun forAutomation(id: String, limit: Int = 50) = db.executions().observeForAutomation(id, limit)
    fun observe(id: String) = db.executions().observe(id)
    fun logs(id: String) = db.executions().observeLogs(id)
    fun failuresSince(since: Long) = db.executions().observeFailuresSince(since)

    override suspend fun onStart(executionId: String, automation: AutomationDef, trigger: TriggerInfo, startedAt: Long) {
        db.executions().insert(
            ExecutionEntity(
                id = executionId, automationId = automation.id, automationName = automation.name,
                triggerType = trigger.type, triggerLabel = trigger.label, tagId = trigger.tagId,
                startedAt = startedAt, status = ExecutionStatus.PENDING,
            ),
        )
    }

    override suspend fun onStatus(executionId: String, status: ExecutionStatus) {
        db.executions().setStatus(executionId, status)
    }

    override suspend fun log(executionId: String, ts: Long, kind: LogKind, message: String, stepId: String?) {
        db.executions().insertLog(ExecutionLogEntity(executionId = executionId, ts = ts, kind = kind, message = Redactor.redact(message).take(4000), stepId = stepId))
    }

    override suspend fun onFinish(executionId: String, status: ExecutionStatus, endedAt: Long, message: String) {
        val clean = Redactor.redact(message).take(1000)
        db.executions().finish(executionId, status, endedAt, clean)
        db.executions().get(executionId)?.let { e ->
            db.automations().setLastRun(e.automationId, e.startedAt, status, clean)
        }
    }

    suspend fun markInterrupted() = db.executions().markInterrupted(System.currentTimeMillis())

    suspend fun clear() {
        db.executions().clearLogs()
        db.executions().clearExecutions()
    }

    suspend fun prune(days: Int) {
        val before = System.currentTimeMillis() - days.coerceAtLeast(1) * 86_400_000L
        db.executions().deleteLogsBefore(before)
        db.executions().deleteBefore(before)
    }

    /** Exportação em texto já sem informações sensíveis. */
    suspend fun exportText(limit: Int = 500): String {
        val sb = StringBuilder("Histórico do NFC Automations\n\n")
        val fmt = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss", java.util.Locale("pt", "BR"))
        for (e in db.executions().recent(limit)) {
            sb.append("${fmt.format(e.startedAt)} — ${e.automationName} — ${e.status.label} — ${e.triggerLabel}\n")
            if (e.message.isNotBlank()) sb.append("  ${Redactor.redact(e.message)}\n")
            for (l in db.executions().logs(e.id)) sb.append("    [${l.kind}] ${Redactor.redact(l.message)}\n")
            sb.append('\n')
        }
        return sb.toString()
    }
}

/** Credenciais referenciadas por identificador; valores criptografados com o Keystore. */
class CredentialRepository(private val db: AppDatabase) {
    val all = db.credentials().observeAll()
    suspend fun list() = db.credentials().all()

    suspend fun save(
        id: String, label: String, type: CredentialType, secret: String,
        keyName: String = "X-API-Key", placement: String = "header", username: String = "", allowedHosts: String = "",
    ) {
        db.credentials().upsert(
            CredentialEntity(
                id = id, label = label, type = type, keyName = keyName, placement = placement,
                username = username, encryptedValue = Crypto.encrypt(secret), allowedHosts = allowedHosts,
            ),
        )
    }

    suspend fun delete(id: String) = db.credentials().delete(id)

    data class Resolved(val entity: CredentialEntity, val secret: String)

    /** Descriptografa para uso imediato e registra o valor no [Redactor]. */
    suspend fun resolve(id: String): Resolved? {
        val c = db.credentials().get(id) ?: return null
        val secret = runCatching { Crypto.decrypt(c.encryptedValue) }.getOrNull() ?: return null
        Redactor.registerSecret(secret)
        return Resolved(c, secret)
    }
}
