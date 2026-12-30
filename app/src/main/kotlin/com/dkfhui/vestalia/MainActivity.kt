package com.dkfhui.vestalia

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.dkfhui.vestalia.cooks.CooksScreen
import com.dkfhui.vestalia.cooks.CooksState
import com.dkfhui.vestalia.live.LiveScreen
import com.dkfhui.vestalia.signin.SessionState
import com.dkfhui.vestalia.signin.SessionViewModel
import com.dkfhui.vestalia.signin.SignInScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: SessionViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val sessionState by viewModel.session.state.collectAsState()
            VestaliaTheme {
                when (val session = sessionState) {
                    SessionState.Starting -> Surface(Modifier.fillMaxSize()) {}
                    is SessionState.SignedOut -> SignInScreen(session, viewModel::signIn)
                    is SessionState.SignedIn -> {
                        val cooksState by session.cooks.state.collectAsState()
                        if (cooksState == CooksState.Closed) {
                            val liveState by session.monitor.state.collectAsState()
                            LiveScreen(liveState, onSignOut = viewModel::signOut, onPastCooks = session.cooks::open)
                        } else {
                            BackHandler(onBack = session.cooks::back)
                            CooksScreen(
                                cooksState,
                                onBack = session.cooks::back,
                                onSelect = session.cooks::select,
                                onRetry = session.cooks::retry,
                            )
                        }
                    }
                }
            }
        }
        // Fetch only while the screen is visible.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.session.run() }
        }
    }
}

@Composable
fun VestaliaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme(),
        content = content,
    )
}
