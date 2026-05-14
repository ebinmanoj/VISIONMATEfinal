package com.example.visionmate

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.visionmate.data.AppDatabase
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented tests for [AppDatabase] — database creation and access.
 * Uses an in-memory database.
 */
@RunWith(AndroidJUnit4::class)
class AppDatabaseTest {

    private lateinit var database: AppDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun database_creates_successfully() {
        assertNotNull(database)
        // Force DB open via openHelper (Room is lazily initialized)
        database.openHelper.writableDatabase
        assertTrue(database.isOpen)
    }

    @Test
    fun database_userDao_returnsNonNull() {
        val userDao = database.userDao()
        assertNotNull(userDao)
    }

    @Test
    fun database_isOpen_afterCreation() {
        // Force DB open via openHelper
        database.openHelper.writableDatabase
        assertTrue(database.isOpen)
        database.close()
        assertFalse(database.isOpen)
    }
}
