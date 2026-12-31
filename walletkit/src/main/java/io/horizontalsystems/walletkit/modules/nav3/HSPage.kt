package io.horizontalsystems.walletkit.modules.nav3

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.serialization.NavKeySerializer
import androidx.navigation3.ui.NavDisplay
import io.horizontalsystems.walletkit.core.NavigationType
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
abstract class HSPage(
    val bottomSheet: Boolean = false,
    // opens the sheet at full height instead of the half-screen stop —
    // for tall sheet content that would otherwise show partially
    val expandedBottomSheet: Boolean = false,
    val screenshotEnabled: Boolean = true,
    // May be shown while the app is PIN-locked (read-only market content). Pushing a page
    // without this while locked shows the keypad first — see LockGate.
    val accessibleWhileLocked: Boolean = false,
    // The page asks for the passcode before it shows its content (see AuthorizedContent).
    // Without a passcode set the page opens as usual. A page that some flows open without the
    // check takes a skipAuthorization parameter, so those callers say so explicitly.
    val requireAuthorization: Boolean = false,
    var resultKey: String? = null,
    val uuid: String = UUID.randomUUID().toString(),
    var navType: NavigationType = NavigationType.SlideFromRight,
) : NavKey {

    // Identifies the entry's content: NavDisplay, the saveable state holder and the per-entry
    // ViewModel store are all keyed by it. Pages that can be replaced by another instance of
    // the same class in one frame (e.g. a coin page by a widget tap) must include what makes
    // the instance distinct, or the old content and its ViewModel stay on screen.
    open fun contentKey(): String = this::class.simpleName ?: "HSScreen"

    @OptIn(ExperimentalMaterial3Api::class)
    fun getMetadata() = buildMap {
        if (bottomSheet) {
            putAll(
                BottomSheetSceneStrategy.bottomSheet(
                    modalBottomSheetProperties = bottomSheetProperties,
                    skipPartiallyExpanded = expandedBottomSheet,
                )
            )
        }

        putAll(getAnimationMetadata())
    }

    private fun getAnimationMetadata() = buildMap {
        when (navType) {
            NavigationType.SlideFromBottom -> {
                putAll(
                    NavDisplay.transitionSpec {
                        slideInVertically(tween(300)) { it } togetherWith fadeOut(
                            tween(400)
                        )
                    }
                )

                putAll(
                    NavDisplay.popTransitionSpec {
                        fadeIn(tween(500)) togetherWith slideOutVertically(
                            tween(300)
                        ) { it }
                    }
                )
                putAll(
                    predictivePopTransition(
                        slideOutVertically(tween(300, easing = LinearEasing)) { it }
                    )
                )
            }

            NavigationType.SlideFromRight -> {
                putAll(
                    NavDisplay.transitionSpec {
                        slideInHorizontally(tween(300)) { it } togetherWith fadeOut(
                            tween(400)
                        )
                    }
                )
                putAll(
                    NavDisplay.popTransitionSpec {
                        fadeIn(tween(500)) togetherWith slideOutHorizontally(
                            tween(300)
                        ) { it }
                    }
                )
                putAll(
                    predictivePopTransition(
                        slideOutHorizontally(tween(300, easing = LinearEasing)) { it }
                    )
                )
            }
        }

    }

    // The back gesture drives this transition with the finger, so the page leaves the way a
    // completed back does, at a steady pace, over the previous page shown as it is. Without
    // it NavDisplay falls back to its own default, which scales the page down instead.
    private fun predictivePopTransition(exit: ExitTransition) =
        NavDisplay.predictivePopTransitionSpec { EnterTransition.None togetherWith exit }

    @Composable
    abstract fun GetContent(navigation: HSNavigation)

    companion object {
        // Light system bar icons over the sheet's scrim in both themes.
        @OptIn(ExperimentalMaterial3Api::class)
        private val bottomSheetProperties = ModalBottomSheetProperties(
            isAppearanceLightStatusBars = false,
            isAppearanceLightNavigationBars = false,
        )
    }
}

// For HSPage-typed properties of a page: the plugin's default for an abstract type is a
// polymorphic serializer with no registered subclasses, which throws when the backstack is
// saved. This writes the concrete class name and its own serializer, like the backstack does.
object HSPageSerializer : NavKeySerializer<HSPage>()
