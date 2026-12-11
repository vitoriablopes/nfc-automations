package br.vitoria.nfcautomations.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import br.vitoria.nfcautomations.automation.engine.AutomationDef
import br.vitoria.nfcautomations.automation.engine.ConcurrencyPolicy
import br.vitoria.nfcautomations.automation.engine.ExecutionStatus
import br.vitoria.nfcautomations.automation.engine.LogKind
import br.vitoria.nfcautomations.automation.engine.TagBehavior
import br.vitoria.nfcautomations.core.model.Condition
import br.vitoria.nfcautomations.core.model.Flow
import kotlinx.serialization.Serializable

/** Como o app reconhece uma tag física. */
enum class RecognitionMode(val label: String) {
    NDEF_ID("Identificador gravado na tag"),
    UID("UID da tag (sem gravar)"),
}

@Serializable
@Entity(tableName = "tags", indices = [Index("uid")])
data class TagEntity(
    @PrimaryKey val id: String,
    val name: String,
    val icon: String = "🏷️",
    val color: Long = 0xFF3B82F6,
    val location: String = "",
    val description: String = "",
    val recognition: RecognitionMode = RecognitionMode.NDEF_ID,
    /** UID em hexadecimal (pode não ser único/permanente; nunca usado como autenticação). */
    val uid: String? = null,
    val tagType: String = "",
    val techList: String = "",
    val capacityBytes: Int = 0,
    val behavior: TagBehavior = TagBehavior.ALL_IN_ORDER,
    /** Estado da alternância (editável pelo usuário). */
    val cycleIndex: Int = 0,
    /** Intervalo mínimo entre execuções (ms). null = padrão das configurações. */
    val debounceMs: Long? = null,
    val maxPerMinute: Int = 0,
    val enabled: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val lastSeenAt: Long? = null,
)

@Serializable
@Entity(tableName = "automations")
data class AutomationEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val icon: String = "⚡",
    val color: Long = 0xFF6366F1,
    val category: String = "",
    val enabled: Boolean = true,
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val flow: Flow = Flow(),
    val precondition: Condition? = null,
    val concurrency: ConcurrencyPolicy = ConcurrencyPolicy.IGNORE_NEW,
    val timeoutMinutes: Int = 120,
    /** Pede confirmação antes de executar (sempre). */
    val requireConfirmation: Boolean = false,
    /** Exige biometria/credencial do aparelho antes de executar. */
    val requireBiometric: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val lastRunAt: Long? = null,
    val lastStatus: ExecutionStatus? = null,
    val lastMessage: String? = null,
) {
    fun toDef() = AutomationDef(id, name, flow, timeoutMinutes.coerceAtLeast(1) * 60_000L, precondition)
}

enum class TriggerType(val label: String) {
    NFC_TAG("Leitura de tag NFC"),
    SCHEDULE("Horário programado"),
    TIMER_END("Término de temporizador"),
    AUTOMATION_END("Término de outra automação"),
    SHORTCUT("Atalho na tela inicial"),
}

/** Gatilho associado a uma automação. Execução manual está sempre disponível. */
@Serializable
@Entity(tableName = "triggers", indices = [Index("automationId"), Index("tagId")])
data class TriggerEntity(
    @PrimaryKey val id: String,
    val automationId: String,
    val type: TriggerType,
    val enabled: Boolean = true,
    val tagId: String? = null,
    /** Configuração específica: horário "HH:mm", dias "1,2,3", automação de origem etc. */
    val config: Map<String, String> = emptyMap(),
    val sortOrder: Int = 0,
)

@Entity(tableName = "executions", indices = [Index("automationId"), Index("startedAt")])
data class ExecutionEntity(
    @PrimaryKey val id: String,
    val automationId: String,
    val automationName: String,
    val triggerType: String,
    val triggerLabel: String,
    val tagId: String? = null,
    val startedAt: Long,
    val endedAt: Long? = null,
    val status: ExecutionStatus,
    val message: String = "",
)

@Entity(tableName = "execution_logs", indices = [Index("executionId")])
data class ExecutionLogEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val executionId: String,
    val ts: Long,
    val kind: LogKind,
    val message: String,
    val stepId: String? = null,
)

@Entity(tableName = "variables")
data class VariableEntity(
    @PrimaryKey val name: String,
    val value: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

enum class CredentialType(val label: String) {
    BEARER("Bearer Token"),
    API_KEY("API Key"),
    BASIC("Basic Authentication"),
    OAUTH_TOKEN("Token OAuth 2.0 (obtido externamente)"),
}

/** Credencial: o valor fica criptografado com chave do Android Keystore e nunca é exportado. */
@Entity(tableName = "credentials")
data class CredentialEntity(
    /** Identificador legível usado nas automações, ex.: "oficina-api". */
    @PrimaryKey val id: String,
    val label: String,
    val type: CredentialType,
    /** Para API Key: nome do cabeçalho ou parâmetro. */
    val keyName: String = "X-API-Key",
    /** Para API Key: "header" ou "query". */
    val placement: String = "header",
    /** Para Basic: usuário (não secreto). */
    val username: String = "",
    val encryptedValue: String,
    /** Hosts permitidos (separados por vírgula). Vazio = qualquer host HTTPS. */
    val allowedHosts: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val color: Long = 0xFF64748B,
    val sortOrder: Int = 0,
)

@Serializable
data class WebRoute(val id: String, val name: String, val path: String, val params: String = "")

@Serializable
data class WebCommandParam(val key: String, val label: String, val default: String = "", val type: String = "text")

@Serializable
data class WebCommand(
    val id: String,
    val name: String,
    val description: String = "",
    val method: String = "POST",
    /** Caminho relativo à URL da API ou URL completa. */
    val endpoint: String,
    val params: List<WebCommandParam> = emptyList(),
    /** Corpo JSON opcional (modelo). Vazio = corpo gerado a partir dos parâmetros. */
    val bodyTemplate: String = "",
    val credentialId: String? = null,
    val requireConfirmation: Boolean = false,
    val successMessage: String = "",
    val errorMessage: String = "",
    /** Campos da resposta a extrair: linhas "variavel=caminho.json". */
    val responseFields: String = "",
)

enum class WebOpenMode(val label: String) {
    PREFER_PWA("Preferir app instalado (PWA), senão navegador"),
    BROWSER("Navegador padrão"),
    CUSTOM_TAB("Escolher app a cada vez"),
}

/** Aplicativo web do usuário (GitHub Pages, PWA etc.). */
@Serializable
@Entity(tableName = "webapps")
data class WebAppEntity(
    @PrimaryKey val id: String,
    val name: String,
    val baseUrl: String,
    /** URL base da API (Cloudflare Worker etc.). Vazio = igual à baseUrl. */
    val apiBaseUrl: String = "",
    val icon: String = "🌐",
    val color: Long = 0xFF0EA5E9,
    val openMode: WebOpenMode = WebOpenMode.PREFER_PWA,
    val routes: List<WebRoute> = emptyList(),
    val commands: List<WebCommand> = emptyList(),
    val defaultCredentialId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

enum class TimerKind(val label: String) { TIMER("Temporizador"), STOPWATCH("Cronômetro"), POMODORO("Pomodoro"), REMINDER("Lembrete") }
enum class TimerState { RUNNING, PAUSED, FINISHED, CANCELLED }

@Entity(tableName = "timers")
data class TimerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val kind: TimerKind,
    val state: TimerState = TimerState.RUNNING,
    val startedAt: Long,
    /** Fim previsto (temporizador/lembrete/fase do pomodoro). */
    val endsAt: Long? = null,
    val pausedAt: Long? = null,
    /** Tempo acumulado antes da última retomada (cronômetro). */
    val accumulatedMs: Long = 0,
    val durationMs: Long = 0,
    val message: String = "",
    val thenAutomationId: String? = null,
    /** Pomodoro: "focusMin,breakMin,cycles,currentCycle,phase(focus|break)". */
    val pomodoro: String = "",
    val notificationId: Int = 0,
)
