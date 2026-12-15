plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.barograph"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.example.barograph"
        minSdk = 23
        targetSdk = 28
        versionCode = 1
        versionName = "1.0"
    }
}
dependencies {
    implementation("androidx.core:core:1.15.0")
}
