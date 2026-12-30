package com.dkfhui.vestalia

import android.app.Application
import com.dkfhui.vestalia.alerts.LockScreenSetting
import com.dkfhui.vestalia.alerts.PreferencesAlertStore
import com.dkfhui.vestalia.alerts.ProbeAlerts
import com.dkfhui.vestalia.alerts.waiting
import com.dkfhui.vestalia.fireboard.FireboardClient
import com.dkfhui.vestalia.signin.EncryptedTokenStore
import com.dkfhui.vestalia.signin.Session
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class VestaliaApplication : Application() {
    /** Lives as long as the app, because Fireboard's call limit applies across screens. */
    val session by lazy { Session(FireboardClient(), EncryptedTokenStore(this)) }

    val alerts by lazy { ProbeAlerts(PreferencesAlertStore(this)) }

    val lockScreen by lazy { LockScreenSetting(this) }

    /** Whether the app is on screen. */
    val visible = MutableStateFlow(false)

    /** Whether [com.dkfhui.vestalia.alerts.AlertService] is running. */
    val watching = MutableStateFlow(false)

    override fun onCreate() {
        super.onCreate()
        val scope = MainScope()
        val alertsOn = alerts.state.map { it.waiting().isNotEmpty() }
            .stateIn(scope, SharingStarted.Eagerly, alerts.state.value.waiting().isNotEmpty())
        // One place fetches, so the screen and the alerts share the call limit.
        scope.launch {
            combine(visible, watching) { visible, watching -> visible || watching }
                .distinctUntilChanged()
                .collectLatest { if (it) session.run(alertsOn) }
        }
    }
}
