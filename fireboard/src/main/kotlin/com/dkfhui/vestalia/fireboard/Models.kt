@file:OptIn(ExperimentalSerializationApi::class)

package com.dkfhui.vestalia.fireboard

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** A FireBoard device on the signed-in account. */
@Serializable
data class Device(
    // The API docs write this as "UUID", while real responses use "uuid".
    @JsonNames("UUID") val uuid: String,
    val title: String = "",
    val channels: List<Channel> = emptyList(),
    // Neither of these is in the API docs, but the device list has them in practice.
    @SerialName("last_battery_reading") private val lastBatteryReading: Double? = null,
    @SerialName("device_log") private val deviceLog: DeviceLog? = null,
) {
    /** How full the battery is, from 0 to 1, or null if FireBoard doesn't say. */
    val battery: Double? get() = (deviceLog?.batteryFraction ?: lastBatteryReading)?.takeIf { it in 0.0..1.05 }
}

@Serializable
data class DeviceLog(@SerialName("vBattPer") val batteryFraction: Double? = null)

/** A probe channel on a device. */
@Serializable
data class Channel(
    @SerialName("channel") val number: Int,
    @SerialName("channel_label") val label: String? = null,
    val enabled: Boolean = true,
)

/** The latest reading of one channel. */
@Serializable
data class Temperature(
    val channel: Int,
    @SerialName("temp") val value: Double,
    @SerialName("degreetype") val degreeType: Int,
    /** ISO 8601 timestamp, as sent by FireBoard. */
    val created: String? = null,
) {
    /** Null if FireBoard sends a degree type that its docs don't list. */
    val unit: TemperatureUnit? get() = unitOf(degreeType)
}

/** A cook recorded by FireBoard, which also starts sessions by itself. */
@Serializable
data class CookSession(
    val id: Long,
    val title: String = "",
    /** ISO 8601 timestamp, as sent by FireBoard. */
    @SerialName("start_time") val startTime: String? = null,
    @SerialName("end_time") val endTime: String? = null,
    // Not in the API docs, but the session list has it in practice.
    @SerialName("device_ids") val deviceIds: List<String> = emptyList(),
    val devices: List<SessionDevice> = emptyList(),
) {
    /** False only when the session names its devices and this isn't one of them. */
    fun mayInclude(deviceUuid: String): Boolean {
        val uuids = deviceIds + devices.mapNotNull { it.uuid }
        return uuids.isEmpty() || deviceUuid in uuids
    }
}

@Serializable
data class SessionDevice(@JsonNames("UUID") val uuid: String? = null)

/** The temperatures of one channel during a session. */
@Serializable
data class ChartSeries(
    @SerialName("device") val deviceUuid: String,
    val label: String? = null,
    @SerialName("degreetype") val degreeType: Int? = null,
    /** Unix timestamps in seconds. */
    @SerialName("x") val times: List<Double> = emptyList(),
    /** The temperature at each of [times]. */
    @SerialName("y") val values: List<Double?> = emptyList(),
    // Not in the API docs. Seen both as a number and as a string.
    @SerialName("channel_id") private val channelId: JsonPrimitive? = null,
) {
    /** May not be a channel number of the device, so check it before use. */
    val channel: Int? get() = channelId?.contentOrNull?.toIntOrNull()

    /** Null if FireBoard sends a degree type that its docs don't list. */
    val unit: TemperatureUnit? get() = unitOf(degreeType)
}

private fun unitOf(degreeType: Int?): TemperatureUnit? = when (degreeType) {
    1 -> TemperatureUnit.CELSIUS
    2 -> TemperatureUnit.FAHRENHEIT
    else -> null
}

enum class TemperatureUnit { CELSIUS, FAHRENHEIT }
