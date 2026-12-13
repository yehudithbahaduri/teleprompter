plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// חתימה: מגיעה ממשתני סביבה שה-workflow מגדיר מתוך GitHub Secrets.
val signingStoreFile: String? = System.getenv("SIGNING_KEYSTORE_FILE")
val signingPassword: String? = System.getenv("SIGNING_PASSWORD")
val hasSigning = !signingStoreFile.isNullOrBlank() && !signingPassword.isNullOrBlank()

android {
    namespace = "com.yehudit.prompter"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.yehudit.prompter"
        minSdk = 30
        targetSdk = 35
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("VERSION_NAME") ?: "1.0-dev"
    }

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = file(signingStoreFile!!)
                storeType = "pkcs12"
                storePassword = signingPassword
                keyAlias = System.getenv("SIGNING_KEY_ALIAS") ?: "prompter"
                keyPassword = signingPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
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
