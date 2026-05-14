package com.example.visionmate.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.visionmate.R
import com.example.visionmate.data.AuthRepository
import com.example.visionmate.ui.theme.*
import kotlinx.coroutines.launch

/**
 * Entry-point screen shown to unauthenticated users.
 *
 * Presents a full-screen dark-themed login form preceded by a hero image that fills
 * roughly the top 40% of the screen (‘Designed for Vision / Powered by Intelligence’
 * tagline overlaid with a gradient). Below the hero are:
 * - An **email** [OutlinedTextField] with email keyboard type.
 * - A **password** [OutlinedTextField] with a show/hide toggle icon.
 * - A **Sign In** [Button] that invokes [AuthRepository.login] asynchronously.
 * - A “Don’t have an account? Register” link that calls [onNavigateToRegister].
 *
 * ## State
 * | Variable         | Purpose                                                |
 * |------------------|--------------------------------------------------------|
 * | `email`          | Live value of the email text field.                    |
 * | `password`       | Live value of the password text field.                 |
 * | `isLoading`      | `true` while the coroutine auth call is in flight.     |
 * | `errorMessage`   | Non-null when [AuthRepository.login] returns an error. |
 * | `passwordVisible`| Toggles between masked and plain-text password display.|
 *
 * ## Auth Flow
 * 1. User fills in email + password and taps “Sign In”.
 * 2. `isLoading = true` disables all inputs and shows a progress indicator on the button.
 * 3. [AuthRepository.login] is called inside a [coroutineScope.launch].
 * 4. On [AuthResult.Success] → [onLoginSuccess] is called with the [User] object.
 *    [MainActivity] uses this to redirect to [HomeScreen] or [ProfileSetup].
 * 5. On [AuthResult.Error] → [errorMessage] is set; the form re-enables itself.
 *
 * @param authRepository      The [AuthRepository] used to perform the login.
 * @param onLoginSuccess      Invoked with the authenticated [User] upon successful login.
 *                            Responsible for deciding which screen to navigate to.
 * @param onNavigateToRegister Invoked when the user taps the registration link.
 */
@Composable
fun LoginScreen(
    authRepository: AuthRepository,
    onLoginSuccess: (com.example.visionmate.data.User) -> Unit,
    onNavigateToRegister: () -> Unit
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var passwordVisible by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()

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
            // Hero image section
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(360.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.onboarding_hero),
                    contentDescription = "VisionMate Smart Glasses",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                // Gradient overlay for text readability
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    DarkBackground.copy(alpha = 0.6f),
                                    DarkBackground
                                ),
                                startY = 200f
                            )
                        )
                )
                // Tagline text over image
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(24.dp)
                ) {
                    Text(
                        text = "Designed for Vision",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextWhite
                    )
                    Text(
                        text = "Powered by Intelligence",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = CyanAccent
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "A companion app that connects with smart glasses to control, track, and personalize the experience.",
                        fontSize = 13.sp,
                        color = TextSecondary,
                        lineHeight = 18.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Login form
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Welcome Back",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextWhite
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "Sign in to your account",
                    fontSize = 14.sp,
                    color = TextSecondary
                )

                Spacer(modifier = Modifier.height(24.dp))

                // Email field
                OutlinedTextField(
                    value = email,
                    onValueChange = {
                        email = it
                        errorMessage = null
                    },
                    label = { Text("Email", color = TextSecondary) },
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    isError = errorMessage != null && errorMessage?.contains("email", true) == true,
                    enabled = !isLoading,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanAccent,
                        unfocusedBorderColor = DarkBorder,
                        focusedLabelColor = CyanAccent,
                        cursorColor = CyanAccent,
                        focusedTextColor = TextWhite,
                        unfocusedTextColor = TextWhite,
                        unfocusedContainerColor = DarkCard,
                        focusedContainerColor = DarkCard,
                        errorBorderColor = StatusRed,
                        errorTextColor = TextWhite,
                        errorContainerColor = DarkCard
                    ),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Password field
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        errorMessage = null
                    },
                    label = { Text("Password", color = TextSecondary) },
                    modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                                contentDescription = if (passwordVisible) "Hide password" else "Show password",
                                tint = TextSecondary
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = errorMessage != null && errorMessage?.contains("password", true) == true,
                    enabled = !isLoading,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CyanAccent,
                        unfocusedBorderColor = DarkBorder,
                        focusedLabelColor = CyanAccent,
                        cursorColor = CyanAccent,
                        focusedTextColor = TextWhite,
                        unfocusedTextColor = TextWhite,
                        unfocusedContainerColor = DarkCard,
                        focusedContainerColor = DarkCard,
                        errorBorderColor = StatusRed,
                        errorTextColor = TextWhite,
                        errorContainerColor = DarkCard
                    ),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )

                errorMessage?.let { error ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = error,
                        color = StatusRed,
                        fontSize = 13.sp
                    )
                }

                Spacer(modifier = Modifier.height(28.dp))

                // Login button with gradient
                Button(
                    onClick = {
                        if (email.isBlank() || password.isBlank()) {
                            errorMessage = "Please fill in all fields"
                            return@Button
                        }

                        isLoading = true
                        errorMessage = null

                        coroutineScope.launch {
                            val result = authRepository.login(email, password)
                            isLoading = false

                            when (result) {
                                is com.example.visionmate.data.AuthResult.Success -> {
                                    onLoginSuccess(result.user)
                                }
                                is com.example.visionmate.data.AuthResult.Error -> {
                                    errorMessage = result.message
                                }
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    enabled = !isLoading,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanAccent,
                        contentColor = DarkBackground,
                        disabledContainerColor = CyanAccent.copy(alpha = 0.4f)
                    ),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 8.dp,
                        pressedElevation = 2.dp
                    )
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = DarkBackground,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            "LOGIN",
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 2.sp,
                            fontSize = 15.sp
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                TextButton(
                    onClick = onNavigateToRegister,
                    enabled = !isLoading
                ) {
                    Text(
                        "Don't have an account? ",
                        color = TextSecondary,
                        fontSize = 14.sp
                    )
                    Text(
                        "Register",
                        color = CyanAccent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }

                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }
}
