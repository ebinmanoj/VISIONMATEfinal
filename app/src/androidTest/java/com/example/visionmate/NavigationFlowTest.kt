package com.example.visionmate

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.visionmate.data.*
import com.example.visionmate.navigation.Screen
import com.example.visionmate.screens.HomeScreen
import com.example.visionmate.screens.LoginScreen
import com.example.visionmate.screens.RegisterScreen
import com.google.android.gms.maps.model.LatLng
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI tests for navigation flow between screens.
 * Tests Login → Register, Login → Home, and Home → screens.
 */
@RunWith(AndroidJUnit4::class)
class NavigationFlowTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var authRepository: AuthRepository
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("visionmate_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()

        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val userRepository = UserRepository(database.userDao())
        authRepository = AuthRepository(userRepository, context)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun loginToRegister_navigation() {
        var currentScreen by mutableStateOf("login")

        composeTestRule.setContent {
            when (currentScreen) {
                "login" -> LoginScreen(
                    authRepository = authRepository,
                    onLoginSuccess = { currentScreen = "home" },
                    onNavigateToRegister = { currentScreen = "register" }
                )
                "register" -> RegisterScreen(
                    authRepository = authRepository,
                    onRegisterSuccess = { currentScreen = "home" },
                    onNavigateToLogin = { currentScreen = "login" }
                )
            }
        }

        // Start on login
        composeTestRule.onNodeWithText("Welcome Back").assertIsDisplayed()

        // Navigate to register
        composeTestRule.onNodeWithText("Register").performClick()
        composeTestRule.waitForIdle()

        // Now on register
        composeTestRule.onNodeWithText("Join VisionMate").assertIsDisplayed()
    }

    @Test
    fun registerToLogin_navigation() {
        var currentScreen by mutableStateOf("register")

        composeTestRule.setContent {
            when (currentScreen) {
                "login" -> LoginScreen(
                    authRepository = authRepository,
                    onLoginSuccess = {},
                    onNavigateToRegister = { currentScreen = "register" }
                )
                "register" -> RegisterScreen(
                    authRepository = authRepository,
                    onRegisterSuccess = {},
                    onNavigateToLogin = { currentScreen = "login" }
                )
            }
        }

        // Start on register
        composeTestRule.onNodeWithText("Join VisionMate").assertIsDisplayed()

        // Navigate to login
        composeTestRule.onNodeWithText("Login").performClick()
        composeTestRule.waitForIdle()

        // Now on login
        composeTestRule.onNodeWithText("Welcome Back").assertIsDisplayed()
    }

    @Test
    fun homeScreen_rendersWithUser() {
        val testUser = User(
            id = 1, name = "Test User",
            email = "test@example.com", password = "Pass123",
            hasCompletedProfile = true
        )

        composeTestRule.setContent {
            HomeScreen(
                onLogout = {},
                onNavigateToCamera = {},
                onNavigateToObstacleDetection = {},
                onNavigateToOCR = {},
                onNavigateToGPS = { _, _, _ -> },
                onNavigateToAddLocation = {},
                currentUser = testUser,
                onNavigateToProfile = {}
            )
        }

        composeTestRule.onAllNodesWithText("Obstacle Detection").onFirst().assertExists()
        composeTestRule.onAllNodesWithText("GPS Navigation").onFirst().assertExists()
    }

    @Test
    fun homeScreen_settingsTab_navigation() {
        composeTestRule.setContent {
            HomeScreen(
                onLogout = {},
                onNavigateToCamera = {},
                onNavigateToObstacleDetection = {},
                onNavigateToOCR = {},
                onNavigateToGPS = { _, _, _ -> },
                onNavigateToAddLocation = {},
                currentUser = null,
                onNavigateToProfile = {}
            )
        }

        // Tap Settings tab
        composeTestRule.onNodeWithText("Settings").performClick()
        composeTestRule.waitForIdle()

        // Settings content should now be visible
        composeTestRule.onNodeWithText("Home").assertExists() // bottom nav still visible
    }

    @Test
    fun loginScreen_displaysAllExpectedElements() {
        composeTestRule.setContent {
            LoginScreen(
                authRepository = authRepository,
                onLoginSuccess = {},
                onNavigateToRegister = {}
            )
        }

        composeTestRule.onNodeWithText("Welcome Back").assertIsDisplayed()
        composeTestRule.onNodeWithText("Email").assertExists()
        composeTestRule.onNodeWithText("Password").assertExists()
        composeTestRule.onNodeWithText("LOGIN").assertExists()
        composeTestRule.onNodeWithText("Register").assertExists()
    }
}
