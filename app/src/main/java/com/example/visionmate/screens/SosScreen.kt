package com.example.visionmate.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val SosRed = Color(0xFFD32F2F)
val SosRedLight = Color(0xFFFF5252)
val SosBackground = Color(0xFF1A0000)

/** Full-screen emergency overlay with SMS status, contact info, and medical details. */
@Composable
fun SosScreen(
    emergencyContactName: String?,
    emergencyContactPhone: String?,
    emergencyContactAddress: String?,
    medicalConditions: String?,
    userName: String,
    smsSentTo: String?,    // phone number SMS was sent to, null if not sent
    smsFailReason: String?, // non-null if SMS failed
    onDismiss: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "sos_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(700),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(SosBackground, Color(0xFF2D0000), SosBackground)
                )
            )
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = tween(300))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // Pulsing SOS icon
                Box(
                    modifier = Modifier
                        .scale(pulseScale)
                        .size(100.dp)
                        .background(SosRed.copy(alpha = 0.2f), CircleShape)
                        .border(3.dp, SosRed, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Warning,
                        contentDescription = "SOS",
                        tint = SosRedLight,
                        modifier = Modifier.size(52.dp)
                    )
                }

                Text(
                    text = "🆘 SOS ACTIVE",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = SosRedLight,
                    letterSpacing = 2.sp
                )

                Text(
                    text = "Emergency alert triggered for $userName",
                    fontSize = 13.sp,
                    color = Color.White.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center
                )

                HorizontalDivider(color = SosRed.copy(alpha = 0.4f))

                // SMS status card
                val smsStatus = when {
                    smsSentTo != null -> "✓ SOS SMS sent to $smsSentTo"
                    smsFailReason != null -> "⚠ SMS not sent: $smsFailReason"
                    else -> "ℹ No emergency contact phone number set"
                }
                val smsStatusColor = when {
                    smsSentTo != null -> Color(0xFF69F0AE)
                    else -> Color(0xFFFFCC02)
                }

                SosInfoCard(
                    icon = { Icon(Icons.Outlined.Sms, null, tint = smsStatusColor, modifier = Modifier.size(20.dp)) },
                    content = {
                        Text(
                            text = smsStatus,
                            color = smsStatusColor,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                )

                // Emergency contact section
                SosSection(title = "EMERGENCY CONTACT") {
                    if (emergencyContactName.isNullOrBlank() && emergencyContactPhone.isNullOrBlank()) {
                        Text(
                            "No emergency contact set.\nPlease add one in your profile.",
                            color = Color.White.copy(alpha = 0.5f),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        if (!emergencyContactName.isNullOrBlank()) {
                            SosDetailRow(
                                icon = { Icon(Icons.Outlined.Person, null, tint = SosRedLight, modifier = Modifier.size(18.dp)) },
                                label = "Name",
                                value = emergencyContactName
                            )
                        }
                        if (!emergencyContactPhone.isNullOrBlank()) {
                            SosDetailRow(
                                icon = { Icon(Icons.Outlined.Phone, null, tint = SosRedLight, modifier = Modifier.size(18.dp)) },
                                label = "Phone",
                                value = emergencyContactPhone
                            )
                        }
                        if (!emergencyContactAddress.isNullOrBlank()) {
                            SosDetailRow(
                                icon = { Icon(Icons.Outlined.LocationOn, null, tint = SosRedLight, modifier = Modifier.size(18.dp)) },
                                label = "Address",
                                value = emergencyContactAddress
                            )
                        }
                    }
                }

                // Medical info section
                SosSection(title = "MEDICAL INFORMATION") {
                    if (medicalConditions.isNullOrBlank()) {
                        Text(
                            "No medical conditions recorded.",
                            color = Color.White.copy(alpha = 0.5f),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        SosDetailRow(
                            icon = { Icon(Icons.Outlined.MedicalServices, null, tint = SosRedLight, modifier = Modifier.size(18.dp)) },
                            label = "Conditions",
                            value = medicalConditions
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Dismiss button
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SosRed
                    )
                ) {
                    Text(
                        "DISMISS SOS",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        letterSpacing = 1.sp
                    )
                }
            }
        }
    }
}


@Composable
private fun SosSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(12.dp))
            .border(1.dp, SosRed.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            color = SosRedLight,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp
        )
        content()
    }
}


@Composable
private fun SosInfoCard(
    icon: @Composable () -> Unit,
    content: @Composable RowScope.() -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.05f), RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        icon()
        content()
    }
}


@Composable
private fun SosDetailRow(
    icon: @Composable () -> Unit,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(modifier = Modifier.padding(top = 2.dp)) { icon() }
        Column {
            Text(
                text = label,
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 11.sp
            )
            Text(
                text = value,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
