package com.garfiec.librechat.feature.auth.tchat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAutofillManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.garfiec.librechat.core.ui.components.PlatformBackHandler
import org.koin.compose.viewmodel.koinViewModel

@Suppress("ViewModelForwarding") // goes down as the narrow TchatSignInActions, not as a ViewModel
@Composable
fun TchatSignInScreen(
    onSignedIn: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    /** Opens the switcher on the other signed-in accounts; null hides it. */
    onUseAnotherAccount: (() -> Unit)? = null,
    viewModel: TchatSignInViewModel = koinViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnSignedIn by rememberUpdatedState(onSignedIn)
    val autofillManager = LocalAutofillManager.current

    LaunchedEffect(uiState.signedIn, uiState.page) {
        // The password went through, so offer to save it before its field is gone.
        if (uiState.signedIn || uiState.page == TchatSignInPage.EmailCode) autofillManager?.commit()
        if (uiState.signedIn) currentOnSignedIn()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onResume() }
    PlatformBackHandler(enabled = uiState.page != TchatSignInPage.SignIn) { viewModel.open(TchatSignInPage.SignIn) }

    TchatSignInContent(
        uiState = uiState,
        actions = viewModel,
        modifier = modifier,
        onBack = onBack,
        onUseAnotherAccount = onUseAnotherAccount,
    )
}
