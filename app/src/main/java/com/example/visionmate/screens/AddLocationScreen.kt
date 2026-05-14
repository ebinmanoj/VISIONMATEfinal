package com.example.visionmate.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.visionmate.data.LocationDatabaseHelper
import com.example.visionmate.data.SavedLocation
import com.example.visionmate.ui.theme.*
import com.google.android.gms.maps.model.LatLng

/**
 * Screen for creating, editing, and deleting GPS-shortcut locations used by the
 * VisionMate voice-command system.
 *
 * Each saved location is stored in the SQLite database via [LocationDatabaseHelper] and
 * is retrieved by [processVoiceCommand] when the user says
 * *"I need to go to {query}"* in [HomeContent].
 *
 * ### Form fields
 * | Field           | Notes                                                          |
 * |-----------------|----------------------------------------------------------------|
 * | Location Name   | Display name (e.g. "My Home")                                 |
 * | Voice Command   | The alias used in voice commands (stored as lowercase query)  |
 * | Latitude        | Decimal degrees, validated to range \[-90, 90\]               |
 * | Longitude       | Decimal degrees, validated to range \[-180, 180\]             |
 *
 * ### Flow
 * - **Add**: all four fields filled in → `validateAndSaveLocation()` → insert into DB.
 * - **Edit**: tap the pencil icon on a saved item → form is pre-filled via `editLocation()` →
 *   the Save button calls the same `validateAndSaveLocation()` which detects [editingLocation]
 *   is non-null and runs an update instead of insert.
 * - **Delete**: tap the trash icon → a confirmation [AlertDialog] appears; confirm → `deleteLocation()`.
 *
 * [onLocationAdded] is called after every successful add or update so parent components
 * can react (e.g. refresh a list). [onBackClick] navigates up.
 *
 * @param onBackClick     Called when the user taps the navigation back arrow.
 * @param onLocationAdded Called after a successful insert or update operation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddLocationScreen(
    onBackClick: () -> Unit,
    onLocationAdded: () -> Unit
) {
    val context = LocalContext.current
    val databaseHelper = remember { LocationDatabaseHelper(context) }

    DisposableEffect(Unit) {
        onDispose { databaseHelper.close() }
    }

    var name by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var latitude by remember { mutableStateOf("") }
    var longitude by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf("") }
    var successMessage by remember { mutableStateOf("") }
    var savedLocations by remember { mutableStateOf<List<SavedLocation>>(emptyList()) }
    var editingLocation by remember { mutableStateOf<SavedLocation?>(null) }
    var showDeleteDialog by remember { mutableStateOf<SavedLocation?>(null) }
    
    LaunchedEffect(Unit) {
        savedLocations = databaseHelper.getAllLocations()
    }
    
    /**
     * Resets all form fields and clears [editingLocation] back to `null`,
     * returning the form to "Add New Location" mode.
     */
    fun clearForm() {
        name = ""
        query = ""
        latitude = ""
        longitude = ""
        editingLocation = null
    }
    
    /**
     * Returns `true` when [lat] is within the valid latitude range \[-90, 90\].
     * A `null` input (un-parseable string) is considered invalid.
     */
    fun isValidLatitude(lat: Double?): Boolean {
        return lat != null && lat >= -90.0 && lat <= 90.0
    }
    
    /**
     * Returns `true` when [lng] is within the valid longitude range \[-180, 180\].
     * A `null` input (un-parseable string) is considered invalid.
     */
    fun isValidLongitude(lng: Double?): Boolean {
        return lng != null && lng >= -180.0 && lng <= 180.0
    }
    
    /**
     * Validates form input and either inserts a new location or updates the existing one.
     *
     * Validation is performed in order:
     * 1. Name must not be blank.
     * 2. Voice-command query must not be blank.
     * 3. Latitude string must be parseable and in \[-90, 90\].
     * 4. Longitude string must be parseable and in \[-180, 180\].
     *
     * On success: the DB is updated, [savedLocations] is refreshed, the form is cleared,
     * and [onLocationAdded] is called.
     * On failure: [errorMessage] is set with a human-readable description.
     *
     * **Edit vs. Add**: if [editingLocation] is non-null, the function calls
     * [LocationDatabaseHelper.updateLocation]; otherwise it calls
     * [LocationDatabaseHelper.addLocation].
     */
    fun validateAndSaveLocation() {
        errorMessage = ""
        successMessage = ""
        
        when {
            name.isBlank() -> errorMessage = "Please enter a location name"
            query.isBlank() -> errorMessage = "Please enter a query (e.g., home, office)"
            latitude.isBlank() -> errorMessage = "Please enter latitude"
            longitude.isBlank() -> errorMessage = "Please enter longitude"
            
            !isValidLatitude(latitude.toDoubleOrNull()) -> errorMessage = "Invalid latitude. Must be between -90 and 90"
            !isValidLongitude(longitude.toDoubleOrNull()) -> errorMessage = "Invalid longitude. Must be between -180 and 180"
            
            else -> {
                try {
                    if (editingLocation != null) {
                        val updatedLocation = editingLocation!!.copy(
                            name = name.trim(),
                            query = query.trim().lowercase(),
                            latitude = latitude.toDouble(),
                            longitude = longitude.toDouble()
                        )
                        val result = databaseHelper.updateLocation(updatedLocation)
                        if (result > 0) {
                            successMessage = "Location '${updatedLocation.name}' updated successfully!"
                            clearForm()
                            savedLocations = databaseHelper.getAllLocations()
                            onLocationAdded()
                        } else {
                            errorMessage = "Failed to update location"
                        }
                    } else {
                        val location = SavedLocation(
                            name = name.trim(),
                            query = query.trim().lowercase(),
                            latitude = latitude.toDouble(),
                            longitude = longitude.toDouble()
                        )
                        
                        val result = databaseHelper.addLocation(location)
                        if (result > 0) {
                            successMessage = "Location '$name' saved successfully!"
                            clearForm()
                            savedLocations = databaseHelper.getAllLocations()
                            onLocationAdded()
                        } else {
                            errorMessage = "Failed to save location"
                        }
                    }
                } catch (e: Exception) {
                    errorMessage = "Error: ${e.message}"
                }
            }
        }
    }
    
    /**
     * Pre-fills the form fields with data from [location] and sets [editingLocation],
     * switching the UI heading from "Add New Location" to "Edit Location".
     *
     * @param location The [SavedLocation] entry to edit.
     */
    fun editLocation(location: SavedLocation) {
        name = location.name
        query = location.query
        latitude = location.latitude.toString()
        longitude = location.longitude.toString()
        editingLocation = location
    }
    
    /**
     * Deletes [location] from the database and refreshes [savedLocations].
     * If the deleted location was the one currently being edited, the form is also cleared.
     *
     * @param location The [SavedLocation] entry to delete.
     */
    fun deleteLocation(location: SavedLocation) {
        val result = databaseHelper.deleteLocation(location.id)
        if (result > 0) {
            savedLocations = databaseHelper.getAllLocations()
            if (editingLocation?.id == location.id) {
                clearForm()
            }
        }
    }
    
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DarkBackground)
            .verticalScroll(rememberScrollState(), enabled = true)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        TopAppBar(
            title = { 
                Text(
                    "Manage Locations", 
                    color = TextWhite,
                    fontWeight = FontWeight.Bold
                ) 
            },
            navigationIcon = {
                IconButton(onClick = onBackClick) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextWhite
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = DarkSurface
            )
        )
        
        Spacer(modifier = Modifier.height(16.dp))
        
        Text(
            text = if (editingLocation != null) "Edit Location" else "Add New Location",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = TextWhite
        )
        
        // Location Name
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Location Name", color = TextSecondary) },
            placeholder = { Text("e.g., My Home, Office", color = TextTertiary) },
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CyanAccent,
                unfocusedBorderColor = DarkBorder,
                focusedLabelColor = CyanAccent,
                cursorColor = CyanAccent,
                focusedTextColor = TextWhite,
                unfocusedTextColor = TextWhite,
                unfocusedContainerColor = DarkCard,
                focusedContainerColor = DarkCard
            ),
            shape = RoundedCornerShape(12.dp),
            singleLine = true
        )
        
        // Voice Command
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Voice Command", color = TextSecondary) },
            placeholder = { Text("e.g., home, office, gym", color = TextTertiary) },
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CyanAccent,
                unfocusedBorderColor = DarkBorder,
                focusedLabelColor = CyanAccent,
                cursorColor = CyanAccent,
                focusedTextColor = TextWhite,
                unfocusedTextColor = TextWhite,
                unfocusedContainerColor = DarkCard,
                focusedContainerColor = DarkCard
            ),
            shape = RoundedCornerShape(12.dp),
            singleLine = true
        )
        
        Text(
            text = "This is what you'll say in voice commands: \"I need to go to $query\"",
            fontSize = 12.sp,
            color = CyanAccent,
            modifier = Modifier.padding(start = 4.dp)
        )
        
        // Latitude
        OutlinedTextField(
            value = latitude,
            onValueChange = { latitude = it },
            label = { Text("Latitude", color = TextSecondary) },
            placeholder = { Text("e.g., 9.9816", color = TextTertiary) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CyanAccent,
                unfocusedBorderColor = DarkBorder,
                focusedLabelColor = CyanAccent,
                cursorColor = CyanAccent,
                focusedTextColor = TextWhite,
                unfocusedTextColor = TextWhite,
                unfocusedContainerColor = DarkCard,
                focusedContainerColor = DarkCard
            ),
            shape = RoundedCornerShape(12.dp),
            singleLine = true
        )
        
        // Longitude
        OutlinedTextField(
            value = longitude,
            onValueChange = { longitude = it },
            label = { Text("Longitude", color = TextSecondary) },
            placeholder = { Text("e.g., 76.2999", color = TextTertiary) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CyanAccent,
                unfocusedBorderColor = DarkBorder,
                focusedLabelColor = CyanAccent,
                cursorColor = CyanAccent,
                focusedTextColor = TextWhite,
                unfocusedTextColor = TextWhite,
                unfocusedContainerColor = DarkCard,
                focusedContainerColor = DarkCard
            ),
            shape = RoundedCornerShape(12.dp),
            singleLine = true
        )
        
        // Error Message
        if (errorMessage.isNotEmpty()) {
            Text(
                text = errorMessage,
                color = StatusRed,
                fontSize = 14.sp,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
        
        // Success Message
        if (successMessage.isNotEmpty()) {
            Text(
                text = successMessage,
                color = StatusGreen,
                fontSize = 14.sp,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        
        // Save Button
        Button(
            onClick = { validateAndSaveLocation() },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (editingLocation != null) StatusYellow else CyanAccent,
                contentColor = DarkBackground
            ),
            shape = RoundedCornerShape(14.dp),
            elevation = ButtonDefaults.buttonElevation(
                defaultElevation = 8.dp,
                pressedElevation = 2.dp
            )
        ) {
            Text(
                text = if (editingLocation != null) "UPDATE LOCATION" else "SAVE LOCATION",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp
            )
        }
        
        if (editingLocation != null) {
            OutlinedButton(
                onClick = { clearForm() },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextWhite),
                border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(
                    brush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(DarkBorder, DarkBorder))
                )
            ) {
                Text("Cancel Edit")
            }
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        
        // Instructions Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(
                containerColor = DarkCardVariant
            )
        ) {
            Column(
                modifier = Modifier
                    .border(1.dp, DarkBorder, RoundedCornerShape(14.dp))
                    .padding(16.dp)
            ) {
                Text(
                    text = "How to use:",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextWhite
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "1. Enter location details\n2. Save the location\n3. In GPS Navigation, say: \"I need to go to [your query]\"\n4. The app will navigate to your saved location",
                    fontSize = 14.sp,
                    color = TextSecondary,
                    lineHeight = 20.sp
                )
            }
        }
        
        Spacer(modifier = Modifier.height(24.dp))
        
        // Saved Locations List
        if (savedLocations.isNotEmpty()) {
            Text(
                text = "Saved Locations",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = TextWhite,
                modifier = Modifier.padding(horizontal = 0.dp)
            )
            
            Spacer(modifier = Modifier.height(8.dp))
            
            savedLocations.forEach { location ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 0.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = DarkCardVariant
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .border(1.dp, DarkBorder, RoundedCornerShape(14.dp))
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = location.name,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextWhite
                            )
                            Text(
                                text = "Voice: \"${location.query}\"",
                                fontSize = 14.sp,
                                color = CyanAccent
                            )
                            Text(
                                text = "Lat: ${location.latitude}, Lng: ${location.longitude}",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                        
                        Row {
                            IconButton(
                                onClick = { editLocation(location) }
                            ) {
                                Icon(
                                    Icons.Default.Edit,
                                    contentDescription = "Edit",
                                    tint = CyanAccent
                                )
                            }
                            IconButton(
                                onClick = { showDeleteDialog = location }
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete",
                                    tint = StatusRed
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Text(
                text = "No saved locations yet. Add your first location above!",
                fontSize = 14.sp,
                color = TextSecondary,
                modifier = Modifier.padding(0.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
    
    // Delete Confirmation Dialog
    if (showDeleteDialog != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = null },
            containerColor = DarkCard,
            title = {
                Text("Delete Location", color = TextWhite)
            },
            text = {
                Text(
                    "Are you sure you want to delete '${showDeleteDialog!!.name}'? This action cannot be undone.",
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        deleteLocation(showDeleteDialog!!)
                        showDeleteDialog = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StatusRed
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Delete", color = TextWhite)
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showDeleteDialog = null },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Cancel", color = CyanAccent)
                }
            }
        )
    }
}
