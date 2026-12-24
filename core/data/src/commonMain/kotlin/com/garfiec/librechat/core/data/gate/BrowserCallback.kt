package com.garfiec.librechat.core.data.gate

import com.garfiec.librechat.core.brand.TchatBrand
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

private const val SIGN_IN_TIMEOUT_MILLIS = 10 * 60_000L
private const val LATE_CALLBACK_MILLIS = 1_500L
private const val RETURN_TO_APP_MILLIS = 5_000L

/** Answered to the browser at the loopback address, whether the sign-in worked or not. */
private const val RETURN_PAGE = "<!doctype html><html><head><meta charset=\"utf-8\">" +
    "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>${TchatBrand.APP_NAME}</title>" +
    "<style>body{font-family:system-ui,sans-serif;margin:24px;line-height:1.5}</style></head>" +
    "<body><h2>${TchatBrand.APP_NAME}</h2><p>You can return to ${TchatBrand.APP_NAME}.</p></body></html>"

/**
 * The callback, with the app back in front, or null when the user left the browser first. Back in
 * front first: Android blocks a backgrounded app's network, so the code exchange would fail.
 */
internal suspend fun awaitBrowserCallback(
    receiver: LoopbackReceiver,
    browser: SystemAuthBrowser,
    url: String,
): Map<String, String>? =
    withTimeoutOrNull(SIGN_IN_TIMEOUT_MILLIS) {
        coroutineScope {
            val callback = async { receiver.awaitCallback(RETURN_PAGE) }
            val browserGone = async { browser.open(url) }
            val first = select {
                callback.onAwait { it }
                browserGone.onAwait { null }
            }
            // The browser can be gone a moment before the form post it sent lands.
            val result = first ?: withTimeoutOrNull(LATE_CALLBACK_MILLIS) { callback.await() }
            callback.cancel()
            if (result != null && first != null) {
                browser.close()
                withTimeoutOrNull(RETURN_TO_APP_MILLIS) { browserGone.await() }
            }
            browserGone.cancel()
            result
        }
    }
