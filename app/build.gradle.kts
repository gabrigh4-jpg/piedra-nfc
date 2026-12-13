plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Cada compilación en GitHub sube el número de versión, así el APK nuevo se instala encima del viejo.
val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.gabri.piedranfc"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.gabri.piedranfc"
        minSdk = 26
        targetSdk = 34
        versionCode = buildNumber
        versionName = "1.$buildNumber"
    }

    // Firma fija: si cambiara, Android no dejaría actualizar sin desinstalar (y perderías tus pegatinas).
    signingConfigs {
        create("release") {
            storeFile = file("piedra.jks")
            storePassword = "piedranfc"
            keyAlias = "piedra"
            keyPassword = "piedranfc"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}
