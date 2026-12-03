plugins { id("com.android.application") }

android {
    namespace = "com.example.batterybridge"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.batterybridge"
        minSdk = 24
        targetSdk = 33
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        getByName("release") { isMinifyEnabled = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
