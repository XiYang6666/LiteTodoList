package top.xiyang6666.lite_todo_list.android

import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaScreen
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaViewModel
import top.xiyang6666.lite_todo_list.android.ui.agenda.LOCAL_NETWORK_PERMISSION
import kotlin.time.Duration.Companion.seconds

class MainActivity : ComponentActivity() {
    private val agenda by viewModels<AgendaViewModel>()
    private val requestLocalNetwork = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        agenda.onLocalNetworkPermissionResult(it)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by agenda.state.collectAsStateWithLifecycle()
            LaunchedEffect(state.requestLocalNetworkPermission) {
                if (state.requestLocalNetworkPermission) {
                    agenda.permissionRequestStarted()
                    requestLocalNetwork.launch(LOCAL_NETWORK_PERMISSION)
                }
            }
            val dark = isSystemInDarkTheme()
            val context = LocalContext.current
            val colors = remember(context, dark, LocalConfiguration.current) {
                when {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(context)
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
                    dark -> darkColorScheme()
                    else -> lightColorScheme()
                }
            }
            MaterialTheme(colorScheme = colors) { AgendaScreen(state, agenda) }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    agenda.refresh()
                    delay(30.seconds)
                }
            }
        }
    }
}
