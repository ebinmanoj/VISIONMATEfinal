package com.example.visionmate

import com.example.visionmate.data.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.*

/**
 * Unit tests for [AuthRepository] validation logic.
 * Uses a mocked [UserRepository] to isolate validation from DB.
 * Runs on JVM with coroutines-test.
 */
class AuthRepositoryLogicTest {

    private lateinit var mockUserDao: UserDao
    private lateinit var userRepository: UserRepository

    @Before
    fun setUp() {
        mockUserDao = mock()
        userRepository = UserRepository(mockUserDao)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Login validation (before DB is reached)
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun login_invalidEmail_returnsValidationError() = runTest {
        // Validation happens in AuthRepository but we test ValidationUtils path here
        val result = ValidationUtils.validateEmail("bademail")
        assertFalse(result.isValid)
    }

    @Test
    fun login_invalidPassword_returnsValidationError() = runTest {
        val result = ValidationUtils.validatePassword("123")
        assertFalse(result.isValid)
    }

    @Test
    fun login_validCredentials_daoReturnsUser() = runTest {
        val user = User(id = 1, name = "Test", email = "test@example.com", password = "Pass123")
        whenever(mockUserDao.login("test@example.com", "Pass123")).thenReturn(user)

        val result = userRepository.login("test@example.com", "Pass123")
        assertNotNull(result)
        assertEquals("Test", result?.name)
    }

    @Test
    fun login_wrongPassword_daoReturnsNull() = runTest {
        whenever(mockUserDao.login("test@example.com", "wrong")).thenReturn(null)

        val result = userRepository.login("test@example.com", "wrong")
        assertNull(result)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Register validation
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun register_invalidName_failsValidation() = runTest {
        val result = ValidationUtils.validateName("A") // too short
        assertFalse(result.isValid)
    }

    @Test
    fun register_passwordMismatch_failsValidation() = runTest {
        val result = ValidationUtils.validateConfirmPassword("Pass123", "Pass456")
        assertFalse(result.isValid)
    }

    @Test
    fun register_duplicateEmail_throwsException() = runTest {
        val existingUser = User(id = 1, name = "Existing", email = "dup@example.com", password = "Pass123")
        whenever(mockUserDao.getUserByEmail("dup@example.com")).thenReturn(existingUser)

        try {
            userRepository.register(User(name = "New", email = "dup@example.com", password = "Pass123"))
            fail("Expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertEquals("User with this email already exists", e.message)
        }
    }

    @Test
    fun register_newUser_daoInsertCalled() = runTest {
        whenever(mockUserDao.getUserByEmail("new@example.com")).thenReturn(null)
        whenever(mockUserDao.register(any())).thenReturn(5L)

        val user = User(name = "New User", email = "new@example.com", password = "Pass123")
        val result = userRepository.register(user)
        assertEquals(5L, result)
        verify(mockUserDao).register(any())
    }
}
