package ir.tino.assistant

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import ir.tino.assistant.ui.TinoRoot
import ir.tino.assistant.ui.TinoViewModel
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    private val listenRequest = MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            handleIntent(intent)
        }
        setContent {
            val tinoViewModel: TinoViewModel = viewModel()
            val request by listenRequest.collectAsState()
            TinoRoot(
                viewModel = tinoViewModel,
                listenRequest = request,
                onListenRequestConsumed = { listenRequest.value = 0 }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == ACTION_START_LISTENING) {
            intent.action = null
            listenRequest.value += 1
        }
    }

    companion object {
        const val ACTION_START_LISTENING = "ir.tino.assistant.action.START_LISTENING"
    }
}
