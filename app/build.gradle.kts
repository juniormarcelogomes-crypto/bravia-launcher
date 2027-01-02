plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.joao.bravialauncher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.joao.bravialauncher"
        minSdk = 28 // Android TV 9 (Pie)
        targetSdk = 34
        versionCode = 3
        versionName = "1.2"

        buildConfigField("String", "TMDB_API_KEY", "\"${System.getenv("TMDB_API_KEY") ?: ""}\"")
        buildConfigField("String", "API_FOOTBALL_KEY", "\"${System.getenv("API_FOOTBALL_KEY") ?: ""}\"")

        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        getByName("debug") {
            // Chave fixa vinda dos Secrets do GitHub (ver build.yml)
            val path = System.getenv("KEYSTORE_FILE")
            if (path != null) {
                storeFile = file(path)
                storeType = "pkcs12"
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = "bravia"
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("dev.mobile:dadb:1.2.7") {
        // A biblioteca arrasta o JUnit, que quebra o empacotamento do APK
        exclude(group = "org.junit.jupiter")
        exclude(group = "org.junit.platform")
    }
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
