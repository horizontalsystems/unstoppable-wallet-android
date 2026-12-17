package io.horizontalsystems.walletkit.modules.nav3

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.modules.pin.ui.PinConfirm

/**
 * Shows [content] of a page with [HSPage.requireAuthorization] behind the passcode.
 *
 * The passcode screen stands in for the content inside the page's own entry, so it arrives with
 * the page's transition and leaves by fading out over the content. The content is composed only
 * once the passcode is entered: before that its view model would already hold the secret and
 * its text would be readable from the UI tree.
 */
@Composable
fun AuthorizedContent(
    page: HSPage,
    navigation: HSNavigation,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // Saved with the entry: the page stays open when the user comes back to it from a page
    // pushed on top of it.
    var authorized by rememberSaveable { mutableStateOf(!App.pinComponent.isPinSet) }

    AnimatedContent(
        targetState = authorized,
        modifier = modifier.fillMaxSize(),
        transitionSpec = {
            // The content appears at once under the passcode screen, which fades out over it.
            // AnimatedContent keeps for each state the z-index of the transition that brought
            // it in, so the content has to enter below the one the passcode screen started with.
            ContentTransform(
                targetContentEnter = EnterTransition.None,
                initialContentExit = fadeOut(tween(PASSCODE_FADE_OUT_MILLIS)),
                targetContentZIndex = if (targetState) CONTENT_Z_INDEX else PASSCODE_Z_INDEX,
                sizeTransform = null,
            )
        },
        label = "AuthorizedContent",
    ) { contentShown ->
        if (contentShown) {
            content()
        } else {
            // Disposed when the fade out ends, so the screen stays not capturable for as long
            // as any of the passcode screen is drawn.
            DisposableEffect(Unit) {
                navigation.pagesAwaitingAuthorization.add(page.uuid)
                onDispose {
                    navigation.pagesAwaitingAuthorization.remove(page.uuid)
                }
            }
            PinConfirm(
                onSuccess = { authorized = true },
                onCancel = { navigation.removeLastOrNull() },
            )
        }
    }
}

internal const val PASSCODE_FADE_OUT_MILLIS = 300
private const val PASSCODE_Z_INDEX = 0f
private const val CONTENT_Z_INDEX = -1f
