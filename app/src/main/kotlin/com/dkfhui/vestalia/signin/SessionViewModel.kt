package com.dkfhui.vestalia.signin

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dkfhui.vestalia.VestaliaApplication
import kotlinx.coroutines.launch

/** Lets a sign-in carry on when the phone is rotated. */
class SessionViewModel(application: Application) : AndroidViewModel(application) {
    val session = (application as VestaliaApplication).session
    private val alerts = (application as VestaliaApplication).alerts
    private val lockScreen = (application as VestaliaApplication).lockScreen

    init {
        viewModelScope.launch { session.restore() }
    }

    fun signIn(username: String, password: String) {
        viewModelScope.launch { session.signIn(username, password) }
    }

    fun signOut() {
        alerts.clear()
        lockScreen.set(false)
        viewModelScope.launch { session.signOut() }
    }
}
