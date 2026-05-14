package com.example.visionmate

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.visionmate.data.LocationDatabaseHelper
import com.example.visionmate.data.SavedLocation
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Instrumented tests for [LocationDatabaseHelper] — SQLite CRUD and search.
 * Tests run on-device since SQLiteOpenHelper requires Android Context.
 */
@RunWith(AndroidJUnit4::class)
class LocationDatabaseHelperTest {

    private lateinit var dbHelper: LocationDatabaseHelper

    @Before
    fun setUp() {
        // Use test context; each test gets a fresh database
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.deleteDatabase("saved_locations.db")
        dbHelper = LocationDatabaseHelper(context)
    }

    @After
    fun tearDown() {
        dbHelper.close()
    }

    private fun testLocation(
        name: String = "My Home",
        query: String = "home",
        lat: Double = 9.9312,
        lng: Double = 76.2673
    ) = SavedLocation(name = name, query = query, latitude = lat, longitude = lng)

    // ═══════════════════════════════════════════════════════════════════════════
    // Add Location
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun addLocation_returnsPositiveId() {
        val id = dbHelper.addLocation(testLocation())
        assertTrue("Expected positive ID, got $id", id > 0)
    }

    @Test
    fun addLocation_duplicateQuery_returnsNegativeOne() {
        dbHelper.addLocation(testLocation(query = "home"))
        val id = dbHelper.addLocation(testLocation(name = "Other Home", query = "home"))
        assertEquals(-1L, id)
    }

    @Test
    fun addLocation_queryStoredLowercase() {
        dbHelper.addLocation(testLocation(query = "MY OFFICE"))
        val found = dbHelper.findLocationByQuery("my office")
        assertNotNull(found)
        assertEquals("my office", found!!.query)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Get All Locations
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun getAllLocations_emptyDatabase_returnsEmptyList() {
        val locations = dbHelper.getAllLocations()
        assertTrue(locations.isEmpty())
    }

    @Test
    fun getAllLocations_multipleLocations_returnsAll() {
        dbHelper.addLocation(testLocation(name = "Home", query = "home"))
        dbHelper.addLocation(testLocation(name = "Office", query = "office", lat = 10.0, lng = 76.3))
        dbHelper.addLocation(testLocation(name = "Gym", query = "gym", lat = 9.95, lng = 76.28))

        val locations = dbHelper.getAllLocations()
        assertEquals(3, locations.size)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Find Location by Query
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun findLocationByQuery_exactMatch_returnsLocation() {
        dbHelper.addLocation(testLocation(name = "Home", query = "home"))

        val found = dbHelper.findLocationByQuery("home")
        assertNotNull(found)
        assertEquals("Home", found!!.name)
    }

    @Test
    fun findLocationByQuery_partialMatch_returnsLocation() {
        dbHelper.addLocation(testLocation(name = "My Office Building", query = "office"))

        val found = dbHelper.findLocationByQuery("off")
        assertNotNull(found)
        assertEquals("My Office Building", found!!.name)
    }

    @Test
    fun findLocationByQuery_caseInsensitive_returnsLocation() {
        dbHelper.addLocation(testLocation(name = "Home", query = "home"))

        val found = dbHelper.findLocationByQuery("HOME")
        assertNotNull(found)
        assertEquals("Home", found!!.name)
    }

    @Test
    fun findLocationByQuery_noMatch_returnsNull() {
        dbHelper.addLocation(testLocation(name = "Home", query = "home"))

        val found = dbHelper.findLocationByQuery("xyznonexistent")
        assertNull(found)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Delete Location
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun deleteLocation_existingId_returnsOne() {
        val id = dbHelper.addLocation(testLocation()).toInt()
        val deleted = dbHelper.deleteLocation(id)
        assertEquals(1, deleted)
    }

    @Test
    fun deleteLocation_nonExistentId_returnsZero() {
        val deleted = dbHelper.deleteLocation(9999)
        assertEquals(0, deleted)
    }

    @Test
    fun deleteLocation_removedFromGetAll() {
        val id = dbHelper.addLocation(testLocation(query = "home")).toInt()
        dbHelper.addLocation(testLocation(name = "Office", query = "office", lat = 10.0, lng = 76.3))

        dbHelper.deleteLocation(id)
        val locations = dbHelper.getAllLocations()
        assertEquals(1, locations.size)
        assertEquals("Office", locations[0].name)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Update Location
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun updateLocation_changesArePersisted() {
        val id = dbHelper.addLocation(testLocation(query = "home")).toInt()
        val allBefore = dbHelper.getAllLocations()
        val original = allBefore.first { it.id == id }

        val updated = original.copy(name = "Updated Home", latitude = 10.5)
        val rowsUpdated = dbHelper.updateLocation(updated)
        assertEquals(1, rowsUpdated)

        val found = dbHelper.findLocationByQuery("home")
        assertNotNull(found)
        assertEquals("Updated Home", found!!.name)
        assertEquals(10.5, found.latitude, 0.001)
    }
}
