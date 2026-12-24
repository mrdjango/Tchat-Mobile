package com.garfiec.librechat.core.data.tchat

import com.garfiec.librechat.core.common.result.Result
import com.garfiec.librechat.core.data.gate.LoopbackReceiver
import com.garfiec.librechat.core.data.gate.LoopbackReceiverFactory
import com.garfiec.librechat.core.data.gate.SystemAuthBrowser
import com.garfiec.librechat.core.data.repository.AuthRepository
import com.garfiec.librechat.core.model.User
import com.garfiec.librechat.core.model.tchat.TchatSignInProblem
import com.google.common.truth.Truth.assertThat
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TchatSignInTest {
    private class Reply(val status: Int, val body: String, val cookie: String? = null)

    /** One line per request: path, bearer, refresh cookie, body. */
    private val requests = mutableListOf<String>()
    private val replies = mutableMapOf<String, ArrayDeque<Reply>>()
    private var beforeReply: suspend (String) -> Unit = {}
    private val authRepository = mockk<AuthRepository> {
        coEvery { loginWithTchatCode(any()) } returns Result.Success(User(email = "a@b.co"))
    }

    private val receiver = object : LoopbackReceiver {
        val callback = CompletableDeferred<Map<String, String>>()
        override fun start(): Int = 50123
        override suspend fun awaitCallback(page: String): Map<String, String> = callback.await()
        override fun close() = Unit
    }

    /** Google's page: answers with the parameters made from the sign-in URL; null closes the browser. */
    private var googleAnswer: (Url) -> Map<String, String>? = { null }
    private val browser = object : SystemAuthBrowser {
        private val gone = CompletableDeferred<Unit>()
        override suspend fun open(url: String) {
            googleAnswer(Url(url))?.let { receiver.callback.complete(it) } ?: gone.complete(Unit)
            gone.await()
        }

        override fun close() {
            gone.complete(Unit)
        }
    }

    private val engine = object : HttpClientEngineFactory<HttpClientEngineConfig> {
        override fun create(block: HttpClientEngineConfig.() -> Unit): HttpClientEngine = MockEngine { request ->
            assertThat(request.url.host).isEqualTo("tensorgrid.space")
            val path = request.url.encodedPath.removePrefix("/api/auth/")
            val bearer = request.headers[HttpHeaders.Authorization].orEmpty()
            requests += "$path|$bearer|${request.headers[HttpHeaders.Cookie].orEmpty()}|${(request.body as TextContent).text}"
            beforeReply(path)
            val reply = replies.getValue(path).removeFirst()
            val json = HttpHeaders.ContentType to listOf("application/json")
            val headers = reply.cookie
                ?.let { headersOf(json, HttpHeaders.SetCookie to listOf("tensorgrid_refresh=$it; Path=/api/auth/; HttpOnly")) }
                ?: headersOf(json)
            respond(reply.body, HttpStatusCode.fromValue(reply.status), headers)
        }
    }

    private val signIn = TchatSignIn(
        account = TensorGridAccountClient(engine, Json { ignoreUnknownKeys = true }),
        authRepository = authRepository,
        receivers = LoopbackReceiverFactory { receiver },
        browser = browser,
    )

    private fun on(path: String, vararg answers: Reply) {
        replies[path] = ArrayDeque(answers.toList())
    }

    private fun session(token: String) = Reply(200, """{"access_token":"$token","user":{"id":1}}""", cookie = "r-$token")

    @Test
    fun `a password login ends with a code redeemed at Tchat`() = runTest {
        on("login/", session("a1"))
        on("tchat/", Reply(200, """{"step":"done","code":"one-time"}"""))

        assertThat(signIn.login("a@b.co", "secret")).isEqualTo(TchatSignInStep.Done)

        coVerify(exactly = 1) { authRepository.loginWithTchatCode("one-time") }
        assertThat(requests.first()).isEqualTo("""login/|||{"email":"a@b.co","password":"secret"}""")
        assertThat(requests.last()).startsWith("tchat/|Bearer a1|")
    }

    @Test
    fun `a new account verifies its email first`() = runTest {
        on("register/", session("a1"))
        on(
            "tchat/",
            Reply(200, """{"step":"email_verification","email":"a@b.co"}"""),
            Reply(200, """{"step":"done","code":"one-time"}"""),
        )
        on("email-verification/code/", Reply(400, """{"code":"email_code_incorrect","detail":"x"}"""), Reply(204, ""))

        assertThat(signIn.register("A", "a@b.co", "secret-1")).isEqualTo(TchatSignInStep.EmailCode("a@b.co"))
        assertThat(signIn.confirmEmailCode("111111")).isEqualTo(TchatSignInStep.Failed(TchatSignInProblem.CodeIncorrect))
        assertThat(signIn.confirmEmailCode("222222")).isEqualTo(TchatSignInStep.Done)

        assertThat(requests.last()).endsWith("""{"timezone":"${TimeZone.currentSystemDefault().id}"}""")
    }

    @Test
    fun `an expired access token is renewed with the cookie and the request repeated`() = runTest {
        on("login/", session("a1"))
        on(
            "tchat/",
            Reply(200, """{"step":"email_verification","email":"a@b.co"}"""),
            Reply(401, "{}"),
            Reply(200, """{"step":"done","code":"one-time"}"""),
        )
        on("token/refresh/", session("a2"))
        signIn.login("a@b.co", "secret")

        assertThat(signIn.resume()).isEqualTo(TchatSignInStep.Done)

        assertThat(requests.single { it.startsWith("token/refresh/") }).contains("tensorgrid_refresh=r-a1")
        assertThat(requests.last()).startsWith("tchat/|Bearer a2|")
    }

    @Test
    fun `leaving during a renewal keeps the renewed session for the next step`() = runTest {
        on("login/", session("a1"))
        on(
            "tchat/",
            Reply(200, """{"step":"email_verification","email":"a@b.co"}"""),
            Reply(401, "{}"),
            Reply(200, """{"step":"done","code":"one-time"}"""),
        )
        on("email-verification/code/", Reply(401, "{}"), Reply(204, ""))
        on("token/refresh/", session("a2"))
        val renewing = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        beforeReply = { path ->
            if (path == "token/refresh/") {
                renewing.complete(Unit)
                answer.await()
            }
        }
        signIn.login("a@b.co", "secret")

        val resumed = launch { signIn.resume() }
        renewing.await()
        val typed = async { signIn.confirmEmailCode("123456") }
        resumed.cancel()
        runCurrent()
        answer.complete(Unit)

        assertThat(typed.await()).isEqualTo(TchatSignInStep.Done)
        assertThat(requests.count { it.startsWith("token/refresh/") }).isEqualTo(1)
    }

    @Test
    fun `refusals become problems the screen can word`() = runTest {
        on(
            "login/",
            Reply(400, """{"validation":[{"field":"detail","code":"invalid_credentials","params":{},"message":"x"}]}"""),
            Reply(429, """{"detail":"x"}"""),
            Reply(502, "<html>"),
        )
        on("register/", Reply(400, """{"validation":[{"field":"password","code":"password_too_common","message":"x"}]}"""))

        val problems = List(3) { signIn.login("a@b.co", "x") } + signIn.register("A", "a@b.co", "password")

        assertThat(problems.map { (it as TchatSignInStep.Failed).problem }).containsExactly(
            TchatSignInProblem.WrongCredentials,
            TchatSignInProblem.RateLimited,
            TchatSignInProblem.Failed,
            TchatSignInProblem.PasswordRejected,
        ).inOrder()
    }

    @Test
    fun `google returns through the loopback address`() = runTest {
        googleAnswer = { url ->
            assertThat(url.parameters["redirect_uri"]).isEqualTo("http://127.0.0.1:50123/callback")
            assertThat(url.parameters["code_challenge"]).hasLength(43)
            mapOf("code" to "g-code", "state" to url.parameters["state"].orEmpty())
        }
        on("google/app/session/", session("a1"))
        on("tchat/", Reply(200, """{"step":"done","code":"one-time"}"""))

        assertThat(signIn.google()).isEqualTo(TchatSignInStep.Done)
        assertThat(requests.first()).contains(""""code":"g-code","code_verifier":""")
    }

    @Test
    fun `a google answer for another sign-in is not used`() = runTest {
        googleAnswer = { mapOf("code" to "g-code", "state" to "someone-else") }

        assertThat(signIn.google()).isEqualTo(TchatSignInStep.Failed(TchatSignInProblem.Failed))
        assertThat(requests).isEmpty()
    }

    @Test
    fun `closing the browser is not an error`() = runTest {
        assertThat(signIn.google()).isEqualTo(TchatSignInStep.Cancelled)
    }
}
