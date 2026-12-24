package com.garfiec.librechat.feature.auth.tchat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.garfiec.librechat.core.model.tchat.TchatSignInProblem
import com.garfiec.librechat.core.ui.components.AdaptiveButton
import com.garfiec.librechat.core.ui.components.AdaptiveOutlinedButton
import com.garfiec.librechat.core.ui.components.AdaptiveOutlinedTextField
import com.garfiec.librechat.core.ui.components.AdaptiveScaffold
import com.garfiec.librechat.core.ui.components.AdaptiveTextButton
import com.garfiec.librechat.core.ui.components.OTP_LENGTH
import com.garfiec.librechat.core.ui.components.OtpCodeInput
import com.garfiec.librechat.core.ui.components.topbar.AdaptiveTopBar
import com.garfiec.librechat.core.ui.components.topbar.AdaptiveTopBarSpec
import com.garfiec.librechat.core.ui.components.topbar.BarIcons
import com.garfiec.librechat.core.ui.components.topbar.BarNavigation
import com.garfiec.librechat.core.ui.components.topbar.BarTitle
import com.garfiec.librechat.feature.auth.resources.*
import com.garfiec.librechat.feature.auth.resources.Res
import com.garfiec.librechat.feature.auth.screen.LoginContent
import com.garfiec.librechat.feature.auth.screen.RegisterContent
import com.garfiec.librechat.feature.auth.screen.oAuthProviderLabel
import com.garfiec.librechat.feature.auth.viewmodel.LoginUiState
import com.garfiec.librechat.feature.auth.viewmodel.RegisterUiState
import com.garfiec.librechat.feature.auth.viewmodel.SocialProvider
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val GOOGLE = "google"

/** What the pages of [TchatSignInContent] report. */
interface TchatSignInActions {
    fun onNameChange(name: String)
    fun onEmailChange(email: String)
    fun onPasswordChange(password: String)
    fun onConfirmPasswordChange(password: String)
    fun onCodeChange(code: String)
    fun login()
    fun register()
    fun google()
    fun resendCode()
    fun requestPasswordReset()
    fun open(page: TchatSignInPage)
}

/** Tchat's own sign-in: every step on one screen, so the TensorGrid session never leaves its ViewModel. */
@Composable
fun TchatSignInContent(
    uiState: TchatSignInUiState,
    actions: TchatSignInActions,
    modifier: Modifier = Modifier,
    /** Leaves the first page, when there is somewhere to go back to. */
    onBack: (() -> Unit)? = null,
    onUseAnotherAccount: (() -> Unit)? = null,
) {
    when (uiState.page) {
        TchatSignInPage.SignIn -> LoginContent(
            uiState = LoginUiState(
                email = uiState.email,
                password = uiState.password,
                isLoading = uiState.isLoading,
                error = uiState.problem?.let { problemText(it) },
                inputError = uiState.loginError,
                registrationEnabled = true,
                socialProviders = listOf(SocialProvider(GOOGLE)),
                passwordResetEnabled = true,
                policyLinks = uiState.policyLinks,
                logo = uiState.logo,
                banner = uiState.banner,
            ),
            onEmailChange = actions::onEmailChange,
            onPasswordChange = actions::onPasswordChange,
            onLogin = actions::login,
            onSsoProviderSelect = { actions.google() },
            onSsoRiskAccept = {},
            onSsoRiskDismiss = {},
            onNavigateToRegister = { actions.open(TchatSignInPage.SignUp) },
            onNavigateToForgotPassword = { actions.open(TchatSignInPage.ForgotPassword) },
            modifier = modifier,
            onBack = onBack,
            onUseAnotherAccount = onUseAnotherAccount,
        )
        TchatSignInPage.SignUp -> RegisterContent(
            uiState = RegisterUiState(
                name = uiState.name,
                email = uiState.email,
                password = uiState.password,
                confirmPassword = uiState.confirmPassword,
                isLoading = uiState.isLoading,
                error = uiState.problem?.let { problemText(it) },
                registerError = uiState.registerError,
                policyLinks = uiState.policyLinks,
                logo = uiState.logo,
                banner = uiState.banner,
            ),
            onNameChange = actions::onNameChange,
            onUsernameChange = {},
            onEmailChange = actions::onEmailChange,
            onPasswordChange = actions::onPasswordChange,
            onConfirmPasswordChange = actions::onConfirmPasswordChange,
            onRegister = actions::register,
            onNavigateToLogin = { actions.open(TchatSignInPage.SignIn) },
            modifier = modifier,
            showUsername = false,
            otherWays = {
                Spacer(modifier = Modifier.height(8.dp))
                AdaptiveOutlinedButton(
                    onClick = actions::google,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !uiState.isLoading,
                ) { Text(oAuthProviderLabel(GOOGLE)) }
            },
        )
        TchatSignInPage.EmailCode -> EmailCodePage(uiState, actions, modifier)
        TchatSignInPage.ForgotPassword -> ForgotPasswordPage(uiState, actions, modifier)
        TchatSignInPage.ResetSent -> StepPage(
            title = Res.string.reset_password_title,
            heading = stringResource(Res.string.check_your_email),
            body = stringResource(Res.string.reset_link_sent, uiState.email) + "\n\n" + stringResource(Res.string.tchat_reset_next),
            onBack = { actions.open(TchatSignInPage.SignIn) },
            modifier = modifier,
        ) {
            AdaptiveButton(onClick = { actions.open(TchatSignInPage.SignIn) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(Res.string.back_to_sign_in))
            }
        }
    }
}

@Composable
private fun EmailCodePage(uiState: TchatSignInUiState, actions: TchatSignInActions, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    StepPage(
        title = Res.string.verify_email_title,
        heading = stringResource(Res.string.check_your_email),
        body = stringResource(Res.string.tchat_code_sent, uiState.email),
        onBack = { actions.open(TchatSignInPage.SignIn) },
        modifier = modifier,
    ) {
        OtpCodeInput(
            value = uiState.code,
            onValueChange = actions::onCodeChange,
            enabled = !uiState.isLoading,
            modifier = Modifier.focusRequester(focus).testTag("tchat_email_code"),
        )
        // The field drops focus while a code is being checked.
        LaunchedEffect(uiState.isLoading) { if (!uiState.isLoading) focus.requestFocus() }
        ProblemLine(uiState.problem)
        Spacer(modifier = Modifier.height(24.dp))
        AdaptiveOutlinedButton(
            onClick = actions::resendCode,
            modifier = Modifier.fillMaxWidth(),
            enabled = uiState.resendInSeconds == 0 && !uiState.isLoading,
        ) {
            Text(
                when {
                    uiState.isLoading && uiState.code.length == OTP_LENGTH -> stringResource(Res.string.progress_verifying)
                    uiState.resendInSeconds > 0 -> stringResource(Res.string.resend_in_seconds, uiState.resendInSeconds)
                    else -> stringResource(Res.string.resend_verification_email)
                },
            )
        }
    }
}

@Composable
private fun ForgotPasswordPage(uiState: TchatSignInUiState, actions: TchatSignInActions, modifier: Modifier = Modifier) {
    StepPage(
        title = Res.string.reset_password_title,
        heading = stringResource(Res.string.forgot_your_password),
        body = stringResource(Res.string.enter_email_for_reset),
        onBack = { actions.open(TchatSignInPage.SignIn) },
        modifier = modifier,
    ) {
        AdaptiveOutlinedTextField(
            value = uiState.email,
            onValueChange = actions::onEmailChange,
            label = { Text(stringResource(Res.string.email_label)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrectEnabled = false),
            enabled = !uiState.isLoading,
        )
        ProblemLine(uiState.problem)
        Spacer(modifier = Modifier.height(24.dp))
        AdaptiveButton(
            onClick = actions::requestPasswordReset,
            modifier = Modifier.fillMaxWidth(),
            enabled = uiState.email.isNotBlank(),
            loading = uiState.isLoading,
        ) { Text(stringResource(if (uiState.isLoading) Res.string.progress_sending else Res.string.send_reset_link)) }
        AdaptiveTextButton(onClick = { actions.open(TchatSignInPage.SignIn) }) {
            Text(stringResource(Res.string.back_to_sign_in))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StepPage(
    title: StringResource,
    heading: String,
    body: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    AdaptiveScaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AdaptiveTopBar(
                spec = AdaptiveTopBarSpec(
                    navigation = BarNavigation(BarIcons.Back, stringResource(Res.string.back), onBack),
                    title = BarTitle(stringResource(title)),
                    actions = emptyList(),
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = heading,
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(32.dp))
            content()
        }
    }
}

@Composable
private fun ProblemLine(problem: TchatSignInProblem?) {
    if (problem == null) return
    Text(
        text = problemText(problem),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun problemText(problem: TchatSignInProblem): String = stringResource(
    when (problem) {
        TchatSignInProblem.WrongCredentials -> Res.string.login_error_wrong_credentials
        TchatSignInProblem.AccountDisabled -> Res.string.tchat_error_account_disabled
        TchatSignInProblem.EmailTaken -> Res.string.register_error_email_taken
        TchatSignInProblem.PasswordRejected -> Res.string.tchat_error_password_rejected
        TchatSignInProblem.CodeIncorrect -> Res.string.tchat_error_code_incorrect
        TchatSignInProblem.CodeExpired -> Res.string.tchat_error_code_expired
        TchatSignInProblem.GooglePasswordRequired -> Res.string.tchat_error_google_password_required
        TchatSignInProblem.RateLimited -> Res.string.auth_error_rate_limited
        TchatSignInProblem.NoConnection -> Res.string.two_factor_setup_error_connection
        TchatSignInProblem.Failed -> Res.string.sso_sign_in_failed
    },
)
