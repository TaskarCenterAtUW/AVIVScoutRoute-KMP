package de.westnordost.streetcomplete.aviv.workspace

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import de.westnordost.streetcomplete.aviv.shell.OpeningWorkspaceScreen

/** Implemented by the Application: stops Koin and starts it again (incl. what the Application
 *  does after starting Koin) */
interface KoinRestartable {
    fun restartKoin()
}

/** Root content of the main activity. On [InProcessAppRestart.request], shows the "opening
 *  workspace" screen (disposing the app's composition), restarts Koin and then recreates this
 *  activity, because the activity's Koin scope and view models belong to the old Koin. */
@Composable
fun RestartableActivityContent(activity: ComponentActivity, content: @Composable () -> Unit) {
    // this activity must never show the app again once it handed over to the new activity
    var handedOver by remember { mutableStateOf(false) }
    if (InProcessAppRestart.isRestarting || handedOver) {
        OpeningWorkspaceScreen()
        if (!handedOver) {
            // runs after the old content has been disposed
            LaunchedEffect(Unit) {
                activity.viewModelStore.clear()
                (activity.application as KoinRestartable).restartKoin()
                handedOver = true
                InProcessAppRestart.completed()
                // new activity instance; the cleared view model store means new view models and a
                // new Koin activity scope (Koin keeps that scope in the view model store)
                activity.recreate()
            }
        }
    } else {
        // after a restart, fade the app in over the "opening workspace" screen (once: not again
        // when the activity is recreated on a configuration change)
        var fadedIn by rememberSaveable(InProcessAppRestart.generation) {
            mutableStateOf(InProcessAppRestart.generation == 0)
        }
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
