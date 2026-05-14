package com.example.visionmate

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.visionmate.data.*
import com.example.visionmate.screens.LoginScreen
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Compose UI tests for [LoginScreen].
 * Tests rendering, field interaction, validation, and navigation callbacks.
 */
@RunWith(AndroidJUnit4::class)
class LoginScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var database: AppDatabase
    private lateinit var authRepository: AuthRepository
    private lateinit var context: Context

    private var loginSuccessCalled = false
    private var navigateToRegisterCalled = false

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("visionmate_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()

        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val userRepository = UserRepository(database.userDao())
        authRepository = AuthRepository(userRepository, context)

        loginSuccessCalled = false
        navigateToRegisterCalled = false
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun setContent() {
        composeTestRule.setContent {
            LoginScreen(
                authRepository = authRepository,
                onLoginSuccess = { loginSuccessCalled = true },
                onNavigateToRegister = { navigateToRegisterCalled = true }
            )
        }
    }

    @Test
    fun loginScreen_displaysWelcomeText() {
        setContent()
        composeTestRule.onNodeWithText("Welcome Back").assertIsDisplayed()
        composeTestRule.onNodeWithText("Sign in to your account").assertIsDisplayed()
    }

    @Test
    fun loginScreen_emailFieldExists() {
        setContent()
        composeTestRule.onNodeWithText("Email").assertExists()
    }

    @Test
    fun loginScreen_passwordFieldExists() {
        setContent()
        composeTestRule.onNodeWithText("Password").assertExists()
    }

    @Test
    fun loginScreen_loginButtonExists() {
        setContent()
        composeTestRule.onNodeWithText("LOGIN").assertExists()
        composeTestRule.onNodeWithText("LOGIN").assertIsEnabled()
    }

    @Test
    fun loginScreen_registerLinkExists() {
        setContent()
        composeTestRule.onNodeWithText("Register").assertExists()
    }

    @Test
    fun loginScreen_emptyFields_showsError() {
        setContent()
        composeTestRule.onNodeWithText("LOGIN").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Please fill in all fields").assertIsDisplayed()
    }

    @Test
    fun loginScreen_registerLink_triggersCallback() {
        setContent()
        composeTestRule.onNodeWithText("Register").performClick()
        composeTestRule.waitForIdle()
        assert(navigateToRegisterCalled)
    }

    @Test
    fun loginScreen_passwordVisibilityToggle_exists() {
        setContent()
        composeTestRule.onNodeWithContentDescription("Show password").assertExists()
    }
}
