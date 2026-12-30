package com.dkfhui.vestalia.alerts

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Whether to keep temperatures on the lock screen when no alert is waiting. */
class LockScreenSetting(context: Context) {
    private val preferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val mutableOn = MutableStateFlow(preferences.getBoolean(KEY, false))
    val on: StateFlow<Boolean> = mutableOn

    fun set(on: Boolean) {
        preferences.edit().putBoolean(KEY, on).apply()
        mutableOn.value = on
    }

    private companion object {
        const val KEY = "lock_screen"
    }
}
