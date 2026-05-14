package com.example.visionmate.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Manages login/register/logout and exposes [currentUser] as a [StateFlow]. */
class AuthRepository(private val userRepository: UserRepository, context: Context) {


    private val prefs = context.getSharedPreferences("visionmate_prefs", Context.MODE_PRIVATE)


    private val _currentUser = MutableStateFlow<User?>(null)

    /** Read-only flow of the currently authenticated user (null = logged out). */
    val currentUser: StateFlow<User?> = _currentUser

    /** Validates credentials and authenticates the user. */
    suspend fun login(email: String, password: String): AuthResult {
        val emailValidation = ValidationUtils.validateEmail(email)
        if (!emailValidation.isValid) {
            return AuthResult.Error(emailValidation.message)
        }
        
        val passwordValidation = ValidationUtils.validatePassword(password)
        if (!passwordValidation.isValid) {
            return AuthResult.Error(passwordValidation.message)
        }
        
        return try {
            val user = userRepository.login(email, password)
            if (user != null) {
                _currentUser.value = user
                prefs.edit().putLong("logged_in_user_id", user.id).apply()
                AuthResult.Success(user)
            } else {
                AuthResult.Error("Invalid email or password")
            }
        } catch (e: Exception) {
            AuthResult.Error("Login failed: ${e.message}")
        }
    }

    /** Validates input, creates a new account, and signs the user in. */
    suspend fun register(name: String, email: String, password: String, confirmPassword: String): AuthResult {
        val nameValidation = ValidationUtils.validateName(name)
        if (!nameValidation.isValid) {
            return AuthResult.Error(nameValidation.message)
        }
        
        val emailValidation = ValidationUtils.validateEmail(email)
        if (!emailValidation.isValid) {
            return AuthResult.Error(emailValidation.message)
        }
        
        val passwordValidation = ValidationUtils.validatePassword(password)
        if (!passwordValidation.isValid) {
            return AuthResult.Error(passwordValidation.message)
        }
        
        val confirmPasswordValidation = ValidationUtils.validateConfirmPassword(password, confirmPassword)
        if (!confirmPasswordValidation.isValid) {
            return AuthResult.Error(confirmPasswordValidation.message)
        }
        
        return try {
            val user = User(
                name = name.trim(),
                email = email.trim().lowercase(),
                password = password
            )
            val userId = userRepository.register(user)
            val registeredUser = user.copy(id = userId)
            _currentUser.value = registeredUser
            AuthResult.Success(registeredUser)
        } catch (e: IllegalArgumentException) {
            AuthResult.Error(e.message ?: "Registration failed")
        } catch (e: Exception) {
            AuthResult.Error("Registration failed: ${e.message}")
        }
    }

    /** Logs out by clearing in-memory state and persisted session. */
    fun logout() {
        _currentUser.value = null
        prefs.edit().remove("logged_in_user_id").apply()
    }

    /** Updates the in-memory user state after a profile save. */
    fun updateCurrentUser(user: User) {
        _currentUser.value = user
    }

    /** Restores a previous login session from SharedPreferences on app cold-start. */
    suspend fun restoreSession() {
        val userId = prefs.getLong("logged_in_user_id", -1L)
        if (userId != -1L) {
            val user = userRepository.getUserById(userId)
            if (user != null) {
                _currentUser.value = user
            } else {
                prefs.edit().remove("logged_in_user_id").apply()
            }
        }
    }

    /** Returns true if a user is currently authenticated. */
    fun isLoggedIn(): Boolean {
        return _currentUser.value != null
    }
}

/** Result of an auth operation — either [Success] or [Error]. */
sealed class AuthResult {
    data class Success(val user: User) : AuthResult()
    data class Error(val message: String) : AuthResult()
}
