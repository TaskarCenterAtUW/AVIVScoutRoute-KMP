package de.westnordost.streetcomplete.aviv.workspace

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import de.westnordost.streetcomplete.aviv.shell.OpeningWorkspaceScreen
import de.westnordost.streetcomplete.restartKoin
import org.koin.core.scope.Scope

/** An iOS app can't restart itself, so we restart in-process, see [InProcessAppRestart] */
actual fun Scope.createAppRestarter(): AppRestarter = AppRestarter { InProcessAppRestart.request() }

@Composable
internal fun RestartableContent(content: @Composable () -> Unit) {
    val viewModelStoreOwner = LocalViewModelStoreOwner.current
    val viewController = LocalUIViewController.current
    if (InProcessAppRestart.isRestarting) {
        OpeningWorkspaceScreen()
        // runs after the old content has been disposed
        LaunchedEffect(Unit) {
            // native screens (e.g. the AutoCapture camera) are in front of Compose: a login link can
            // switch the account while one is open
            if (viewController.presentedViewController != null) {
                viewController.dismissViewControllerAnimated(false, completion = null)
            }
            viewModelStoreOwner?.viewModelStore?.clear()
            restartKoin()
            InProcessAppRestart.completed()
        }
    } else {
        key(InProcessAppRestart.generation) {
            // after a restart, fade the app in over the "opening workspace" screen
            var fadedIn by remember { mutableStateOf(InProcessAppRestart.generation == 0) }
            val alpha = remember { Animatable(if (fadedIn) 1f else 0f) }
            if (!fadedIn) {
                LaunchedEffect(Unit) {
                    alpha.animateTo(1f, tween(durationMillis = 400))
                    fadedIn = true
                }
            }
            // same structure before/during/after the fade, so the content is never recreated
            Box {
                if (!fadedIn) OpeningWorkspaceScreen()
                Box(Modifier.graphicsLayer { this.alpha = alpha.value }) { content() }
            }
        }
    }
}
