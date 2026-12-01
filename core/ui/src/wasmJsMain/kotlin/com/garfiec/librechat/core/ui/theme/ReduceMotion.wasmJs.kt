package com.garfiec.librechat.core.ui.theme

import androidx.compose.runtime.Composable
import com.garfiec.librechat.core.ui.platform.rememberReduceMotion

/** TCHAT: the browser demo answers as upstream's [rememberReduceMotion] does. */
@Composable
actual fun rememberSystemReduceMotion(): Boolean = rememberReduceMotion()
