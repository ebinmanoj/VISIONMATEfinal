package com.example.visionmate

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.visionmate.data.*
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented tests for [AuthRepository] — full auth flow with real Room DB + SharedPreferences.
 * Tests login, register, logout, session restore, and state management.
 */
@RunWith(AndroidJUnit4::class)
class AuthRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var userRepository: UserRepository
    private lateinit var authRepository: AuthRepository
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()

        // Clear SharedPreferences before each test
        context.getSharedPreferences("visionmate_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()

        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        userRepository = UserRepository(database.userDao())
        authRepository = AuthRepository(userRepository, context)
    }

    @After
    fun tearDown() {
        database.close()
        context.getSharedPreferences("visionmate_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Register
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun register_validInputs_returnsSuccess() = runTest {
        val result = authRepository.register("Test User", "test@example.com", "Pass123", "Pass123")
        assertTrue(result is AuthResult.Success)
        val user = (result as AuthResult.Success).user
        assertEquals("Test User", user.name) // trimmed but case preserved
        assertEquals("test@example.com", user.email)
    }

    @Test
    fun register_setsCurrentUser() = runTest {
        authRepository.register("Test User", "test@example.com", "Pass123", "Pass123")
        assertNotNull(authRepository.currentUser.value)
        assertEquals("test@example.com", authRepository.currentUser.value!!.email)
    }

    @Test
    fun register_invalidName_returnsError() = runTest {
        val result = authRepository.register("A", "test@example.com", "Pass123", "Pass123")
        assertTrue(result is AuthResult.Error)
        assertEquals("Name too short", (result as AuthResult.Error).message)
    }

    @Test
    fun register_passwordMismatch_returnsError() = runTest {
        val result = authRepository.register("Test User", "test@example.com", "Pass123", "Pass456")
        assertTrue(result is AuthResult.Error)
        assertEquals("Passwords do not match", (result as AuthResult.Error).message)
    }

    @Test
    fun register_duplicateEmail_returnsError() = runTest {
        authRepository.register("User One", "dup@example.com", "Pass123", "Pass123")
        authRepository.logout()

        val result = authRepository.register("User Two", "dup@example.com", "Pass456", "Pass456")
        assertTrue(result is AuthResult.Error)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Login
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun login_validCredentials_returnsSuccess() = runTest {
        authRepository.register("Test User", "test@example.com", "Pass123", "Pass123")
        authRepository.logout()

        val result = authRepository.login("test@example.com", "Pass123")
        assertTrue(result is AuthResult.Success)
        assertNotNull(authRepository.currentUser.value)
    }

    @Test
    fun login_wrongPassword_returnsError() = runTest {
        authRepository.register("Test User", "test@example.com", "Pass123", "Pass123")
        authRepository.logout()

        val result = authRepository.login("test@example.com", "Wrong123")
        assertTrue(result is AuthResult.Error)
        assertNull(authRepository.currentUser.value)
    }

    @Test
    fun login_invalidEmail_returnsValidationError() = runTest {
        val result = authRepository.login("bademail", "Pass123")
        assertTrue(result is AuthResult.Error)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Logout
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun logout_clearsCurrentUser() = runTest {
        authRepository.register("Test User", "test@example.com", "Pass123", "Pass123")
        assertTrue(authRepository.isLoggedIn())

        authRepository.logout()
        assertFalse(authRepository.isLoggedIn())
        assertNull(authRepository.currentUser.value)
    }

    @Test
    fun logout_clearsSharedPreferences() = runTest {
        authRepository.register("Test User", "test@example.com", "Pass123", "Pass123")
        authRepository.logout()

        val prefs = context.getSharedPreferences("visionmate_prefs", Context.MODE_PRIVATE)
        assertEquals(-1L, prefs.getLong("logged_in_user_id", -1L))
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Session Restore
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun restoreSession_afterLogin_restoresUser() = runTest {
        // Register then login — only login() persists user ID to SharedPreferences
        authRepository.register("Test User", "test@example.com", "Pass123", "Pass123")
        authRepository.logout()
        val loginResult = authRepository.login("test@example.com", "Pass123")
        assertTrue(loginResult is AuthResult.Success)
        val userId = authRepository.currentUser.value!!.id

        // Simulate fresh AuthRepository (like app restart) with SAME prefs and DB
        val freshAuthRepo = AuthRepository(userRepository, context)
        assertNull(freshAuthRepo.currentUser.value) // not yet restored

        freshAuthRepo.restoreSession()
        assertNotNull(freshAuthRepo.currentUser.value)
        assertEquals(userId, freshAuthRepo.currentUser.value!!.id)
    }

    @Test
    fun restoreSession_afterLogout_doesNotRestore() = runTest {
        authRepository.register("Test User", "test@example.com", "Pass123", "Pass123")
        authRepository.logout()

        val freshAuthRepo = AuthRepository(userRepository, context)
        freshAuthRepo.restoreSession()
        assertNull(freshAuthRepo.currentUser.value)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Update Current User
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun updateCurrentUser_emitsUpdatedUser() = runTest {
        authRepository.register("Test User", "test@example.com", "Pass123", "Pass123")
        val user = authRepository.currentUser.value!!

        val updated = user.copy(homeAddress = "123 Main St")
        authRepository.updateCurrentUser(updated)

        assertEquals("123 Main St", authRepository.currentUser.value!!.homeAddress)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // isLoggedIn
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun isLoggedIn_afterRegister_returnsTrue() = runTest {
        authRepository.register("Test User", "test@example.com", "Pass123", "Pass123")
        assertTrue(authRepository.isLoggedIn())
    }
}
