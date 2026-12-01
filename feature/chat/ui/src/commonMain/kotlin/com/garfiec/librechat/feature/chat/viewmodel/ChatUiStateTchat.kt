package com.garfiec.librechat.feature.chat.viewmodel

import com.garfiec.librechat.feature.chat.tchat.TchatModelState

/** TCHAT: outside [ChatUiState] so the fork adds no lines to a class detekt caps at its size limit. */
val ChatUiState.tchat: TchatModelState get() = selection.tchat
