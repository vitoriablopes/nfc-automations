package br.vitoria.nfcautomations.integration.http

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

enum class BodyType(val label: String) { NONE("Sem corpo"), JSON("JSON"), TEXT("Texto"), FORM("Form URL Encoded"), MULTIPART("Multipart") }

/** Autenticação já resolvida (segredo descriptografado apenas em memória). */
sealed class HttpAuth {
    data object None : HttpAuth()
    data class Bearer(val token: String) : HttpAuth()
    data class ApiKey(val name: String, val value: String, val inQuery: Boolean) : HttpAuth()
    data class Basic(val user: String, val password: String) : HttpAuth()
}

data class HttpRequestSpec(
    val method: String = "GET",
    val url: String,
    val query: List<Pair<String, String>> = emptyList(),
    val headers: List<Pair<String, String>> = emptyList(),
    val bodyType: BodyType = BodyType.NONE,
    val body: String = "",
    /** Para FORM/MULTIPART: pares chave/valor. */
    val formFields: List<Pair<String, String>> = emptyList(),
    val contentType: String? = null,
    val auth: HttpAuth = HttpAuth.None,
    val timeoutSeconds: Long = 20,
    val retries: Int = 0,
    val retryDelayMs: Long = 1000,
    /** Status que provocam nova tentativa (ex.: 429, 502, 503, 504). Falhas de rede sempre podem. */
    val retryOnStatus: Set<Int> = setOf(429, 502, 503, 504),
    /** Permite repetir métodos que alteram dados (POST/PATCH). Exige confirmação explícita no editor. */
    val allowUnsafeRetry: Boolean = false,
    /** Cabeçalho Idempotency-Key (reutilizado entre as tentativas). */
    val idempotencyKey: String? = null,
    val allowHttp: Boolean = false,
    val maxBodyChars: Int = 200_000,
)

data class HttpResult(
    val status: Int,
    val statusMessage: String,
    val headers: Map<String, String>,
    val body: String,
    val durationMs: Long,
    val attempts: Int,
    val error: String? = null,
) {
    val isSuccess get() = error == null && status in 200..299
}

class HttpEngine(private val base: OkHttpClient = OkHttpClient()) {

    fun isIdempotent(method: String) = method.uppercase() in setOf("GET", "HEAD", "PUT", "DELETE", "OPTIONS")

    fun buildRequest(spec: HttpRequestSpec): Request {
        val parsed = spec.url.trim().toHttpUrlOrNull() ?: throw IllegalArgumentException("URL inválida: ${spec.url}")
        if (parsed.scheme == "http" && !spec.allowHttp) {
            throw IllegalArgumentException("HTTP sem criptografia bloqueado. Use HTTPS ou habilite \"Permitir HTTP\" na requisição.")
        }
        val urlB = parsed.newBuilder()
        spec.query.forEach { (k, v) -> urlB.addQueryParameter(k, v) }
        if (spec.auth is HttpAuth.ApiKey && spec.auth.inQuery) urlB.addQueryParameter(spec.auth.name, spec.auth.value)

        val hb = Headers.Builder()
        spec.headers.forEach { (k, v) ->
            if (k.isNotBlank()) hb.add(k.trim(), v.replace("\r", "").replace("\n", " "))
        }
        when (val a = spec.auth) {
            is HttpAuth.Bearer -> hb.set("Authorization", "Bearer ${a.token}")
            is HttpAuth.Basic -> hb.set("Authorization", okhttp3.Credentials.basic(a.user, a.password))
            is HttpAuth.ApiKey -> if (!a.inQuery) hb.set(a.name, a.value)
            HttpAuth.None -> Unit
        }
        spec.idempotencyKey?.let { hb.set("Idempotency-Key", it) }

        val method = spec.method.uppercase()
        val body: RequestBody? = when {
            method == "GET" || method == "HEAD" -> null
            else -> when (spec.bodyType) {
                BodyType.NONE -> if (method == "DELETE") null else ByteArray(0).toRequestBody(null)
                BodyType.JSON -> spec.body.toRequestBody((spec.contentType ?: "application/json; charset=utf-8").toMediaTypeOrNull())
                BodyType.TEXT -> spec.body.toRequestBody((spec.contentType ?: "text/plain; charset=utf-8").toMediaTypeOrNull())
                BodyType.FORM -> FormBody.Builder().apply { spec.formFields.forEach { (k, v) -> add(k, v) } }.build()
                BodyType.MULTIPART -> MultipartBody.Builder().setType(MultipartBody.FORM)
                    .apply { spec.formFields.forEach { (k, v) -> addFormDataPart(k, v) } }.build()
            }
        }
        return Request.Builder().url(urlB.build()).headers(hb.build()).method(method, body).build()
    }

    suspend fun execute(spec: HttpRequestSpec): HttpResult = withContext(Dispatchers.IO) {
        val request = try { buildRequest(spec) } catch (e: Exception) {
            return@withContext HttpResult(0, "", emptyMap(), "", 0, 0, e.message ?: "Requisição inválida")
        }
        val client = base.newBuilder()
            .callTimeout(spec.timeoutSeconds.coerceIn(1, 300), TimeUnit.SECONDS)
            .connectTimeout(spec.timeoutSeconds.coerceIn(1, 60), TimeUnit.SECONDS)
            .readTimeout(spec.timeoutSeconds.coerceIn(1, 300), TimeUnit.SECONDS)
            .build()
        val canRetry = isIdempotent(spec.method) || spec.allowUnsafeRetry
        val maxAttempts = if (canRetry) 1 + spec.retries.coerceIn(0, 5) else 1
        var attempt = 0
        var last: HttpResult
        val start = System.currentTimeMillis()
        while (true) {
            attempt++
            last = try {
                client.newCall(request).await().use { resp -> toResult(resp, spec, start, attempt) }
            } catch (e: IOException) {
                HttpResult(0, "", emptyMap(), "", System.currentTimeMillis() - start, attempt, "Falha de rede: ${e.message ?: e::class.java.simpleName}")
            }
            val retryable = last.error != null || last.status in spec.retryOnStatus
            if (!retryable || attempt >= maxAttempts) break
            delay(spec.retryDelayMs.coerceIn(0, 30_000) * attempt)
        }
        last
    }

    private fun toResult(resp: Response, spec: HttpRequestSpec, start: Long, attempt: Int): HttpResult {
        val text = resp.body?.let { b ->
            val src = b.source()
            src.request(spec.maxBodyChars.toLong() * 4)
            val s = src.buffer.clone().readUtf8()
            if (s.length > spec.maxBodyChars) s.take(spec.maxBodyChars) + "\n…(resposta truncada)" else s
        } ?: ""
        val headers = resp.headers.names().associateWith { resp.headers[it] ?: "" }
        return HttpResult(resp.code, resp.message, headers, text, System.currentTimeMillis() - start, attempt)
    }

    companion object {
        fun newIdempotencyKey() = UUID.randomUUID().toString()
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) { cont.resume(response) { response.close() } }
        override fun onFailure(call: Call, e: IOException) { cont.resumeWithException(e) }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}
