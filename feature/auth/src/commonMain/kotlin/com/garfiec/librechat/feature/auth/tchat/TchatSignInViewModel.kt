package com.garfiec.librechat.feature.auth.tchat

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.garfiec.librechat.core.data.datastore.ServerDataStore
import com.garfiec.librechat.core.data.repository.AccountSwitcher
import com.garfiec.librechat.core.data.repository.BannerRepository
import com.garfiec.librechat.core.data.repository.ConfigRepository
import com.garfiec.librechat.core.data.tchat.TchatSignIn
import com.garfiec.librechat.core.data.tchat.TchatSignInStep
import com.garfiec.librechat.core.ui.components.OTP_LENGTH
import com.garfiec.librechat.feature.auth.viewmodel.DeploymentLogo
import com.garfiec.librechat.feature.auth.viewmodel.LoginInputError
import com.garfiec.librechat.feature.auth.viewmodel.LoginUiState
import com.garfiec.librechat.feature.auth.viewmodel.PolicyLinks
import com.garfiec.librechat.feature.auth.viewmodel.RegisterError
import com.garfiec.librechat.feature.auth.viewmodel.authServerConfig
import com.garfiec.librechat.feature.auth.viewmodel.inputErrorOrNull
import com.garfiec.librechat.feature.auth.viewmodel.publicBanner
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Suppress("TooManyFunctions") // one per action the screen reports
class TchatSignInViewModel(
    private val signIn: TchatSignIn,
    configRepository: ConfigRepository,
    accountSwitcher: AccountSwitcher,
    serverDataStore: ServerDataStore,
    bannerRepository: BannerRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel(), TchatSignInActions {

    /** The typed email is restored after process death; the password is never saved. */
    private val _uiState = MutableStateFlow(TchatSignInUiState(email = savedStateHandle[KEY_EMAIL] ?: ""))
    val uiState: StateFlow<TchatSignInUiState> = _uiState.asStateFlow()

    private var request: Job? = null
    private var cooldown: Job? = null

    init {
        viewModelScope.launch {
            authServerConfig(configRepository, accountSwitcher, serverDataStore).collect { (config, url) ->
                _uiState.update { it.copy(policyLinks = PolicyLinks.from(config, url), logo = DeploymentLogo.from(config, url)) }
            }
        }
        // After an expired session nothing has loaded the config, and the policy links need it.
        if (accountSwitcher.pendingAdd == null && configRepository.startupConfig.value == null) {
            viewModelScope.launch { configRepository.fetchStartupConfig() }
        }
        viewModelScope.launch {
            val banner = publicBanner(bannerRepository, accountSwitcher)
            _uiState.update { it.copy(banner = banner) }
        }
    }

    override fun onCleared() = signIn.close()

    override fun onNameChange(name: String) = edit { it.copy(name = name) }

    override fun onEmailChange(email: String) {
        savedStateHandle[KEY_EMAIL] = email
        edit { it.copy(email = email) }
    }

    override fun onPasswordChange(password: String) = edit { it.copy(password = password) }

    override fun onConfirmPasswordChange(password: String) = edit { it.copy(confirmPassword = password) }

    /** Sends itself when complete, once: the field can report its last value again. */
    override fun onCodeChange(code: String) {
        if (_uiState.value.isLoading || code == _uiState.value.code) return
        edit { it.copy(code = code) }
        if (code.length == OTP_LENGTH) submit { signIn.confirmEmailCode(code) }
    }

    override fun login() {
        val state = _uiState.value
        val email = state.email.trim()
        // Any length: an old password may be shorter than new ones must be.
        val error = LoginUiState(password = state.password, minPasswordLength = 1).inputErrorOrNull(email)
        if (error != null) return edit { it.copy(loginError = error) }
        submit { signIn.login(email, state.password) }
    }

    override fun register() {
        val state = _uiState.value
        val email = state.email.trim()
        val error = when {
            state.name.isBlank() || email.isEmpty() || state.password.isBlank() -> RegisterError.MissingFields
            state.password.length < MIN_PASSWORD_LENGTH -> RegisterError.PasswordTooShort
            state.password != state.confirmPassword -> RegisterError.PasswordMismatch
            else -> null
        }
        if (error != null) return edit { it.copy(registerError = error) }
        val invalidEmail = LoginUiState(password = state.password, minPasswordLength = 1).inputErrorOrNull(email)
        if (invalidEmail == LoginInputError.InvalidEmail) return edit { it.copy(registerError = RegisterError.InvalidEmail) }
        submit { signIn.register(state.name.trim(), email, state.password) }
    }

    override fun google() = submit { signIn.google() }

    override fun resendCode() {
        if (_uiState.value.resendInSeconds == 0) sendCode()
    }

    private fun sendCode() {
        startCooldown()
        edit { it.copy(code = "") }
        viewModelScope.launch {
            val problem = signIn.sendEmailCode() ?: return@launch
            cooldown?.cancel()
            _uiState.update { it.copy(problem = problem, resendInSeconds = 0) }
        }
    }

    override fun requestPasswordReset() {
        if (_uiState.value.isLoading) return
        val email = _uiState.value.email.trim()
        edit { it.copy(isLoading = true) }
        request = viewModelScope.launch {
            val problem = signIn.requestPasswordReset(email)
            _uiState.update {
                it.copy(isLoading = false, problem = problem, page = if (problem == null) TchatSignInPage.ResetSent else it.page)
            }
        }
    }

    /** Also what back does: leaving a page drops whatever it was waiting for. */
    override fun open(page: TchatSignInPage) {
        request?.cancel()
        edit { it.copy(page = page, password = "", confirmPassword = "", code = "", isLoading = false) }
    }

    /** The person may have opened the link in the email instead of typing its code. */
    fun onResume() {
        if (_uiState.value.page != TchatSignInPage.EmailCode || _uiState.value.isLoading) return
        request = viewModelScope.launch {
            val step = signIn.resume()
            if (step is TchatSignInStep.Done) show(step)
        }
    }

    private fun edit(change: (TchatSignInUiState) -> TchatSignInUiState) =
        _uiState.update { change(it.copy(problem = null, loginError = null, registerError = null)) }

    private fun submit(block: suspend () -> TchatSignInStep) {
        if (_uiState.value.isLoading) return
        request?.cancel()
        edit { it.copy(isLoading = true) }
        request = viewModelScope.launch { show(block()) }
    }

    private fun show(step: TchatSignInStep) {
        if (step is TchatSignInStep.EmailCode && _uiState.value.page != TchatSignInPage.EmailCode) {
            // An older account's last code has expired by now; right after sign-up this sends nothing new.
            sendCode()
        }
        _uiState.update {
            val idle = it.copy(isLoading = false)
            when (step) {
                is TchatSignInStep.EmailCode -> idle.copy(page = TchatSignInPage.EmailCode, email = step.email, code = "")
                is TchatSignInStep.Failed -> idle.copy(problem = step.problem, code = "")
                TchatSignInStep.Cancelled -> idle
                TchatSignInStep.Done -> idle.copy(signedIn = true)
            }
        }
    }

    private fun startCooldown() {
        cooldown?.cancel()
        cooldown = viewModelScope.launch {
            for (seconds in RESEND_SECONDS downTo 1) {
                _uiState.update { it.copy(resendInSeconds = seconds) }
                delay(1_000)
            }
            _uiState.update { it.copy(resendInSeconds = 0) }
        }
    }

    private companion object {
        const val KEY_EMAIL = "tchat_sign_in_email"
        const val MIN_PASSWORD_LENGTH = 8

        /** TensorGrid mails at most one code a minute. */
        const val RESEND_SECONDS = 60
    }
}
