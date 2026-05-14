package com.example.visionmate.data

/** Stateless input-validation utilities for form fields. Returns [ValidationResult] per check. */
object ValidationUtils {

    fun validateEmail(email: String): ValidationResult {
        return when {
            email.isBlank() -> ValidationResult(false, "Email cannot be empty")
            email.indexOf("@") == -1 -> ValidationResult(false, "Invalid email format")
            email.indexOf(".", email.indexOf("@")) == -1 -> ValidationResult(false, "Invalid email format")
            email.length < 5 -> ValidationResult(false, "Email too short")
            email.length > 100 -> ValidationResult(false, "Email too long")
            else -> ValidationResult(true, "Valid email")
        }
    }

    fun validatePassword(password: String): ValidationResult {
        return when {
            password.isBlank() -> ValidationResult(false, "Password cannot be empty")
            password.length < 6 -> ValidationResult(false, "Password must be at least 6 characters")
            password.length > 50 -> ValidationResult(false, "Password too long")
            password.none { it.isLetter() } -> ValidationResult(false, "Password must contain at least one letter")
            password.none { it.isDigit() } -> ValidationResult(false, "Password must contain at least one number")
            else -> ValidationResult(true, "Valid password")
        }
    }

    fun validateName(name: String): ValidationResult {
        return when {
            name.isBlank() -> ValidationResult(false, "Name cannot be empty")
            name.length < 2 -> ValidationResult(false, "Name too short")
            name.length > 50 -> ValidationResult(false, "Name too long")
            name.any { !it.isLetter() && !it.isWhitespace() } -> ValidationResult(false, "Name can only contain letters and spaces")
            else -> ValidationResult(true, "Valid name")
        }
    }

    fun validateConfirmPassword(password: String, confirmPassword: String): ValidationResult {
        return when {
            confirmPassword.isBlank() -> ValidationResult(false, "Please confirm your password")
            password != confirmPassword -> ValidationResult(false, "Passwords do not match")
            else -> ValidationResult(true, "Passwords match")
        }
    }
}

data class ValidationResult(
    val isValid: Boolean,
    val message: String
)
