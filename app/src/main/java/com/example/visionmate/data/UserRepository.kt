package com.example.visionmate.data

import kotlinx.coroutines.flow.Flow

/** Repository wrapping [UserDao] with business-logic guards (e.g. duplicate-email check). */
class UserRepository(private val userDao: UserDao) {

    suspend fun login(email: String, password: String): User? {
        return userDao.login(email, password)
    }

    /** Inserts a new user after checking for duplicate emails. Throws on conflict. */
    suspend fun register(user: User): Long {
        val existingUser = userDao.getUserByEmail(user.email)
        if (existingUser != null) {
            throw IllegalArgumentException("User with this email already exists")
        }
        return userDao.register(user)
    }

    suspend fun updateUser(user: User): Int {
        return userDao.updateUser(user)
    }

    suspend fun getUserByEmail(email: String): User? {
        return userDao.getUserByEmail(email)
    }

    suspend fun getUserById(userId: Long): User? {
        return userDao.getUserById(userId)
    }

    fun getAllUsers(): Flow<List<User>> {
        return userDao.getAllUsers()
    }
}
