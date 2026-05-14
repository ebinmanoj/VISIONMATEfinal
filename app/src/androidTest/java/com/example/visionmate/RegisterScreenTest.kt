package com.example.visionmate

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.visionmate.data.*
import com.example.visionmate.screens.RegisterScreen
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI tests for [RegisterScreen].
 * Tests field rendering, validation, and navigation callbacks.
 */
@RunWith(AndroidJUnit4::class)
class RegisterScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var authRepository: AuthRepository
    private lateinit var context: Context

    private var registerSuccessCalled = false
    private var navigateToLoginCalled = false

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("visionmate_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()

        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val userRepository = UserRepository(database.userDao())
        authRepository = AuthRepository(userRepository, context)

        registerSuccessCalled = false
        navigateToLoginCalled = false
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun setContent() {
        composeTestRule.setContent {
            RegisterScreen(
                authRepository = authRepository,
                onRegisterSuccess = { registerSuccessCalled = true },
                onNavigateToLogin = { navigateToLoginCalled = true }
            )
        }
    }

    @Test
    fun registerScreen_displaysJoinText() {
        setContent()
        composeTestRule.onNodeWithText("Join VisionMate").assertIsDisplayed()
    }

    @Test
    fun registerScreen_nameFieldExists() {
        setContent()
        composeTestRule.onNodeWithText("Full Name").assertExists()
    }

    @Test
    fun registerScreen_emailFieldExists() {
        setContent()
        composeTestRule.onNodeWithText("Email").assertExists()
    }

    @Test
    fun registerScreen_passwordFieldExists() {
        setContent()
        composeTestRule.onNodeWithText("Password").assertExists()
    }

    @Test
    fun registerScreen_confirmPasswordFieldExists() {
        setContent()
        composeTestRule.onNodeWithText("Confirm Password").assertExists()
    }

    @Test
    fun registerScreen_createAccountButtonExists() {
        setContent()
        composeTestRule.onNodeWithText("CREATE ACCOUNT").assertExists()
        composeTestRule.onNodeWithText("CREATE ACCOUNT").assertIsEnabled()
    }

    @Test
    fun registerScreen_emptyFields_showsError() {
        setContent()
        composeTestRule.onNodeWithText("CREATE ACCOUNT").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Please fill in all fields").assertIsDisplayed()
    }

    @Test
    fun registerScreen_loginLink_triggersCallback() {
        setContent()
        composeTestRule.onNodeWithText("Login").performClick()
        composeTestRule.waitForIdle()
        assert(navigateToLoginCalled)
    }
}
