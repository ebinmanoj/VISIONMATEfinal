package com.example.visionmate

import com.example.visionmate.navigation.Screen
import org.junit.Assert.*
import org.junit.Test

/**
 * Unit tests for [Screen] enum — navigation route definitions.
 * Verifies all expected screens exist with correct route strings.
 * Runs on JVM.
 */
class NavigationScreenTest {

    @Test
    fun screen_allElevenValues_exist() {
        val screens = Screen.entries
        assertEquals(11, screens.size)
    }

    @Test
    fun screen_routeStrings_areCorrect() {
        assertEquals("login", Screen.Login.route)
        assertEquals("register", Screen.Register.route)
        assertEquals("home", Screen.Home.route)
        assertEquals("camera_stream", Screen.CameraStream.route)
        assertEquals("obstacle_detection", Screen.ObstacleDetection.route)
        assertEquals("ocr_text_recognition", Screen.OCRTextRecognition.route)
        assertEquals("gps_navigation", Screen.GPSNavigation.route)
        assertEquals("add_location", Screen.AddLocation.route)
        assertEquals("profile", Screen.Profile.route)
        assertEquals("profile_setup", Screen.ProfileSetup.route)
        assertEquals("onboarding", Screen.Onboarding.route)
    }

    @Test
    fun screen_routeStrings_areUnique() {
        val routes = Screen.entries.map { it.route }
        assertEquals(routes.size, routes.distinct().size)
    }

    @Test
    fun screen_enumNames_areUnique() {
        val names = Screen.entries.map { it.name }
        assertEquals(names.size, names.distinct().size)
    }

    @Test
    fun screen_valueOf_returnsCorrectScreen() {
        assertEquals(Screen.Login, Screen.valueOf("Login"))
        assertEquals(Screen.Home, Screen.valueOf("Home"))
        assertEquals(Screen.GPSNavigation, Screen.valueOf("GPSNavigation"))
        assertEquals(Screen.OCRTextRecognition, Screen.valueOf("OCRTextRecognition"))
    }
}
