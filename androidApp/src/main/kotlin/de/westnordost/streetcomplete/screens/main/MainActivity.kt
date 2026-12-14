package de.westnordost.streetcomplete.screens.main

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import de.westnordost.streetcomplete.App
import de.westnordost.streetcomplete.AppLocaleUpdater
import de.westnordost.streetcomplete.AppViewModel
import de.westnordost.streetcomplete.aviv.auth.biometric.BiometricPromptActivity
import de.westnordost.streetcomplete.aviv.auth.isLoginLink
import org.koin.android.ext.android.inject
import org.koin.android.scope.AndroidScopeComponent
import org.koin.androidx.compose.scope.KoinActivityScope
import org.koin.androidx.scope.activityScope
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.core.scope.Scope

/** Android entry point for the shared application. */
// AVIV: FragmentActivity (is a ComponentActivity), required by the biometric prompt
class MainActivity : FragmentActivity(), AndroidScopeComponent {
    override val scope: Scope by activityScope()
    private val viewModel: AppViewModel by viewModel()
    private val appLocaleUpdater: AppLocaleUpdater by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        appLocaleUpdater.update()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            // AVIV: in-process restart when another workspace is opened
            de.westnordost.streetcomplete.aviv.workspace.RestartableActivityContent(this) {
            KoinActivityScope {
                val uri by viewModel.pendingUri.collectAsState()
                App(
                    uri = uri,
                    onConsumedUri = viewModel::consumeUri,
                    viewModel = viewModel,
                )
            }
            }
        }
    }

    override fun onResume() {
        // Android can reset the default locales without another Application configuration callback.
        appLocaleUpdater.update()
        super.onResume()
        BiometricPromptActivity.current = this // AVIV
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW) {
            val uri = intent.data?.toString() ?: return
            // AVIV: reopening the app from the recent apps delivers the old intent again: a used login
            // link must not log the user in again (e.g. after logging out)
            val isFromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
            if (isFromRecents && isLoginLink(uri)) return
            viewModel.openUri(uri)
        }
    }
}
