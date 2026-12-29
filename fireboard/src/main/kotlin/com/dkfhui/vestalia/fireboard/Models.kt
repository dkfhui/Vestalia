@file:OptIn(ExperimentalSerializationApi::class)

package com.dkfhui.vestalia.fireboard

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

/** A FireBoard device on the signed-in account. */
@Serializable
data class Device(
    // The API docs write this as "UUID", while real responses use "uuid".
    @JsonNames("UUID") val uuid: String,
    val title: String = "",
    val channels: List<Channel> = emptyList(),
)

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
    val unit: TemperatureUnit?
        get() = when (degreeType) {
            1 -> TemperatureUnit.CELSIUS
            2 -> TemperatureUnit.FAHRENHEIT
            else -> null
        }
}

enum class TemperatureUnit { CELSIUS, FAHRENHEIT }
