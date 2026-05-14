package com.example.visionmate.navigation

/**
 * All navigable destinations. Uses a manual `mutableStateListOf<Screen>` back-stack
 * in [MainActivity] — push to navigate forward, removeLast() to go back.
 */
enum class Screen(val route: String) {
    Login("login"),
    Register("register"),
    Home("home"),
    CameraStream("camera_stream"),
    ObstacleDetection("obstacle_detection"),
    OCRTextRecognition("ocr_text_recognition"),
    GPSNavigation("gps_navigation"),
    AddLocation("add_location"),
    Profile("profile"),
    /** First-time profile setup; functionally identical to [Profile] with isFirstTimeSetup=true. */
    ProfileSetup("profile_setup"),
    /** Onboarding for granting system permissions (notification, battery, accessibility). */
    Onboarding("onboarding")
}
