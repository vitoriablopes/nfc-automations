package br.vitoria.nfcautomations.core.security

import java.util.Collections

/**
 * Remove segredos de textos de log e de exportações de histórico.
 * - valores de credenciais já resolvidos nesta sessão (registrados via [registerSecret]);
 * - cabeçalhos de autenticação, tokens Bearer e parâmetros comuns de chave na URL;
 * - JWTs e campos "password"/"token"/"secret" em JSON.
 */
object Redactor {
    private val secrets = Collections.synchronizedSet(mutableSetOf<String>())

    fun registerSecret(value: String) {
        if (value.length >= 4) secrets += value
    }

    private val patterns = listOf(
        Regex("(?i)(authorization|proxy-authorization|x-api-key|api-key|cookie|set-cookie)\\s*[:=]\\s*[^\\n\\r,;]+") to "$1: ***",
        Regex("(?i)bearer\\s+[A-Za-z0-9._~+/=-]+") to "Bearer ***",
        Regex("(?i)basic\\s+[A-Za-z0-9+/=]{8,}") to "Basic ***",
        Regex("(?i)([?&](?:api_?key|key|token|access_token|auth|secret|password|signature|sig)=)[^&\\s#]+") to "$1***",
        Regex("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}") to "***jwt***",
        Regex("(?i)(\"(?:password|senha|token|access_token|refresh_token|secret|client_secret|api_key|apikey|pin)\"\\s*:\\s*)\"[^\"]*\"") to "$1\"***\"",
    )

    fun redact(text: String): String {
        var out = text
        val snapshot = synchronized(secrets) { secrets.toList() }
        for (s in snapshot.sortedByDescending { it.length }) out = out.replace(s, "***")
        for ((re, rep) in patterns) out = re.replace(out, rep)
        return out
    }
}
