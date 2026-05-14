package com.example.visionmate

import com.example.visionmate.service.VisionMode
import com.example.visionmate.service.VoiceCommandParser
import com.example.visionmate.service.VoiceCommandResult
import org.junit.Assert.*
import org.junit.Test

/**
 * Unit tests for [VoiceCommandParser.parse].
 * Tests all command patterns: navigation, mode switching, camera, and unrecognized.
 * Runs on JVM — does not use LocationDatabaseHelper (passed as null).
 */
class VoiceCommandParserTest {

    // ═══════════════════════════════════════════════════════════════════════════
    // Navigation commands — hardcoded Kerala locations
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun parse_navigateToKaloor_returnsNavigateTo() {
        val result = VoiceCommandParser.parse("i need to go to kaloor")
        assertTrue(result is VoiceCommandResult.NavigateTo)
        val navigateTo = result as VoiceCommandResult.NavigateTo
        assertEquals("kaloor", navigateTo.name)
        assertEquals(9.9816, navigateTo.latLng.latitude, 0.001)
        assertEquals(76.2999, navigateTo.latLng.longitude, 0.001)
    }

    @Test
    fun parse_navigateToVytila_returnsNavigateTo() {
        val result = VoiceCommandParser.parse("i need to go to vytila")
        assertTrue(result is VoiceCommandResult.NavigateTo)
        val navigateTo = result as VoiceCommandResult.NavigateTo
        assertEquals(9.9902, navigateTo.latLng.latitude, 0.001)
    }

    @Test
    fun parse_navigateToKochi_returnsNavigateTo() {
        val result = VoiceCommandParser.parse("i need to go to kochi")
        assertTrue(result is VoiceCommandResult.NavigateTo)
        val navigateTo = result as VoiceCommandResult.NavigateTo
        assertEquals(9.9312, navigateTo.latLng.latitude, 0.001)
        assertEquals(76.2673, navigateTo.latLng.longitude, 0.001)
    }

    @Test
    fun parse_navigateToFortKochi_returnsNavigateTo() {
        val result = VoiceCommandParser.parse("i need to go to fort kochi")
        assertTrue(result is VoiceCommandResult.NavigateTo)
        val navigateTo = result as VoiceCommandResult.NavigateTo
        assertEquals(9.9656, navigateTo.latLng.latitude, 0.001)
    }

    @Test
    fun parse_navigateToUnknownLocation_returnsLocationNotFound() {
        val result = VoiceCommandParser.parse("i need to go to timbuktu", null)
        assertTrue(result is VoiceCommandResult.LocationNotFound)
        assertEquals("timbuktu", (result as VoiceCommandResult.LocationNotFound).query)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // OCR mode commands
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun parse_enableOcr_returnsSwitchModeOCR() {
        val result = VoiceCommandParser.parse("enable ocr")
        assertTrue(result is VoiceCommandResult.SwitchMode)
        assertEquals(VisionMode.OCR_TEXT_RECOGNITION, (result as VoiceCommandResult.SwitchMode).mode)
    }

    @Test
    fun parse_startOcr_returnsSwitchModeOCR() {
        val result = VoiceCommandParser.parse("start ocr")
        assertTrue(result is VoiceCommandResult.SwitchMode)
        assertEquals(VisionMode.OCR_TEXT_RECOGNITION, (result as VoiceCommandResult.SwitchMode).mode)
    }

    @Test
    fun parse_ocrDetection_returnsSwitchModeOCR() {
        val result = VoiceCommandParser.parse("ocr detection")
        assertTrue(result is VoiceCommandResult.SwitchMode)
        assertEquals(VisionMode.OCR_TEXT_RECOGNITION, (result as VoiceCommandResult.SwitchMode).mode)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Obstacle detection commands
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun parse_enableObstacle_returnsSwitchModeObstacle() {
        val result = VoiceCommandParser.parse("enable obstacle")
        assertTrue(result is VoiceCommandResult.SwitchMode)
        assertEquals(VisionMode.OBSTACLE_DETECTION, (result as VoiceCommandResult.SwitchMode).mode)
    }

    @Test
    fun parse_objectDetection_returnsSwitchModeObstacle() {
        val result = VoiceCommandParser.parse("object detection")
        assertTrue(result is VoiceCommandResult.SwitchMode)
        assertEquals(VisionMode.OBSTACLE_DETECTION, (result as VoiceCommandResult.SwitchMode).mode)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // GPS navigation commands
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun parse_enableGps_returnsSwitchModeGPS() {
        val result = VoiceCommandParser.parse("enable gps")
        assertTrue(result is VoiceCommandResult.SwitchMode)
        assertEquals(VisionMode.GPS_NAVIGATION, (result as VoiceCommandResult.SwitchMode).mode)
    }

    @Test
    fun parse_navigation_returnsSwitchModeGPS() {
        val result = VoiceCommandParser.parse("navigation")
        assertTrue(result is VoiceCommandResult.SwitchMode)
        assertEquals(VisionMode.GPS_NAVIGATION, (result as VoiceCommandResult.SwitchMode).mode)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Camera commands
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun parse_enableCamera_returnsOpenCamera() {
        val result = VoiceCommandParser.parse("enable camera")
        assertTrue(result is VoiceCommandResult.OpenCamera)
    }

    @Test
    fun parse_monitorCamera_returnsOpenCamera() {
        val result = VoiceCommandParser.parse("monitor camera")
        assertTrue(result is VoiceCommandResult.OpenCamera)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Unrecognized commands
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun parse_randomText_returnsUnrecognized() {
        val result = VoiceCommandParser.parse("hello good morning")
        assertTrue(result is VoiceCommandResult.Unrecognized)
        assertEquals("hello good morning", (result as VoiceCommandResult.Unrecognized).command)
    }

    @Test
    fun parse_emptyString_returnsUnrecognized() {
        val result = VoiceCommandParser.parse("")
        assertTrue(result is VoiceCommandResult.Unrecognized)
    }
}
