package com.example.visionmate.service

import android.content.Context
import android.util.Log
import com.example.visionmate.data.LocationDatabaseHelper
import com.google.android.gms.maps.model.LatLng

/** Parses free-form voice commands into a [VoiceCommandResult]. */
object VoiceCommandParser {

    private const val TAG = "VoiceCommandParser"

    /** Hard-coded Kochi-area landmarks for instant lookup. */
    private val keralaLocations = mapOf(
        "kaloor" to LatLng(9.9816, 76.2999),
        "vytila" to LatLng(9.9902, 76.3113),
        "mg road" to LatLng(9.9831, 76.2847),
        "ernakulam" to LatLng(9.9702, 76.2761),
        "ernakulam south" to LatLng(9.9702, 76.2761),
        "ernakulam north" to LatLng(9.9882, 76.3055),
        "kochi" to LatLng(9.9312, 76.2673),
        "fort kochi" to LatLng(9.9656, 76.2413),
        "maradu" to LatLng(9.9594, 76.3293),
        "tripunithura" to LatLng(9.9402, 76.3529),
        "kalamassery" to LatLng(10.0445, 76.3223)
    )

    fun parse(command: String, databaseHelper: LocationDatabaseHelper? = null): VoiceCommandResult {
        return when {
            command.contains("i need to go to") -> {
                val query = command.substringAfter("i need to go to").trim()

                keralaLocations[query.lowercase()]?.let { latLng ->
                    return VoiceCommandResult.NavigateTo(query, latLng)
                }

                databaseHelper?.findLocationByQuery(query)?.let { saved ->
                    return VoiceCommandResult.NavigateTo(
                        saved.name,
                        LatLng(saved.latitude, saved.longitude)
                    )
                }

                VoiceCommandResult.LocationNotFound(query)
            }

            command.contains("enable ocr") || command.contains("start ocr") ||
            command.contains("ocr detection") -> {
                VoiceCommandResult.SwitchMode(VisionMode.OCR_TEXT_RECOGNITION)
            }

            command.contains("enable obstacle") || command.contains("start obstacle") ||
            command.contains("obstacle detection") || command.contains("enable object") ||
            command.contains("start object") || command.contains("object detection") -> {
                VoiceCommandResult.SwitchMode(VisionMode.OBSTACLE_DETECTION)
            }

            command.contains("enable gps") || command.contains("start gps") ||
            command.contains("navigation") -> {
                VoiceCommandResult.SwitchMode(VisionMode.GPS_NAVIGATION)
            }

            command.contains("enable camera") || command.contains("start camera") ||
            command.contains("monitor camera") -> {
                VoiceCommandResult.OpenCamera
            }

            else -> VoiceCommandResult.Unrecognized(command)
        }
    }
}

sealed class VoiceCommandResult {
    data class NavigateTo(val name: String, val latLng: LatLng) : VoiceCommandResult()
    data class SwitchMode(val mode: VisionMode) : VoiceCommandResult()
    data object OpenCamera : VoiceCommandResult()
    data class LocationNotFound(val query: String) : VoiceCommandResult()
    data class Unrecognized(val command: String) : VoiceCommandResult()
}
