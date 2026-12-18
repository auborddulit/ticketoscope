plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Signature : le fichier .jks et ses mots de passe ne sont JAMAIS dans le dépôt.
// Sur GitHub, ils viennent des « secrets » du dépôt (voir .github/workflows/build.yml et SIGNATURE.md).
// Sur un ordinateur, on peut définir les mêmes variables d'environnement pour signer en local.
val keystorePath: String? = System.getenv("TICKETOSCOPE_KEYSTORE")?.takeIf { it.isNotBlank() }

// Le numéro de version augmente à chaque compilation sur GitHub, pour que les mises à jour s'installent par-dessus.
val buildNumber: Int = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "fr.ticketoscope"
    compileSdk = 35

    defaultConfig {
        applicationId = "fr.ticketoscope"
        minSdk = 29
        targetSdk = 34
        versionCode = buildNumber
        versionName = "1.2.$buildNumber"
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("TICKETOSCOPE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("TICKETOSCOPE_KEY_ALIAS")
                keyPassword = System.getenv("TICKETOSCOPE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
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
    // Kit graphisme commun : couleurs, police Outfit et textes (ressources seulement)
    implementation(project(":kit-base"))
}
