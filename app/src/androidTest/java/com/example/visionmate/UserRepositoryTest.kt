package com.example.visionmate

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.visionmate.data.AppDatabase
import com.example.visionmate.data.User
import com.example.visionmate.data.UserRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented tests for [UserRepository] — business-logic layer over UserDao.
 * Uses a real in-memory Room database.
 */
@RunWith(AndroidJUnit4::class)
class UserRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: UserRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        repository = UserRepository(database.userDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun testUser(
        name: String = "Test User",
        email: String = "test@example.com",
        password: String = "Pass123"
    ) = User(name = name, email = email, password = password)

    // ═══════════════════════════════════════════════════════════════════════════
    // Register
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun register_newUser_returnsPositiveId() = runTest {
        val id = repository.register(testUser())
        assertTrue(id > 0)
    }

    @Test
    fun register_duplicateEmail_throwsIllegalArgumentException() = runTest {
        repository.register(testUser(email = "dup@example.com"))

        try {
            repository.register(testUser(name = "Another User", email = "dup@example.com"))
            fail("Expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertEquals("User with this email already exists", e.message)
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Login
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun login_validCredentials_returnsUser() = runTest {
        repository.register(testUser())

        val user = repository.login("test@example.com", "Pass123")
        assertNotNull(user)
        assertEquals("Test User", user!!.name)
    }

    @Test
    fun login_invalidCredentials_returnsNull() = runTest {
        repository.register(testUser())

        val user = repository.login("test@example.com", "WrongPass1")
        assertNull(user)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Update
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun updateUser_changesArePersisted() = runTest {
        val id = repository.register(testUser())
        val user = repository.getUserById(id)!!

        val updated = user.copy(homeAddress = "456 Oak Ave", hasCompletedProfile = true)
        repository.updateUser(updated)

        val retrieved = repository.getUserById(id)!!
        assertEquals("456 Oak Ave", retrieved.homeAddress)
        assertTrue(retrieved.hasCompletedProfile)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Get by Email / ID
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun getUserByEmail_returnsCorrectUser() = runTest {
        repository.register(testUser(email = "find@example.com"))

        val user = repository.getUserByEmail("find@example.com")
        assertNotNull(user)
        assertEquals("find@example.com", user!!.email)
    }
}
