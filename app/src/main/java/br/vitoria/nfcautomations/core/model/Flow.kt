package br.vitoria.nfcautomations.core.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Fluxo de uma automação. É uma árvore de blocos (como nos Atalhos da Apple):
 * cada bloco é uma ação ou uma estrutura de controle que contém outros blocos.
 *
 * O mesmo modelo é usado pelo modo simples (cartões verticais, com indentação)
 * e pelo motor de execução. A versão do esquema fica em [schemaVersion].
 */
@Serializable
data class Flow(
    val steps: List<Step> = emptyList(),
    val schemaVersion: Int = CURRENT_SCHEMA,
) {
    companion object {
        const val CURRENT_SCHEMA = 1
    }
}

fun newId(): String = UUID.randomUUID().toString()

/** O discriminador "block" evita conflito com o campo "type" das ações. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("block")
sealed class Step {
    abstract val id: String
    abstract val enabled: Boolean
    abstract val label: String?
}

/** Uma ação do catálogo (ex.: "audio.set_volume") com parâmetros em texto (aceitam ${variáveis}). */
@Serializable
@SerialName("action")
data class ActionStep(
    override val id: String = newId(),
    override val enabled: Boolean = true,
    override val label: String? = null,
    val type: String,
    val params: Map<String, String> = emptyMap(),
    val onError: ErrorPolicy = ErrorPolicy(),
    val timeoutMs: Long? = null,
    /** Pede confirmação explícita do usuário antes de executar esta ação. */
    val requireConfirmation: Boolean = false,
    /** Nome da variável local que recebe o resultado principal (e "<nome>.<campo>"). */
    val outputVar: String? = null,
) : Step()

@Serializable
data class ConditionalBranch(
    val condition: Condition,
    val steps: List<Step> = emptyList(),
)

/** SE / SENÃO SE / SENÃO. O primeiro ramo é o SE; os demais, SENÃO SE. */
@Serializable
@SerialName("if")
data class IfStep(
    override val id: String = newId(),
    override val enabled: Boolean = true,
    override val label: String? = null,
    val branches: List<ConditionalBranch>,
    val elseSteps: List<Step> = emptyList(),
) : Step()

@Serializable
enum class RepeatMode { COUNT, WHILE }

@Serializable
@SerialName("repeat")
data class RepeatStep(
    override val id: String = newId(),
    override val enabled: Boolean = true,
    override val label: String? = null,
    val mode: RepeatMode = RepeatMode.COUNT,
    /** Quantidade de repetições (aceita variável) quando [mode] = COUNT. */
    val count: String = "3",
    val condition: Condition? = null,
    /** Limite de segurança contra loops infinitos (também limitado pelas configurações globais). */
    val maxIterations: Int = 100,
    val steps: List<Step> = emptyList(),
) : Step()

@Serializable
enum class WaitMode { DURATION, UNTIL_TIME, UNTIL_CONDITION }

@Serializable
@SerialName("wait")
data class WaitStep(
    override val id: String = newId(),
    override val enabled: Boolean = true,
    override val label: String? = null,
    val mode: WaitMode = WaitMode.DURATION,
    /** Duração em segundos (aceita variável). */
    val seconds: String = "5",
    /** Horário "HH:mm" para UNTIL_TIME. */
    val time: String = "08:00",
    val condition: Condition? = null,
    /** Tempo máximo de espera por condição, em segundos. */
    val timeoutSeconds: Long = 600,
    val pollSeconds: Long = 5,
) : Step()

@Serializable
enum class StopStatus { SUCCESS, FAILURE }

@Serializable
@SerialName("stop")
data class StopStep(
    override val id: String = newId(),
    override val enabled: Boolean = true,
    override val label: String? = null,
    val status: StopStatus = StopStatus.SUCCESS,
    val message: String = "",
) : Step()

@Serializable
@SerialName("parallel")
data class ParallelStep(
    override val id: String = newId(),
    override val enabled: Boolean = true,
    override val label: String? = null,
    val branches: List<List<Step>> = listOf(emptyList(), emptyList()),
) : Step()

@Serializable
@SerialName("sub")
data class SubAutomationStep(
    override val id: String = newId(),
    override val enabled: Boolean = true,
    override val label: String? = null,
    val automationId: String = "",
    val waitForCompletion: Boolean = true,
) : Step()

@Serializable
enum class ErrorMode { STOP, CONTINUE, RETRY, FALLBACK, RECOVERY_AUTOMATION, ASK_USER }

@Serializable
data class ErrorPolicy(
    val mode: ErrorMode = ErrorMode.STOP,
    val retries: Int = 2,
    val retryDelayMs: Long = 1500,
    val fallbackSteps: List<Step> = emptyList(),
    val recoveryAutomationId: String? = null,
)

/**
 * Condição genérica. [type] identifica o avaliador; [params] são textos (aceitam variáveis);
 * [children] é usado por "and", "or" e "not".
 */
@Serializable
data class Condition(
    val type: String,
    val params: Map<String, String> = emptyMap(),
    val children: List<Condition> = emptyList(),
)

fun Step.withEnabled(value: Boolean): Step = when (this) {
    is ActionStep -> copy(enabled = value)
    is IfStep -> copy(enabled = value)
    is RepeatStep -> copy(enabled = value)
    is WaitStep -> copy(enabled = value)
    is StopStep -> copy(enabled = value)
    is ParallelStep -> copy(enabled = value)
    is SubAutomationStep -> copy(enabled = value)
}

/** Cópia profunda com novos identificadores (para duplicar blocos). */
fun Step.deepCopyWithNewIds(): Step = when (this) {
    is ActionStep -> copy(id = newId(), onError = onError.copy(fallbackSteps = onError.fallbackSteps.map { it.deepCopyWithNewIds() }))
    is IfStep -> copy(
        id = newId(),
        branches = branches.map { b -> b.copy(steps = b.steps.map { it.deepCopyWithNewIds() }) },
        elseSteps = elseSteps.map { it.deepCopyWithNewIds() },
    )
    is RepeatStep -> copy(id = newId(), steps = steps.map { it.deepCopyWithNewIds() })
    is WaitStep -> copy(id = newId())
    is StopStep -> copy(id = newId())
    is ParallelStep -> copy(id = newId(), branches = branches.map { br -> br.map { it.deepCopyWithNewIds() } })
    is SubAutomationStep -> copy(id = newId())
}

/** Conta ações (recursivamente), usado nos cartões da lista de automações. */
fun List<Step>.countActions(): Int = sumOf { s ->
    when (s) {
        is ActionStep -> 1
        is IfStep -> s.branches.sumOf { it.steps.countActions() } + s.elseSteps.countActions()
        is RepeatStep -> s.steps.countActions()
        is ParallelStep -> s.branches.sumOf { it.countActions() }
        else -> 0
    }
}

/** Lista todos os tipos de ação usados (para revisar permissões e destinos externos). */
fun List<Step>.allActionSteps(): List<ActionStep> = flatMap { s ->
    when (s) {
        is ActionStep -> listOf(s) + s.onError.fallbackSteps.allActionSteps()
        is IfStep -> s.branches.flatMap { it.steps.allActionSteps() } + s.elseSteps.allActionSteps()
        is RepeatStep -> s.steps.allActionSteps()
        is ParallelStep -> s.branches.flatMap { it.allActionSteps() }
        else -> emptyList()
    }
}

/** Subautomações referenciadas (para detectar ciclos). */
fun List<Step>.referencedAutomations(): Set<String> = flatMap { s ->
    when (s) {
        is SubAutomationStep -> listOf(s.automationId)
        is ActionStep -> s.onError.fallbackSteps.referencedAutomations().toList() + listOfNotNull(s.onError.recoveryAutomationId)
        is IfStep -> s.branches.flatMap { it.steps.referencedAutomations() } + s.elseSteps.referencedAutomations()
        is RepeatStep -> s.steps.referencedAutomations().toList()
        is ParallelStep -> s.branches.flatMap { it.referencedAutomations() }
        else -> emptyList()
    }
}.toSet()

/** O fluxo é puramente linear (só ações e esperas simples)? Usado na conversão simples ↔ avançado. */
fun List<Step>.isLinear(): Boolean = all { it is ActionStep || it is WaitStep || it is StopStep }
