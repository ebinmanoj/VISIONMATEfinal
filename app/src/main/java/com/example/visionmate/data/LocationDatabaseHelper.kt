package com.example.visionmate.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Classic SQLite helper for the `saved_locations.db` — separate from the Room [AppDatabase]. */
class LocationDatabaseHelper(context: Context) : SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    companion object {
        private const val DATABASE_VERSION = 1
        private const val DATABASE_NAME = "saved_locations.db"
        private const val TABLE_LOCATIONS = "saved_locations"

        private const val KEY_ID = "id"
        private const val KEY_NAME = "name"
        private const val KEY_QUERY = "query"
        private const val KEY_LATITUDE = "latitude"
        private const val KEY_LONGITUDE = "longitude"
        private const val KEY_CREATED_AT = "created_at"
    }

    override fun onCreate(db: SQLiteDatabase) {
        val createTable = ("CREATE TABLE $TABLE_LOCATIONS("
                + "$KEY_ID INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "$KEY_NAME TEXT,"
                + "$KEY_QUERY TEXT UNIQUE,"
                + "$KEY_LATITUDE REAL,"
                + "$KEY_LONGITUDE REAL,"
                + "$KEY_CREATED_AT INTEGER)")
        db.execSQL(createTable)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        db.enableWriteAheadLogging()
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_LOCATIONS")
        onCreate(db)
    }

    fun addLocation(location: SavedLocation): Long {
        val db = this.writableDatabase
        val values = ContentValues().apply {
            put(KEY_NAME, location.name)
            put(KEY_QUERY, location.query.lowercase())
            put(KEY_LATITUDE, location.latitude)
            put(KEY_LONGITUDE, location.longitude)
            put(KEY_CREATED_AT, location.createdAt)
        }
        return db.insert(TABLE_LOCATIONS, null, values)
    }

    fun getAllLocations(): List<SavedLocation> {
        val locations = mutableListOf<SavedLocation>()
        val db = this.readableDatabase
        val cursor: Cursor?

        try {
            cursor = db.query(TABLE_LOCATIONS, null, null, null, null, null, "$KEY_CREATED_AT DESC")
            cursor?.use {
                if (it.moveToFirst()) {
                    do {
                        val location = SavedLocation(
                            id = it.getInt(it.getColumnIndexOrThrow(KEY_ID)),
                            name = it.getString(it.getColumnIndexOrThrow(KEY_NAME)),
                            query = it.getString(it.getColumnIndexOrThrow(KEY_QUERY)),
                            latitude = it.getDouble(it.getColumnIndexOrThrow(KEY_LATITUDE)),
                            longitude = it.getDouble(it.getColumnIndexOrThrow(KEY_LONGITUDE)),
                            createdAt = it.getLong(it.getColumnIndexOrThrow(KEY_CREATED_AT))
                        )
                        locations.add(location)
                    } while (it.moveToNext())
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        return locations
    }

    /** Case-insensitive LIKE search across name and query columns. Returns first match or null. */
    fun findLocationByQuery(query: String): SavedLocation? {
        val db = this.readableDatabase
        val searchQuery = query.lowercase().trim()

        val selection = "$KEY_NAME LIKE ? OR $KEY_QUERY LIKE ?"
        val selectionArgs = arrayOf("%$searchQuery%", "%$searchQuery%")

        val cursor = db.query(TABLE_LOCATIONS, null, selection, selectionArgs, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                return SavedLocation(
                    id = it.getInt(it.getColumnIndexOrThrow(KEY_ID)),
                    name = it.getString(it.getColumnIndexOrThrow(KEY_NAME)),
                    query = it.getString(it.getColumnIndexOrThrow(KEY_QUERY)),
                    latitude = it.getDouble(it.getColumnIndexOrThrow(KEY_LATITUDE)),
                    longitude = it.getDouble(it.getColumnIndexOrThrow(KEY_LONGITUDE)),
                    createdAt = it.getLong(it.getColumnIndexOrThrow(KEY_CREATED_AT))
                )
            }
        }
        return null
    }

    fun deleteLocation(id: Int): Int {
        val db = this.writableDatabase
        return db.delete(TABLE_LOCATIONS, "$KEY_ID = ?", arrayOf(id.toString()))
    }

    fun updateLocation(location: SavedLocation): Int {
        val db = this.writableDatabase
        val values = ContentValues().apply {
            put(KEY_NAME, location.name)
            put(KEY_QUERY, location.query.lowercase())
            put(KEY_LATITUDE, location.latitude)
            put(KEY_LONGITUDE, location.longitude)
        }
        return db.update(TABLE_LOCATIONS, values, "$KEY_ID = ?", arrayOf(location.id.toString()))
    }
}
