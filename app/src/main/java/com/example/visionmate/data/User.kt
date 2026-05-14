package com.example.visionmate.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Room entity representing a registered user (table: `users`). All data is on-device only. */
@Entity(tableName = "users")
data class User(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val email: String,
    val password: String,
    val createdAt: Long = System.currentTimeMillis(),
    val homeAddress: String? = null,
    val emergencyContactName: String? = null,
    val emergencyContactPhone: String? = null,
    val emergencyContactAddress: String? = null,
    val medicalConditions: String? = null,
    val hasCompletedProfile: Boolean = false
)
