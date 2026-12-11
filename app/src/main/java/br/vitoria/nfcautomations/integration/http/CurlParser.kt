package br.vitoria.nfcautomations.integration.http

/** Converte comandos cURL simples em uma configuração de requisição (sem executar nada). */
object CurlParser {
    data class Result(
        val method: String,
        val url: String,
        val headers: List<Pair<String, String>>,
        val body: String,
        val basicUser: String? = null,
        val warnings: List<String> = emptyList(),
    )

    fun tokenize(cmd: String): List<String> {
        val out = mutableListOf<String>()
        val sb = StringBuilder()
        var quote: Char? = null
        var i = 0
        var has = false
        val s = cmd.replace("\\\r\n", " ").replace("\\\n", " ")
        while (i < s.length) {
            val c = s[i]
            when {
                quote != null -> {
                    if (c == quote) quote = null
                    else if (c == '\\' && quote == '"' && i + 1 < s.length) { i++; sb.append(s[i]) }
                    else sb.append(c)
                }
                c == '\'' || c == '"' -> { quote = c; has = true }
                c.isWhitespace() -> { if (sb.isNotEmpty() || has) { out += sb.toString(); sb.clear(); has = false } }
                c == '\\' && i + 1 < s.length -> { i++; sb.append(s[i]) }
                else -> sb.append(c)
            }
            i++
        }
        if (sb.isNotEmpty() || has) out += sb.toString()
        return out
    }

    fun parse(cmd: String): Result {
        val t = tokenize(cmd.trim())
        require(t.isNotEmpty() && t[0] == "curl") { "O comando deve começar com curl" }
        var method: String? = null
        var url = ""
        val headers = mutableListOf<Pair<String, String>>()
        val data = mutableListOf<String>()
        var user: String? = null
        val warnings = mutableListOf<String>()
        var i = 1
        while (i < t.size) {
            val a = t[i]
            fun next(): String = t.getOrNull(++i) ?: ""
            when {
                a == "-X" || a == "--request" -> method = next().uppercase()
                a == "-H" || a == "--header" -> {
                    val h = next()
                    val idx = h.indexOf(':')
                    if (idx > 0) headers += h.substring(0, idx).trim() to h.substring(idx + 1).trim()
                }
                a == "-d" || a == "--data" || a == "--data-raw" || a == "--data-binary" || a == "--data-ascii" -> data += next()
                a == "--json" -> { data += next(); headers += "Content-Type" to "application/json"; headers += "Accept" to "application/json" }
                a == "-u" || a == "--user" -> user = next()
                a == "-I" || a == "--head" -> method = "HEAD"
                a == "-k" || a == "--insecure" -> warnings += "--insecure ignorado: a validação TLS nunca é desativada"
                a == "--url" -> url = next()
                a.startsWith("-") -> { if (a in setOf("-o", "--output", "-A", "--user-agent", "-e", "--referer", "-b", "--cookie", "--connect-timeout", "-m", "--max-time")) next() }
                url.isEmpty() -> url = a
            }
            i++
        }
        if (url.isEmpty()) throw IllegalArgumentException("URL não encontrada no comando")
        val body = data.joinToString("&")
        return Result(method ?: if (body.isNotEmpty()) "POST" else "GET", url, headers, body, user, warnings)
    }

    /** Gera um comando cURL equivalente (sem segredos: credenciais aparecem como referência). */
    fun toCurl(method: String, url: String, headers: List<Pair<String, String>>, body: String): String = buildString {
        append("curl -X ").append(method).append(" '").append(url.replace("'", "'\\''")).append('\'')
        for ((k, v) in headers) append(" \\\n  -H '").append("$k: $v".replace("'", "'\\''")).append('\'')
        if (body.isNotEmpty()) append(" \\\n  --data-raw '").append(body.replace("'", "'\\''")).append('\'')
    }
}
