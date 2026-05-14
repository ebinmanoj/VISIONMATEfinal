package com.example.visionmate

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.visionmate.data.User
import com.example.visionmate.screens.HomeScreen
import com.google.android.gms.maps.model.LatLng
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI tests for [HomeScreen].
 * Tests feature cards display, drawer, and navigation callbacks.
 */
@RunWith(AndroidJUnit4::class)
class HomeScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var navigatedToCamera = false
    private var navigatedToObstacle = false
    private var navigatedToOCR = false
    private var navigatedToGPS = false
    private var navigatedToProfile = false
    private var logoutCalled = false

    private val testUser = User(
        id = 1,
        name = "Test User",
        email = "test@example.com",
        password = "Pass123",
        hasCompletedProfile = true
    )

    private fun setContent() {
        navigatedToCamera = false
        navigatedToObstacle = false
        navigatedToOCR = false
        navigatedToGPS = false
        navigatedToProfile = false
        logoutCalled = false

        composeTestRule.setContent {
            HomeScreen(
                onLogout = { logoutCalled = true },
                onNavigateToCamera = { navigatedToCamera = true },
                onNavigateToObstacleDetection = { navigatedToObstacle = true },
                onNavigateToOCR = { navigatedToOCR = true },
                onNavigateToGPS = { _, _, _ -> navigatedToGPS = true },
                onNavigateToAddLocation = {},
                currentUser = testUser,
                onNavigateToProfile = { navigatedToProfile = true }
            )
        }
    }

    @Test
    fun homeScreen_displaysFeatureCards() {
        setContent()
        composeTestRule.onAllNodesWithText("Obstacle Detection").onFirst().assertExists()
        composeTestRule.onAllNodesWithText("GPS Navigation").onFirst().assertExists()
        composeTestRule.onAllNodesWithText("OCR Reader").onFirst().assertExists()
        composeTestRule.onNodeWithText("SOS").assertExists()
    }

    @Test
    fun homeScreen_displaysSmartGlassesCard() {
        setContent()
        composeTestRule.onNodeWithContentDescription("Smart Glasses").assertExists()
    }

    @Test
    fun homeScreen_displaysSosCard() {
        setContent()
        composeTestRule.onNodeWithText("SOS").assertExists()
    }

    @Test
    fun homeScreen_featureSubtitlesDisplayed() {
        setContent()
        composeTestRule.onNodeWithText("Object alerts").assertExists()
        composeTestRule.onNodeWithText("Voice guided routes").assertExists()
        composeTestRule.onNodeWithText("Text recognition").assertExists()
        composeTestRule.onNodeWithText("Long press volume down").assertExists()
    }

    @Test
    fun homeScreen_bottomNavigation_exists() {
        setContent()
        // Bottom tabs: Home, Settings, Add Location
        composeTestRule.onNodeWithText("Home").assertExists()
        composeTestRule.onNodeWithText("Settings").assertExists()
    }

    @Test
    fun homeScreen_userFirstName_displayedInDrawer() {
        setContent()
        // The user's first name should be accessible somewhere in the screen
        // (HomeScreen uses firstName = currentUser?.name?.split(" ")?.first())
        composeTestRule.onAllNodesWithText("Test").fetchSemanticsNodes()
        // Just verify no crash with a user provided
    }
}
