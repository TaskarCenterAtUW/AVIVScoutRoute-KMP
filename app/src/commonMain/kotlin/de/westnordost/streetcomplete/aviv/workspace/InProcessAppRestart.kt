package de.westnordost.streetcomplete.aviv.workspace

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** In-process restart when another workspace is opened (Android, iOS), instead of ending the
 *  process, so the database, the OSM API clients, the quest types etc. are created anew for the
 *  current workspace without the app visibly restarting:
 *  1. [request]: the platform's root UI stops showing the app and shows the "opening workspace"
 *     screen instead, so the app's composition (map, screens) is disposed while all Koin objects
 *     still exist;
 *  2. then the platform clears the view models (cancels their coroutines), stops Koin (which
 *     closes the old database, location provider, map runtime, background controllers), starts
 *     it again and calls [completed];
 *  3. the app is shown again from scratch (iOS: under a new key, Android: in a new activity). */
object InProcessAppRestart {
    var isRestarting by mutableStateOf(false)
        private set
    var generation by mutableIntStateOf(0)
        private set

    fun request() {
        isRestarting = true
    }

    fun completed() {
        generation++
        isRestarting = false
    }
}
