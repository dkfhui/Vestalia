package com.dkfhui.vestalia

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.dkfhui.vestalia.alerts.AlertNotifications
import com.dkfhui.vestalia.alerts.AlertService
import com.dkfhui.vestalia.alerts.waiting
import com.dkfhui.vestalia.cooks.CooksScreen
import com.dkfhui.vestalia.cooks.CooksState
import com.dkfhui.vestalia.cooks.shareGraph
import com.dkfhui.vestalia.live.AlertControls
import com.dkfhui.vestalia.live.LiveScreen
import com.dkfhui.vestalia.signin.SessionState
import com.dkfhui.vestalia.signin.SessionViewModel
import com.dkfhui.vestalia.signin.SignInScreen
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: SessionViewModel by viewModels()
    private val app get() = application as VestaliaApplication

    /** Whether Android is stopping the app's notifications, so alerts can't be heard. */
    private var notificationsBlocked by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val askToNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                checkNotifications()
            }
            val alerts by app.alerts.state.collectAsState()
            val lockScreen by app.lockScreen.on.collectAsState()
            val sessionState by viewModel.session.state.collectAsState()
            VestaliaTheme {
                when (val session = sessionState) {
                    SessionState.Starting -> Surface(Modifier.fillMaxSize()) {}
                    is SessionState.SignedOut -> SignInScreen(session, viewModel::signIn)
                    is SessionState.SignedIn -> {
                        val cooksState by session.cooks.state.collectAsState()
                        if (cooksState == CooksState.Closed) {
                            val liveState by session.monitor.state.collectAsState()
                            LiveScreen(
                                liveState,
                                onSignOut = viewModel::signOut,
                                onPastCooks = session.cooks::open,
                                alerts = AlertControls(
                                    alerts,
                                    onSet = { channel, target, unit, current ->
                                        AlertNotifications(this).cancelReached(channel)
                                        app.alerts.set(channel, target, unit, current)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    },
                                    onSetRange = { channel, low, high, byMargin, unit, current ->
                                        AlertNotifications(this).cancelReached(channel)
                                        app.alerts.setRange(channel, low, high, byMargin, unit, current)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    },
                                    onRemove = { channel ->
                                        AlertNotifications(this).cancelReached(channel)
                                        app.alerts.remove(channel)
                                    },
                                    notificationsBlocked = notificationsBlocked,
                                    onOpenNotificationSettings = ::openNotificationSettings,
                                    lockScreen = lockScreen,
                                    onLockScreen = { on ->
                                        app.lockScreen.set(on)
                                        if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    },
                                ),
                            )
                        } else {
                            BackHandler(onBack = session.cooks::back)
                            CooksScreen(
                                cooksState,
                                onBack = session.cooks::back,
                                onSelect = session.cooks::select,
                                onRetry = session.cooks::retry,
                                onShare = { cook, history -> shareGraph(this, cook, history) },
                            )
                        }
                    }
                }
            }
        }
        // The application fetches while the screen is visible, or while the alert service runs.
        // Android only lets the alert service start while the app is visible.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(app.alerts.state, app.lockScreen.on, viewModel.session.state) { alerts, lockScreen, session ->
                    (lockScreen || alerts.waiting().isNotEmpty()) && session is SessionState.SignedIn
                }.distinctUntilChanged().collect { if (it) AlertService.start(this@MainActivity) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        app.visible.value = true
    }

    override fun onResume() {
        super.onResume()
        checkNotifications()
    }

    override fun onStop() {
        // A rotation stops the screen only to start it again.
        if (!isChangingConfigurations) app.visible.value = false
        super.onStop()
    }

    private fun checkNotifications() {
        notificationsBlocked = !getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }

    private fun openNotificationSettings() {
        startActivity(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
        )
    }
}

@Composable
fun VestaliaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme(),
        content = content,
    )
}
