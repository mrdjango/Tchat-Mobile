package com.garfiec.librechat.feature.auth.tchat

import androidx.lifecycle.SavedStateHandle
import com.garfiec.librechat.core.common.result.Result
import com.garfiec.librechat.core.data.datastore.ServerDataStore
import com.garfiec.librechat.core.data.repository.AccountSwitcher
import com.garfiec.librechat.core.data.repository.BannerRepository
import com.garfiec.librechat.core.data.repository.ConfigRepository
import com.garfiec.librechat.core.data.tchat.TchatSignIn
import com.garfiec.librechat.core.data.tchat.TchatSignInStep
import com.garfiec.librechat.core.model.config.StartupConfig
import com.garfiec.librechat.core.model.tchat.TchatSignInProblem
import com.garfiec.librechat.feature.auth.viewmodel.LoginInputError
import com.garfiec.librechat.feature.auth.viewmodel.RegisterError
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TchatSignInViewModelTest {
    private val signIn = mockk<TchatSignIn>(relaxUnitFun = true)
    private val configRepository = mockk<ConfigRepository>(relaxed = true) {
        every { startupConfig } returns MutableStateFlow(StartupConfig())
    }
    private val accountSwitcher = mockk<AccountSwitcher>(relaxed = true) {
        every { pendingAdd } returns null
        coEvery { withPendingIdentity<Any?>(any()) } coAnswers { firstArg<suspend () -> Any?>().invoke() }
    }
    private val serverDataStore = mockk<ServerDataStore>(relaxed = true) {
        every { currentUrlFlow } returns MutableStateFlow("https://chat.example.com")
    }
    private val bannerRepository = mockk<BannerRepository> {
        coEvery { getBanner() } returns Result.Success(null)
    }

    @Before
    fun setup() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(email: String = "a@b.co") = TchatSignInViewModel(
        signIn = signIn,
        configRepository = configRepository,
        accountSwitcher = accountSwitcher,
        serverDataStore = serverDataStore,
        bannerRepository = bannerRepository,
        savedStateHandle = SavedStateHandle(),
    ).apply { onEmailChange(email) }

    @Test
    fun `an unverified login mails a code and sends the typed one once`() = runTest {
        coEvery { signIn.login("a@b.co", "secret") } returns TchatSignInStep.EmailCode("a@b.co")
        coEvery { signIn.sendEmailCode() } returns null
        coEvery { signIn.confirmEmailCode("123456") } returns TchatSignInStep.Done
        val viewModel = viewModel()
        viewModel.onPasswordChange("secret")

        viewModel.login()
        runCurrent()
        assertThat(viewModel.uiState.value.page).isEqualTo(TchatSignInPage.EmailCode)
        assertThat(viewModel.uiState.value.resendInSeconds).isEqualTo(60)
        viewModel.resendCode()
        viewModel.onCodeChange("123456")
        viewModel.onCodeChange("123456")
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.signedIn).isTrue()
        assertThat(viewModel.uiState.value.resendInSeconds).isEqualTo(0)
        coVerify(exactly = 1) { signIn.sendEmailCode() }
        coVerify(exactly = 1) { signIn.confirmEmailCode(any()) }
    }

    @Test
    fun `a refused code clears the field and says why`() = runTest {
        coEvery { signIn.confirmEmailCode(any()) } returns TchatSignInStep.Failed(TchatSignInProblem.CodeIncorrect)
        val viewModel = viewModel()

        viewModel.onCodeChange("123456")
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.code).isEmpty()
        assertThat(viewModel.uiState.value.problem).isEqualTo(TchatSignInProblem.CodeIncorrect)
    }

    @Test
    fun `nothing is sent while the form has a mistake`() = runTest {
        val viewModel = viewModel(email = "not-an-email")
        viewModel.onPasswordChange("secret-1")
        viewModel.login()
        assertThat(viewModel.uiState.value.loginError).isEqualTo(LoginInputError.InvalidEmail)

        viewModel.onNameChange("A")
        viewModel.onConfirmPasswordChange("secret-2")
        viewModel.register()
        assertThat(viewModel.uiState.value.registerError).isEqualTo(RegisterError.PasswordMismatch)
        viewModel.onConfirmPasswordChange("secret-1")
        viewModel.register()
        assertThat(viewModel.uiState.value.registerError).isEqualTo(RegisterError.InvalidEmail)

        advanceUntilIdle()
        coVerify(exactly = 0) { signIn.login(any(), any()) }
        coVerify(exactly = 0) { signIn.register(any(), any(), any()) }
    }

    @Test
    fun `leaving a page stops what it was waiting for`() = runTest {
        coEvery { signIn.google() } coAnswers { awaitCancellation() }
        val viewModel = viewModel()
        viewModel.google()
        runCurrent()
        assertThat(viewModel.uiState.value.isLoading).isTrue()

        viewModel.open(TchatSignInPage.SignUp)
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.isLoading).isFalse()
        assertThat(viewModel.uiState.value.page).isEqualTo(TchatSignInPage.SignUp)
    }

    @Test
    fun `opening the emailed link finishes the code page`() = runTest {
        coEvery { signIn.login(any(), any()) } returns TchatSignInStep.EmailCode("a@b.co")
        coEvery { signIn.sendEmailCode() } returns null
        coEvery { signIn.resume() } returns TchatSignInStep.Done
        val viewModel = viewModel()
        viewModel.onPasswordChange("secret")
        viewModel.login()
        advanceUntilIdle()

        viewModel.onResume()
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.signedIn).isTrue()
    }
}
