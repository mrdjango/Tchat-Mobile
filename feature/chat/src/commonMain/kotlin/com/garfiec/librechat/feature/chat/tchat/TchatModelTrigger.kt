package com.garfiec.librechat.feature.chat.tchat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.garfiec.librechat.core.common.EndpointConstants
import com.garfiec.librechat.core.model.preferences.StarredModelsDisplay
import com.garfiec.librechat.feature.chat.resources.Res
import com.garfiec.librechat.feature.chat.resources.tchat_agent
import com.garfiec.librechat.feature.chat.resources.tchat_agents
import com.garfiec.librechat.feature.chat.resources.tchat_choose_model
import com.garfiec.librechat.feature.chat.resources.tchat_free
import com.garfiec.librechat.feature.chat.resources.tchat_image_gen
import com.garfiec.librechat.feature.chat.resources.tchat_image_model_moved
import com.garfiec.librechat.feature.chat.resources.tchat_trigger_cd
import com.garfiec.librechat.feature.chat.resources.tchat_trigger_cd_image
import com.garfiec.librechat.feature.chat.viewmodel.ChatUiState
import com.garfiec.librechat.feature.chat.viewmodel.ChatViewModel
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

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
