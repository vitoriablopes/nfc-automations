package br.vitoria.nfcautomations.automation.engine

import br.vitoria.nfcautomations.core.model.EscapeMode
import java.net.URLEncoder

/**
 * Interpolação de variáveis com a sintaxe ${nome} ou ${nome|filtro}.
 *
 * Filtros: raw, url, json, header, upper, lower, trim, default:valor.
 * Sem filtro, o valor é escapado conforme o contexto do campo ([EscapeMode]):
 * - URL: valores são codificados como componente de URL, exceto quando a variável
 *   ocupa o início do texto (ex.: ${base}/rota), caso em que é inserida sem alteração.
 * - JSON: escapado como conteúdo de string JSON (aspas, barras e controles).
 * - HEADER: quebras de linha removidas (impede injeção de cabeçalhos).
 * Variáveis inexistentes viram texto vazio e são relatadas em [Result.missing].
 * Use $${'$'}{nome} para escrever o texto literal ${nome}.
 */
object Interpolator {
    private val pattern = Regex("""\$\$\{|\$\{([A-Za-z_][A-Za-z0-9_.\-]*)(\|[^}]*)?\}""")

    data class Result(val text: String, val missing: List<String>)

    fun interpolate(template: String, mode: EscapeMode, lookup: (String) -> String?): Result {
        if (!template.contains("\${")) return Result(template, emptyList())
        val missing = mutableListOf<String>()
        val sb = StringBuilder()
        var last = 0
        for (m in pattern.findAll(template)) {
            sb.append(template, last, m.range.first)
            last = m.range.last + 1
            if (m.value == "\$\${") {
                sb.append("\${")
                continue
            }
            val name = m.groupValues[1]
            val filterSpec = m.groupValues[2].removePrefix("|")
            val filters = if (filterSpec.isEmpty()) emptyList() else filterSpec.split('|').map { it.trim() }
            var value = lookup(name)
            val defaultFilter = filters.firstOrNull { it.startsWith("default:") }
            if (value == null) {
                if (defaultFilter != null) value = defaultFilter.removePrefix("default:")
                else {
                    missing += name
                    value = ""
                }
            }
            var explicitEscape: EscapeMode? = null
            for (f in filters) {
                when (f) {
                    "upper" -> value = value!!.uppercase()
                    "lower" -> value = value!!.lowercase()
                    "trim" -> value = value!!.trim()
                    "raw" -> explicitEscape = EscapeMode.NONE
                    "url" -> explicitEscape = EscapeMode.URL
                    "json" -> explicitEscape = EscapeMode.JSON
                    "header" -> explicitEscape = EscapeMode.HEADER
                }
            }
            val effective = explicitEscape ?: if (mode == EscapeMode.URL && m.range.first == 0) EscapeMode.NONE else mode
            sb.append(escape(value!!, effective))
        }
        sb.append(template, last, template.length)
        return Result(sb.toString(), missing)
    }

    fun escape(value: String, mode: EscapeMode): String = when (mode) {
        EscapeMode.NONE, EscapeMode.PLAIN -> value
        EscapeMode.URL -> URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        EscapeMode.JSON -> jsonEscape(value)
        EscapeMode.HEADER -> value.replace("\r", "").replace("\n", " ")
    }

    fun jsonEscape(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
            }
        }
        return sb.toString()
    }

    /** Nomes de variáveis referenciados num texto (para validação no editor). */
    fun referencedNames(template: String): List<String> =
        pattern.findAll(template).mapNotNull { m -> m.groupValues[1].takeIf { it.isNotEmpty() } }.toList()
}
