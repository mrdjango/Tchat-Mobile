package com.garfiec.librechat.feature.chat.tchat

import com.garfiec.librechat.core.data.datastore.TchatSettingsStore

internal fun ImageGenSelection?.toStored(): String? = this?.let { it.name ?: TchatSettingsStore.IMAGE_GEN_DEFAULT }

internal fun imageGenSelectionFromStored(value: String?): ImageGenSelection? = when (value) {
    null, "" -> null
    TchatSettingsStore.IMAGE_GEN_DEFAULT -> ImageGenSelection()
    else -> ImageGenSelection(value)
}
