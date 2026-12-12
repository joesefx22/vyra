package com.focusclass.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focusclass.app.core.focus.AntiCheatMonitor
import com.focusclass.app.core.hardware.NfcManager
import com.focusclass.app.core.utils.FocusPayload
import com.focusclass.app.ui.navigation.AppNavGraph
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var nfcManager: NfcManager

    @Inject
    lateinit var antiCheatMonitor: AntiCheatMonitor

    private val incomingNfcPayload = MutableStateFlow<FocusPayload?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        handleNfcIntent(intent)

        setContent {
            val pendingNfc by incomingNfcPayload.collectAsStateWithLifecycle()

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme {
                    Surface {
                        AppNavGraph(
                            incomingNfcPayload = pendingNfc,
                            onConsumeIncomingNfc = { incomingNfcPayload.value = null }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNfcIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        antiCheatMonitor.onHostResumed()
    }

    override fun onPause() {
        super.onPause()
        antiCheatMonitor.onHostPaused()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        antiCheatMonitor.onWindowFocusChanged(hasFocus)
    }

    private fun handleNfcIntent(intent: Intent?) {
        val payload = nfcManager.extractPayloadFromIntent(intent) ?: return
        incomingNfcPayload.value = payload
    }
}
