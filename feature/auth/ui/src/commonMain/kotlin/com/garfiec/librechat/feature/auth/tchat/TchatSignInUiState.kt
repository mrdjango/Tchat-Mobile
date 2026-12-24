package com.garfiec.librechat.feature.auth.tchat

import androidx.compose.runtime.Immutable
import com.garfiec.librechat.core.model.Banner
import com.garfiec.librechat.core.model.tchat.TchatSignInProblem
import com.garfiec.librechat.feature.auth.viewmodel.DeploymentLogo
import com.garfiec.librechat.feature.auth.viewmodel.LoginInputError
import com.garfiec.librechat.feature.auth.viewmodel.PolicyLinks
import com.garfiec.librechat.feature.auth.viewmodel.RegisterError

enum class TchatSignInPage { SignIn, SignUp, EmailCode, ForgotPassword, ResetSent }

@Immutable
data class TchatSignInUiState(
    val page: TchatSignInPage = TchatSignInPage.SignIn,
    val name: String = "",
    val email: String = "",
    val password: String = "",
    val confirmPassword: String = "",
    val code: String = "",
    val isLoading: Boolean = false,
    val problem: TchatSignInProblem? = null,
    /** Mistakes the app sees before sending anything. */
    val loginError: LoginInputError? = null,
    val registerError: RegisterError? = null,
    /** Until another code can be mailed; 0 when it can. */
    val resendInSeconds: Int = 0,
    val signedIn: Boolean = false,
    val policyLinks: PolicyLinks = PolicyLinks(),
    val logo: DeploymentLogo? = null,
    val banner: Banner? = null,
)
