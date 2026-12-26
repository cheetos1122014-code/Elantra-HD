plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.cardash.elantra"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.cardash.elantra"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        create("carDebug") {
            val envStore = System.getenv("KEYSTORE_FILE")
            storeFile = if (!envStore.isNullOrBlank()) file(envStore) else file("car-debug.keystore")
            storePassword = System.getenv("STORE_PASSWORD") ?: "elantra_car_dash"
            keyAlias = System.getenv("KEY_ALIAS") ?: "elantra"
            keyPassword = System.getenv("KEY_PASSWORD") ?: "elantra_car_dash"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("carDebug")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.viewpager2:viewpager2:1.0.0")
    implementation("org.osmdroid:osmdroid-android:6.1.18")
}
