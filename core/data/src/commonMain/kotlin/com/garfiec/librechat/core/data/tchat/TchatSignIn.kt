package com.garfiec.librechat.core.data.tchat

import com.garfiec.librechat.core.common.identity.Pkce
import com.garfiec.librechat.core.common.locale.deviceLocaleTags
import com.garfiec.librechat.core.common.result.ApiException
import com.garfiec.librechat.core.common.result.FailureKind
import com.garfiec.librechat.core.common.result.apiCallCatching
import com.garfiec.librechat.core.common.result.getOrThrow
import com.garfiec.librechat.core.common.result.toSafeError
import com.garfiec.librechat.core.data.gate.LoopbackReceiverFactory
import com.garfiec.librechat.core.data.gate.SystemAuthBrowser
import com.garfiec.librechat.core.data.gate.awaitBrowserCallback
import com.garfiec.librechat.core.data.repository.AuthRepository
import com.garfiec.librechat.core.model.tchat.TchatSignInProblem
import kotlinx.datetime.TimeZone

private const val HTTP_TOO_MANY_REQUESTS = 429

/** TensorGrid's interface languages; any other device language gets its default. */
private val ACCOUNT_LOCALES = setOf("en", "fa", "ar", "tr", "es", "de")

/** What the sign-in screen does next. */
sealed interface TchatSignInStep {
    /** A 6-digit code was mailed to [email]. */
    data class EmailCode(val email: String) : TchatSignInStep
    data object Done : TchatSignInStep

    /** The person closed the browser. */
    data object Cancelled : TchatSignInStep
    data class Failed(val problem: TchatSignInProblem) : TchatSignInStep
}

/**
 * Signs in to Tchat from the app's own screens: a TensorGrid session (password, new account or Google),
 * then the steps TensorGrid still wants, then a one-time code that Tchat's server redeems for its
 * session. One instance per sign-in screen; [close] forgets the TensorGrid session.
 */
class TchatSignIn(
    private val account: TensorGridAccountClient,
    private val authRepository: AuthRepository,
    private val receivers: LoopbackReceiverFactory,
    private val browser: SystemAuthBrowser,
) {
    suspend fun login(email: String, password: String): TchatSignInStep = attempt {
        account.login(email, password)
        advance()
    }

    suspend fun register(name: String, email: String, password: String): TchatSignInStep = attempt {
        val language = deviceLocaleTags().firstOrNull()?.substringBefore('-')
        account.register(name, email, password, language.takeIf { it in ACCOUNT_LOCALES })
        advance()
    }

    /** Google refuses embedded web views, so its page opens in the system browser and comes back here. */
    suspend fun google(): TchatSignInStep = attempt {
        val receiver = receivers.create()
        try {
            val redirectUri = "http://127.0.0.1:${receiver.start()}/callback"
            val pkce = Pkce.create()
            val state = Pkce.newState()
            val callback = awaitBrowserCallback(receiver, browser, account.googleUrl(redirectUri, state, pkce.challenge))
                ?: return@attempt TchatSignInStep.Cancelled
            val code = callback["code"]
            when {
                callback["state"] != state -> TchatSignInStep.Failed(TchatSignInProblem.Failed)
                callback["error"] == "google_sign_in_cancelled" -> TchatSignInStep.Cancelled
                code.isNullOrEmpty() -> TchatSignInStep.Failed(problemOf(callback["error"], field = null))
                else -> {
                    account.googleSession(code, pkce.verifier)
                    advance()
                }
            }
        } finally {
            receiver.close()
        }
    }

    suspend fun sendEmailCode(): TchatSignInProblem? = attemptUnit { account.sendEmailCode() }

    suspend fun confirmEmailCode(code: String): TchatSignInStep = attempt {
        account.confirmEmailCode(code)
        advance()
    }

    /** Looks again: the email also has a link, which the person may have opened instead. */
    suspend fun resume(): TchatSignInStep = attempt { advance() }

    suspend fun requestPasswordReset(email: String): TchatSignInProblem? = attemptUnit { account.requestPasswordReset(email) }

    fun close() = account.close()

    private suspend fun advance(): TchatSignInStep {
        val next = account.nextStep(TimeZone.currentSystemDefault().id)
        return when (next.step) {
            "email_verification" -> TchatSignInStep.EmailCode(next.email.orEmpty())
            "done" -> {
                authRepository.loginWithTchatCode(checkNotNull(next.code)).getOrThrow()
                TchatSignInStep.Done
            }
            else -> error("unknown sign-in step ${next.step}")
        }
    }

    private suspend fun attempt(block: suspend () -> TchatSignInStep): TchatSignInStep =
        apiCallCatching(block) { TchatSignInStep.Failed(problemOf(it)) }

    private suspend fun attemptUnit(block: suspend () -> Unit): TchatSignInProblem? =
        apiCallCatching<TchatSignInProblem?>({ block(); null }) { problemOf(it) }

    private fun problemOf(failure: Exception): TchatSignInProblem = when {
        failure is TensorGridRefusal && failure.status == HTTP_TOO_MANY_REQUESTS -> TchatSignInProblem.RateLimited
        failure is TensorGridRefusal -> problemOf(failure.code, failure.field)
        failure is ApiException && failure.statusCode == HTTP_TOO_MANY_REQUESTS -> TchatSignInProblem.RateLimited
        else -> when (failure.toSafeError().kind) {
            FailureKind.Network, FailureKind.Timeout, FailureKind.Tls -> TchatSignInProblem.NoConnection
            else -> TchatSignInProblem.Failed
        }
    }

    private fun problemOf(code: String?, field: String?): TchatSignInProblem = when (code) {
        "invalid_credentials" -> TchatSignInProblem.WrongCredentials
        "account_disabled" -> TchatSignInProblem.AccountDisabled
        "email_taken" -> TchatSignInProblem.EmailTaken
        "email_code_incorrect" -> TchatSignInProblem.CodeIncorrect
        "email_code_expired" -> TchatSignInProblem.CodeExpired
        "google_password_required" -> TchatSignInProblem.GooglePasswordRequired
        else -> if (field == "password") TchatSignInProblem.PasswordRejected else TchatSignInProblem.Failed
    }
}
