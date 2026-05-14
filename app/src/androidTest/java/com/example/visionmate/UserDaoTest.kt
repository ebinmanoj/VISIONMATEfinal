package com.example.visionmate

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.visionmate.data.AppDatabase
import com.example.visionmate.data.User
import com.example.visionmate.data.UserDao
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented tests for [UserDao] — Room DAO operations.
 * Uses an in-memory database so tests are isolated and fast.
 */
@RunWith(AndroidJUnit4::class)
class UserDaoTest {

    private lateinit var database: AppDatabase
    private lateinit var userDao: UserDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
        userDao = database.userDao()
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
    // Insert & Retrieve
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun insertUser_andRetrieveByEmail() = runTest {
        val user = testUser()
        val id = userDao.register(user)
        assertTrue(id > 0)

        val retrieved = userDao.getUserByEmail("test@example.com")
        assertNotNull(retrieved)
        assertEquals("Test User", retrieved!!.name)
        assertEquals("test@example.com", retrieved.email)
    }

    @Test
    fun insertUser_andRetrieveById() = runTest {
        val user = testUser()
        val id = userDao.register(user)

        val retrieved = userDao.getUserById(id)
        assertNotNull(retrieved)
        assertEquals(id, retrieved!!.id)
        assertEquals("Test User", retrieved.name)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Login
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun login_correctCredentials_returnsUser() = runTest {
        userDao.register(testUser())

        val result = userDao.login("test@example.com", "Pass123")
        assertNotNull(result)
        assertEquals("Test User", result!!.name)
    }

    @Test
    fun login_wrongPassword_returnsNull() = runTest {
        userDao.register(testUser())

        val result = userDao.login("test@example.com", "WrongPass1")
        assertNull(result)
    }

    @Test
    fun login_nonExistentEmail_returnsNull() = runTest {
        userDao.register(testUser())

        val result = userDao.login("nobody@example.com", "Pass123")
        assertNull(result)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Update
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun updateUser_changesArePersisted() = runTest {
        val id = userDao.register(testUser())
        val user = userDao.getUserById(id)!!

        val updated = user.copy(
            homeAddress = "123 Main St",
            emergencyContactName = "Jane Doe",
            emergencyContactPhone = "+1234567890",
            hasCompletedProfile = true
        )
        val rowsUpdated = userDao.updateUser(updated)
        assertEquals(1, rowsUpdated)

        val retrieved = userDao.getUserById(id)!!
        assertEquals("123 Main St", retrieved.homeAddress)
        assertEquals("Jane Doe", retrieved.emergencyContactName)
        assertEquals("+1234567890", retrieved.emergencyContactPhone)
        assertTrue(retrieved.hasCompletedProfile)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Get by Email — not found
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun getUserByEmail_nonExistent_returnsNull() = runTest {
        val result = userDao.getUserByEmail("nobody@example.com")
        assertNull(result)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Get All Users (Flow)
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun getAllUsers_emptyDatabase_returnsEmptyList() = runTest {
        val users = userDao.getAllUsers().first()
        assertTrue(users.isEmpty())
    }

    @Test
    fun getAllUsers_multipleUsers_returnsAll() = runTest {
        userDao.register(testUser(name = "Alice", email = "alice@test.com"))
        userDao.register(testUser(name = "Bob", email = "bob@test.com"))
        userDao.register(testUser(name = "Charlie", email = "charlie@test.com"))

        val users = userDao.getAllUsers().first()
        assertEquals(3, users.size)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Multiple inserts — auto-increment IDs
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun register_multipleUsers_assignsUniqueIds() = runTest {
        val id1 = userDao.register(testUser(email = "user1@test.com"))
        val id2 = userDao.register(testUser(email = "user2@test.com"))
        val id3 = userDao.register(testUser(email = "user3@test.com"))

        assertTrue(id1 > 0)
        assertTrue(id2 > id1)
        assertTrue(id3 > id2)
    }
}
