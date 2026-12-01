package com.garfiec.librechat.feature.chat.tchat

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.garfiec.librechat.feature.chat.resources.Res
import com.garfiec.librechat.feature.chat.resources.tchat_image_model_moved
import com.garfiec.librechat.feature.chat.viewmodel.ChatViewModel
import org.jetbrains.compose.resources.getString

/*
 * The Tchat model trigger (design/system/components/ModelTrigger) and its Image Gen indicator,
 * the repair notice, and the glue that builds a [TchatPicker] from the chat state.
 */

/** Shows the one-time repair notice (requirements R24), with web's exact wording. */
@Composable
fun ImageModelRepairSnackbarEffect(viewModel: ChatViewModel, snackbarHostState: SnackbarHostState) {
    LaunchedEffect(viewModel) {
        viewModel.imageModelRepairs.collect { repair ->
            val message = getString(
                Res.string.tchat_image_model_moved,
                formatModelLabel(repair.fromModel),
                formatModelLabel(repair.toModel),
            )
            snackbarHostState.showSnackbar(message = message)
        }
    }
}
