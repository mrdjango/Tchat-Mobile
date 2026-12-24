package com.garfiec.librechat.core.data.tchat

import com.garfiec.librechat.core.brand.TchatBrand
import com.garfiec.librechat.core.network.client.LibreChatHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.cookies.HttpCookies
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLBuilder
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val API = "${TchatBrand.ACCOUNT_URL}/api/auth/"

/**
 * One person's TensorGrid session while they sign in. It lives in memory only, and has an HTTP client
 * of its own so its cookies never mix with the Tchat server's tokens. [close] forgets it.
 */
class TensorGridAccountClient(engineFactory: HttpClientEngineFactory<*>, private val json: Json) {
    private var accessToken = ""
    private val renewal = Mutex()

    private val client = HttpClient(engineFactory) {
        install(HttpCookies)
        install(ContentNegotiation) { json(json) }
        install(HttpTimeout) {
            requestTimeoutMillis = 30_000
            connectTimeoutMillis = 10_000
        }
        defaultRequest {
            headers.append(HttpHeaders.UserAgent, LibreChatHttpClient.BROWSER_USER_AGENT)
            contentType(ContentType.Application.Json)
        }
    }

    suspend fun login(email: String, password: String) =
        startSession("login/", mapOf("email" to email, "password" to password))

    /** [locale] is the language of the emails; null leaves TensorGrid's default. */
    suspend fun register(name: String, email: String, password: String, locale: String?) = startSession(
        "register/",
        buildMap {
            put("name", name)
            put("email", email)
            put("password", password)
            locale?.let { put("preferred_locale", it) }
        },
    )

    /** The page for the system browser; it answers at [redirectUri]. */
    fun googleUrl(redirectUri: String, state: String, challenge: String): String = URLBuilder(API + "google/app/").apply {
        parameters.append("redirect_uri", redirectUri)
        parameters.append("state", state)
        parameters.append("code_challenge", challenge)
    }.buildString()

    suspend fun googleSession(code: String, verifier: String) =
        startSession("google/app/session/", mapOf("code" to code, "code_verifier" to verifier))

    suspend fun sendEmailCode() {
        authorized("email-verification/request/", emptyMap())
    }

    suspend fun confirmEmailCode(code: String) {
        authorized("email-verification/code/", mapOf("code" to code))
    }

    suspend fun requestPasswordReset(email: String) {
        post("password-reset/", mapOf("email" to email)).orRefuse()
    }

    /** Verify the email first, or a code for Tchat. A new wallet takes its currency from [timezone]. */
    suspend fun nextStep(timezone: String): TensorGridStep = authorized("tchat/", mapOf("timezone" to timezone)).body()

    fun close() = client.close()

    private suspend fun startSession(path: String, body: Map<String, String>) {
        accessToken = post(path, body).orRefuse().body<SessionBody>().accessToken
    }

    /** The access token lasts minutes and the emailed code may take longer, so one 401 renews it. */
    private suspend fun authorized(path: String, body: Map<String, String>): HttpResponse {
        val used = accessToken
        val first = post(path, body, used)
        if (first.status != HttpStatusCode.Unauthorized) return first.orRefuse()
        renewal.withLock {
            // Each refresh cookie works once: finish even if the screen moves on, and never renew twice.
            if (accessToken == used) withContext(NonCancellable) { startSession("token/refresh/", emptyMap()) }
        }
        return post(path, body, accessToken).orRefuse()
    }

    private suspend fun post(path: String, body: Map<String, String>, bearer: String? = null): HttpResponse =
        client.post(API + path) {
            bearer?.let { bearerAuth(it) }
            setBody(body)
        }

    private suspend fun HttpResponse.orRefuse(): HttpResponse {
        if (status.isSuccess()) return this
        val error = runCatching { json.decodeFromString<ErrorBody>(bodyAsText()) }.getOrNull()
        val field = error?.validation?.firstOrNull()
        throw TensorGridRefusal(status.value, error?.code ?: field?.code, field?.field)
    }

    @Serializable
    private class SessionBody(@SerialName("access_token") val accessToken: String)

    @Serializable
    private class ErrorBody(val code: String? = null, val validation: List<FieldError> = emptyList())

    @Serializable
    private class FieldError(val field: String = "", val code: String? = null)
}

@Serializable
data class TensorGridStep(
    val step: String,
    val email: String? = null,
    val code: String? = null,
) {
    override fun toString(): String = "TensorGridStep($step)"
}

/** TensorGrid said no. [code] is its error code and [field] the form field it is about, when given. */
class TensorGridRefusal(val status: Int, val code: String?, val field: String?) :
    Exception("TensorGrid refused the request ($status ${code.orEmpty()})")
