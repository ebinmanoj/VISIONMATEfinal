package com.example.visionmate

import com.example.visionmate.data.ValidationUtils
import org.junit.Assert.*
import org.junit.Test

/**
 * Unit tests for [ValidationUtils] — all form validation logic.
 * Covers email, password, name, and confirm-password rules.
 * Runs on JVM (no Android dependencies).
 */
class ValidationUtilsTest {

    // ═══════════════════════════════════════════════════════════════════════════
    // validateEmail()
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun validateEmail_blankInput_returnsInvalid() {
        val result = ValidationUtils.validateEmail("")
        assertFalse(result.isValid)
        assertEquals("Email cannot be empty", result.message)
    }

    @Test
    fun validateEmail_whitespaceOnly_returnsInvalid() {
        val result = ValidationUtils.validateEmail("   ")
        assertFalse(result.isValid)
        assertEquals("Email cannot be empty", result.message)
    }

    @Test
    fun validateEmail_missingAtSymbol_returnsInvalid() {
        val result = ValidationUtils.validateEmail("testexample.com")
        assertFalse(result.isValid)
        assertEquals("Invalid email format", result.message)
    }

    @Test
    fun validateEmail_missingDotAfterAt_returnsInvalid() {
        val result = ValidationUtils.validateEmail("test@examplecom")
        assertFalse(result.isValid)
        assertEquals("Invalid email format", result.message)
    }

    @Test
    fun validateEmail_tooShort_returnsInvalid() {
        val result = ValidationUtils.validateEmail("a@b.")
        assertFalse(result.isValid)
        assertEquals("Email too short", result.message)
    }

    @Test
    fun validateEmail_exactMinLength_returnsValid() {
        // 5 characters: "a@b.c"
        val result = ValidationUtils.validateEmail("a@b.c")
        assertTrue(result.isValid)
    }

    @Test
    fun validateEmail_tooLong_returnsInvalid() {
        val longEmail = "a".repeat(90) + "@example.com" // >100 chars
        val result = ValidationUtils.validateEmail(longEmail)
        assertFalse(result.isValid)
        assertEquals("Email too long", result.message)
    }

    @Test
    fun validateEmail_exactMaxLength_returnsValid() {
        // Exactly 100 characters
        val localPart = "a".repeat(87) // 87 + "@example.com" = 87+12 = 99... need exactly 100
        val email = "a".repeat(88) + "@example.com" // 88 + 12 = 100
        val result = ValidationUtils.validateEmail(email)
        assertTrue(result.isValid)
    }

    @Test
    fun validateEmail_validStandard_returnsValid() {
        val result = ValidationUtils.validateEmail("user@example.com")
        assertTrue(result.isValid)
        assertEquals("Valid email", result.message)
    }

    @Test
    fun validateEmail_validWithSubdomain_returnsValid() {
        val result = ValidationUtils.validateEmail("user@mail.example.com")
        assertTrue(result.isValid)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // validatePassword()
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun validatePassword_blankInput_returnsInvalid() {
        val result = ValidationUtils.validatePassword("")
        assertFalse(result.isValid)
        assertEquals("Password cannot be empty", result.message)
    }

    @Test
    fun validatePassword_tooShort_returnsInvalid() {
        val result = ValidationUtils.validatePassword("Ab1")
        assertFalse(result.isValid)
        assertEquals("Password must be at least 6 characters", result.message)
    }

    @Test
    fun validatePassword_exactMinLength_returnsValid() {
        val result = ValidationUtils.validatePassword("Abcd12")
        assertTrue(result.isValid)
    }

    @Test
    fun validatePassword_tooLong_returnsInvalid() {
        val longPassword = "A1" + "a".repeat(49) // 51 chars
        val result = ValidationUtils.validatePassword(longPassword)
        assertFalse(result.isValid)
        assertEquals("Password too long", result.message)
    }

    @Test
    fun validatePassword_noLetters_returnsInvalid() {
        val result = ValidationUtils.validatePassword("123456")
        assertFalse(result.isValid)
        assertEquals("Password must contain at least one letter", result.message)
    }

    @Test
    fun validatePassword_noDigits_returnsInvalid() {
        val result = ValidationUtils.validatePassword("abcdef")
        assertFalse(result.isValid)
        assertEquals("Password must contain at least one number", result.message)
    }

    @Test
    fun validatePassword_validPassword_returnsValid() {
        val result = ValidationUtils.validatePassword("Pass123")
        assertTrue(result.isValid)
        assertEquals("Valid password", result.message)
    }

    @Test
    fun validatePassword_exactMaxLength_returnsValid() {
        val password = "A1" + "b".repeat(48) // 50 chars
        val result = ValidationUtils.validatePassword(password)
        assertTrue(result.isValid)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // validateName()
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun validateName_blankInput_returnsInvalid() {
        val result = ValidationUtils.validateName("")
        assertFalse(result.isValid)
        assertEquals("Name cannot be empty", result.message)
    }

    @Test
    fun validateName_tooShort_returnsInvalid() {
        val result = ValidationUtils.validateName("A")
        assertFalse(result.isValid)
        assertEquals("Name too short", result.message)
    }

    @Test
    fun validateName_tooLong_returnsInvalid() {
        val longName = "A".repeat(51)
        val result = ValidationUtils.validateName(longName)
        assertFalse(result.isValid)
        assertEquals("Name too long", result.message)
    }

    @Test
    fun validateName_containsDigits_returnsInvalid() {
        val result = ValidationUtils.validateName("John123")
        assertFalse(result.isValid)
        assertEquals("Name can only contain letters and spaces", result.message)
    }

    @Test
    fun validateName_containsSpecialChars_returnsInvalid() {
        val result = ValidationUtils.validateName("John@Doe")
        assertFalse(result.isValid)
        assertEquals("Name can only contain letters and spaces", result.message)
    }

    @Test
    fun validateName_validWithSpaces_returnsValid() {
        val result = ValidationUtils.validateName("John Doe")
        assertTrue(result.isValid)
        assertEquals("Valid name", result.message)
    }

    @Test
    fun validateName_exactMinLength_returnsValid() {
        val result = ValidationUtils.validateName("Jo")
        assertTrue(result.isValid)
    }

    @Test
    fun validateName_exactMaxLength_returnsValid() {
        val name = "A".repeat(50)
        val result = ValidationUtils.validateName(name)
        assertTrue(result.isValid)
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // validateConfirmPassword()
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    fun validateConfirmPassword_blankInput_returnsInvalid() {
        val result = ValidationUtils.validateConfirmPassword("Pass123", "")
        assertFalse(result.isValid)
        assertEquals("Please confirm your password", result.message)
    }

    @Test
    fun validateConfirmPassword_mismatch_returnsInvalid() {
        val result = ValidationUtils.validateConfirmPassword("Pass123", "Pass456")
        assertFalse(result.isValid)
        assertEquals("Passwords do not match", result.message)
    }

    @Test
    fun validateConfirmPassword_match_returnsValid() {
        val result = ValidationUtils.validateConfirmPassword("Pass123", "Pass123")
        assertTrue(result.isValid)
        assertEquals("Passwords match", result.message)
    }

    @Test
    fun validateConfirmPassword_caseSensitive_returnsInvalid() {
        val result = ValidationUtils.validateConfirmPassword("Pass123", "pass123")
        assertFalse(result.isValid)
        assertEquals("Passwords do not match", result.message)
    }
}
