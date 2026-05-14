package com.example.visionmate.data

/** A user-defined GPS shortcut location, persisted via [LocationDatabaseHelper]. */
data class SavedLocation(
    val id: Int = 0,
    val name: String,
    val query: String, // Spoken keyword alias, e.g. "home", "office"
    val latitude: Double,
    val longitude: Double,
    val createdAt: Long = System.currentTimeMillis()
)
