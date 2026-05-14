package com.example.visionmate.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.visionmate.data.AuthRepository
import com.example.visionmate.data.User
import com.example.visionmate.data.UserRepository
import com.example.visionmate.ui.theme.*
import kotlinx.coroutines.launch

/**
 * Screen that lets the signed-in user view and edit their personal profile information.
 *
 * The composable serves **two purposes** controlled by the [isFirstTimeSetup] flag:
 * - **First-time setup** (`isFirstTimeSetup = true`): there is no back arrow that cancels;
 *   saving sets `hasCompletedProfile = true` on the [User] entity and calls [onSaveSuccess]
 *   so that [com.example.visionmate.MainActivity] can navigate to the Home screen.
 * - **Regular editing** (`isFirstTimeSetup = false`): a standard back arrow calls [onBackClick]
 *   to return to the previous screen without requiring a save.
 *
 * ### Displayed fields
 * | Field                  | Editable | Notes                                       |
 * |------------------------|----------|---------------------------------------------|
 * | Name                   | No       | Read-only, shown in the avatar header        |
 * | Email                  | No       | Read-only, shown below name                  |
 * | Home Address           | Yes      | Stored in [User.homeAddress]                 |
 * | Emergency Contact Name | Yes      | Stored in [User.emergencyContactName]        |
 * | Emergency Phone        | Yes      | Triggers SMS permission request on save      |
 * | Emergency Address      | Yes      | Stored in [User.emergencyContactAddress]     |
 * | Medical Conditions     | Yes      | Used in SOS SMS body                         |
 *
 * ### SMS permission
 * If the user enters an emergency phone number, [SEND_SMS] permission is requested via
 * [smsPermissionLauncher] before saving. A denied permission shows an error toast but
 * **does not** block the profile save.
 *
 * @param currentUser      The [User] entity whose data populates the form.
 * @param userRepository   Persists changes to the Room database.
 * @param authRepository   Updates the in-memory live session so other screens reflect changes.
 * @param isFirstTimeSetup `true` when arriving from the Register → first-profile flow.
 * @param onSaveSuccess    Invoked after a successful save in first-time-setup mode.
 * @param onBackClick      Invoked when the user taps the back icon button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    currentUser: User,
    userRepository: UserRepository,
    authRepository: AuthRepository,
    isFirstTimeSetup: Boolean = false,
    onSaveSuccess: (() -> Unit)? = null,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    // Read-only display fields
    val name = currentUser.name
    val email = currentUser.email

    // Editable state fields
    var homeAddress by remember { mutableStateOf(currentUser.homeAddress ?: "") }
    var emergencyContactName by remember { mutableStateOf(currentUser.emergencyContactName ?: "") }
    var emergencyContactPhone by remember { mutableStateOf(currentUser.emergencyContactPhone ?: "") }
    var emergencyContactAddress by remember { mutableStateOf(currentUser.emergencyContactAddress ?: "") }
    var medicalConditions by remember { mutableStateOf(currentUser.medicalConditions ?: "") }

    var isSaving by remember { mutableStateOf(false) }
    var savedMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val smspermissionGranted = ContextCompat.checkSelfPermission(
        context, Manifest.permission.SEND_SMS
    ) == PackageManager.PERMISSION_GRANTED

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            errorMessage = "SMS permission denied. SOS SMS will not be sent."
        }
    }

    /**
     * Validates and persists the current form values to the database.
     *
     * Steps:
     * 1. If an emergency phone number was entered and SMS permission is not yet granted,
     *    requests [Manifest.permission.SEND_SMS] via [smsPermissionLauncher] (non-blocking).
     * 2. Copies [currentUser] with trimmed form values, blanks converted to `null`.
     * 3. If [isFirstTimeSetup] is `true`, sets `hasCompletedProfile = true` on the copy.
     * 4. Calls [UserRepository.updateUser] then [AuthRepository.updateCurrentUser] so both
     *    the Room database and the live session state are in sync.
     * 5. On success, shows a "Profile saved" message (and calls [onSaveSuccess] in setup mode).
     * 6. On failure, shows the caught exception message as an error.
     */
    fun saveProfile() {
        if (emergencyContactPhone.isNotBlank() && !smspermissionGranted) {
            smsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
        }
        isSaving = true
        savedMessage = null
        errorMessage = null
        coroutineScope.launch {
            try {
                val updated = currentUser.copy(
                    homeAddress = homeAddress.trim().ifBlank { null },
                    emergencyContactName = emergencyContactName.trim().ifBlank { null },
                    emergencyContactPhone = emergencyContactPhone.trim().ifBlank { null },
                    emergencyContactAddress = emergencyContactAddress.trim().ifBlank { null },
                    medicalConditions = medicalConditions.trim().ifBlank { null },
                    hasCompletedProfile = if (isFirstTimeSetup) true else currentUser.hasCompletedProfile
                )
                userRepository.updateUser(updated)
                authRepository.updateCurrentUser(updated)
                savedMessage = "Profile saved successfully"
                if (isFirstTimeSetup) {
                    onSaveSuccess?.invoke()
                }
            } catch (e: Exception) {
                errorMessage = "Failed to save: ${e.message}"
            } finally {
                isSaving = false
            }
        }
    }

    // Reusable field colors
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = CyanAccent,
        unfocusedBorderColor = DarkBorder,
        focusedLabelColor = CyanAccent,
        cursorColor = CyanAccent,
        focusedTextColor = TextWhite,
        unfocusedTextColor = TextWhite,
        unfocusedContainerColor = DarkCard,
        focusedContainerColor = DarkCard,
        disabledBorderColor = DarkBorder.copy(alpha = 0.5f),
        disabledLabelColor = TextSecondary.copy(alpha = 0.5f),
        disabledTextColor = TextSecondary,
        disabledContainerColor = DarkCard,
        errorBorderColor = StatusRed,
        errorTextColor = TextWhite,
        errorContainerColor = DarkCard
    )
    val fieldShape = RoundedCornerShape(12.dp)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            // Top bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(DarkBackground, DarkSurface)
                        )
                    )
            ) {
                Column {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = "Your Account",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                                Text(
                                    text = "PROFILE",
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextWhite,
                                    letterSpacing = 1.sp
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onBackClick) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = TextWhite
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent
                        )
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        CyanAccent.copy(alpha = 0.4f),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Avatar circle
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(80.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(
                            colors = listOf(CyanAccent, TealAccent)
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = name.first().uppercaseChar().toString(),
                    color = DarkBackground,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = name,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = TextWhite,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Text(
                text = email,
                fontSize = 13.sp,
                color = TextSecondary,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )

            Spacer(modifier = Modifier.height(24.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Section: Account Info
                SectionHeader(label = "Account Information")

                // Name (read-only)
                OutlinedTextField(
                    value = name,
                    onValueChange = {},
                    label = { Text("Full Name", color = TextSecondary) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = false,
                    colors = fieldColors,
                    shape = fieldShape,
                    singleLine = true,
                    trailingIcon = {
                        Icon(Icons.Outlined.Person, null, tint = TextSecondary.copy(alpha = 0.5f))
                    }
                )

                // Email (read-only)
                OutlinedTextField(
                    value = email,
                    onValueChange = {},
                    label = { Text("Email", color = TextSecondary) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = false,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    colors = fieldColors,
                    shape = fieldShape,
                    singleLine = true,
                    trailingIcon = {
                        Icon(Icons.Outlined.Email, null, tint = TextSecondary.copy(alpha = 0.5f))
                    }
                )

                Spacer(modifier = Modifier.height(4.dp))

                // Section: Home Location
                SectionHeader(label = "Home Location")

                OutlinedTextField(
                    value = homeAddress,
                    onValueChange = { homeAddress = it },
                    label = {
                        Text(
                            "Home Address *",
                            color = if (homeAddress.isBlank()) CyanAccent.copy(alpha = 0.8f) else TextSecondary
                        )
                    },
                    placeholder = { Text("Enter your home address", color = TextSecondary.copy(alpha = 0.5f)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSaving,
                    colors = fieldColors,
                    shape = fieldShape,
                    maxLines = 3,
                    trailingIcon = {
                        Icon(Icons.Outlined.Home, null, tint = CyanAccent.copy(alpha = 0.7f))
                    }
                )
                if (homeAddress.isBlank()) {
                    Text(
                        text = "* Home address is required for SOS location accuracy",
                        color = CyanAccent.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Section: Emergency Contact
                SectionHeader(label = "Emergency Contact")

                OutlinedTextField(
                    value = emergencyContactName,
                    onValueChange = { emergencyContactName = it },
                    label = { Text("Contact Name", color = TextSecondary) },
                    placeholder = { Text("e.g. John Doe", color = TextSecondary.copy(alpha = 0.5f)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSaving,
                    colors = fieldColors,
                    shape = fieldShape,
                    singleLine = true,
                    trailingIcon = {
                        Icon(Icons.Outlined.Person, null, tint = TextSecondary)
                    }
                )

                OutlinedTextField(
                    value = emergencyContactPhone,
                    onValueChange = { emergencyContactPhone = it },
                    label = { Text("Phone Number", color = TextSecondary) },
                    placeholder = { Text("e.g. +91 9876543210", color = TextSecondary.copy(alpha = 0.5f)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSaving,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    colors = fieldColors,
                    shape = fieldShape,
                    singleLine = true,
                    trailingIcon = {
                        Icon(Icons.Outlined.Phone, null, tint = TextSecondary)
                    }
                )

                OutlinedTextField(
                    value = emergencyContactAddress,
                    onValueChange = { emergencyContactAddress = it },
                    label = { Text("Contact Address", color = TextSecondary) },
                    placeholder = { Text("Address of emergency contact", color = TextSecondary.copy(alpha = 0.5f)) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSaving,
                    colors = fieldColors,
                    shape = fieldShape,
                    maxLines = 3,
                    trailingIcon = {
                        Icon(Icons.Outlined.LocationOn, null, tint = TextSecondary)
                    }
                )

                Spacer(modifier = Modifier.height(4.dp))

                // Section: Medical Info
                SectionHeader(label = "Medical Information")

                OutlinedTextField(
                    value = medicalConditions,
                    onValueChange = { medicalConditions = it },
                    label = { Text("Medical Conditions", color = TextSecondary) },
                    placeholder = { Text("e.g. Type 2 Diabetes, Hypertension, Asthma…", color = TextSecondary.copy(alpha = 0.5f)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 100.dp),
                    enabled = !isSaving,
                    colors = fieldColors,
                    shape = fieldShape,
                    maxLines = 5,
                    trailingIcon = {
                        Icon(Icons.Outlined.MedicalServices, null, tint = TextSecondary)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Status messages
                savedMessage?.let {
                    Text(
                        text = it,
                        color = StatusGreen,
                        fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
                errorMessage?.let {
                    Text(
                        text = it,
                        color = StatusRed,
                        fontSize = 13.sp,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }

                // Save button
                Button(
                    onClick = { saveProfile() },
                    enabled = !isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanAccent,
                        disabledContainerColor = CyanAccent.copy(alpha = 0.4f)
                    )
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = DarkBackground,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            "Save Profile",
                            color = DarkBackground,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 16.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun SectionHeader(label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            color = CyanAccent,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(CyanAccent.copy(alpha = 0.3f))
        )
    }
}
