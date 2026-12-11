package br.vitoria.nfcautomations.core.model

/**
 * Definição (metadados) de um tipo de ação. É separada da implementação ([ActionExecutor]):
 * o editor conhece apenas definições; o motor conhece executores.
 */
data class ActionDefinition(
    val type: String,
    val name: String,
    val category: ActionCategory,
    val description: String,
    val icon: String,
    val params: List<ParamSpec> = emptyList(),
    val permissions: List<String> = emptyList(),
    /** Restrições conhecidas mostradas ao usuário. */
    val restrictions: List<String> = emptyList(),
    /** Saídas produzidas (ex.: "status", "body") — aparecem no seletor de variáveis. */
    val outputs: List<String> = emptyList(),
    /** Possíveis erros documentados. */
    val errors: List<String> = emptyList(),
    /** Recurso disputado: ações do mesmo grupo nunca rodam em paralelo. */
    val resourceGroup: String? = null,
    /** É seguro repetir automaticamente? (ações que alteram dados externos não são). */
    val retrySafe: Boolean = true,
    /** Ação potencialmente irreversível/sensível: pede confirmação por padrão. */
    val sensitive: Boolean = false,
    val docs: String = "",
    val integration: String = "android",
    /** Tempo limite padrão (ms). 0 = sem limite (ações que esperam o usuário). null = padrão do motor. */
    val timeoutMs: Long? = null,
) {
    fun withDefaults(values: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (p in params) {
            val v = values[p.key]
            if (v != null) out[p.key] = v else if (p.default != null) out[p.key] = p.default
        }
        for ((k, v) in values) if (k !in out) out[k] = v
        return out
    }

    fun validate(params: Map<String, String>): List<String> {
        val errs = mutableListOf<String>()
        val all = withDefaults(params)
        for (p in this.params) {
            if (!p.isVisible(all)) continue
            val v = all[p.key]
            if (p.required && v.isNullOrBlank()) {
                errs += "${p.label}: obrigatório"
                continue
            }
            if (v.isNullOrBlank() || v.contains("\${")) continue
            when (p.type) {
                ParamType.NUMBER -> if (v.toDoubleOrNull() == null) errs += "${p.label}: número inválido"
                ParamType.INTEGER -> {
                    val n = v.toLongOrNull()
                    if (n == null) errs += "${p.label}: número inteiro inválido"
                    else {
                        if (p.min != null && n < p.min) errs += "${p.label}: mínimo ${p.min}"
                        if (p.max != null && n > p.max) errs += "${p.label}: máximo ${p.max}"
                    }
                }
                ParamType.TIME -> if (!Regex("^([01]?\\d|2[0-3]):[0-5]\\d$").matches(v)) errs += "${p.label}: use HH:mm"
                ParamType.CHOICE -> if (p.options.isNotEmpty() && p.options.none { it.value == v }) errs += "${p.label}: opção inválida"
                else -> Unit
            }
        }
        return errs
    }
}

enum class ActionCategory(val label: String) {
    APPS("Aplicativos"),
    WEBAPPS("Apps web"),
    AUDIO("Áudio e mídia"),
    SPOTIFY("Spotify"),
    SYSTEM("Android"),
    TIME("Tempo e produtividade"),
    NOTIFY("Notificações e interação"),
    DATA("Dados e variáveis"),
    HTTP("HTTP e APIs"),
}

enum class ParamType {
    TEXT, MULTILINE, NUMBER, INTEGER, BOOLEAN, CHOICE, TIME, DURATION_SECONDS,
    URL, APP_PACKAGE, AUTOMATION, CREDENTIAL, WEBAPP, WEBAPP_ROUTE, WEBAPP_COMMAND,
    KEY_VALUE_LINES, VARIABLE_NAME, SPOTIFY_URI, INTENT_URI, PERCENT, FILE, WEEKDAYS,
}

/** Como interpolar variáveis dentro do valor deste parâmetro. */
enum class EscapeMode { PLAIN, URL, JSON, HEADER, NONE }

data class ChoiceOption(val value: String, val label: String)

data class ParamSpec(
    val key: String,
    val label: String,
    val type: ParamType = ParamType.TEXT,
    val required: Boolean = false,
    val default: String? = null,
    val help: String? = null,
    val options: List<ChoiceOption> = emptyList(),
    /** Mostrado apenas em "Configurações avançadas". */
    val advanced: Boolean = false,
    /** Mostrar somente quando outro parâmetro tiver um dos valores indicados. */
    val visibleWhenKey: String? = null,
    val visibleWhenValues: Set<String> = emptySet(),
    val escape: EscapeMode = EscapeMode.PLAIN,
    val min: Long? = null,
    val max: Long? = null,
    val placeholder: String? = null,
) {
    fun isVisible(values: Map<String, String>): Boolean {
        val k = visibleWhenKey ?: return true
        return (values[k] ?: "") in visibleWhenValues
    }
}

fun choices(vararg pairs: Pair<String, String>) = pairs.map { ChoiceOption(it.first, it.second) }
