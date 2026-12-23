plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.lbj.railwaywarning"
    compileSdk = 35
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    defaultConfig {
        applicationId = "com.lbj.railwaywarning"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }
    dependencies {
        implementation("com.github.mik3y:usb-serial-for-android:3.8.1")
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
