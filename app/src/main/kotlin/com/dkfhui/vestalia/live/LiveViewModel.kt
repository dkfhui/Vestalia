package com.dkfhui.vestalia.live

import androidx.lifecycle.ViewModel

/** Keeps the readings across configuration changes such as rotation. */
class LiveViewModel : ViewModel() {
    val monitor = LiveMonitor(SampleTemperatureSource())
}
