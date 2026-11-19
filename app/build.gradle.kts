plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.secrets.gradle.plugin)
}

// The API key lives in secrets.properties (gitignored) with a fallback in
// local.defaults.properties. It is exposed as a manifest placeholder (Maps/Places
// meta-data) and as BuildConfig.MAPS_API_KEY (Navigation SDK key).
secrets {
    propertiesFileName = "secrets.properties"
    defaultPropertiesFileName = "local.defaults.properties"
}

android {
    namespace = "es.penlopjo.kovenav"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "es.penlopjo.kovenav"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // MAPS_API_KEY from secrets.properties is injected by the secrets plugin as
        // BuildConfig.MAPS_API_KEY and as the ${MAPS_API_KEY} manifest placeholder.
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
        isCoreLibraryDesugaringEnabled = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Lint findings are reviewed by hand (the SDK calls need permissions the app
    // already requests), so lint reports them without failing the build.
    lint {
        abortOnError = false
        warningsAsErrors = false
    }
    // The Navigation SDK ships locales for many languages; keep only the ones we
    // support so the APK stays small.
    androidResources {
        localeFilters += listOf(
            "en", "es", "fr", "de", "it", "pt", "nl", "pl", "cs", "sk", "hu",
            "ro", "bg", "hr", "sl", "sv", "da", "no", "fi", "el", "tr", "ru", "uk", "ar",
        )
    }
}

configurations.all {
    // The Navigation SDK bundles the Maps SDK. Places pulls in play-services-maps
    // only for LatLng, which the Navigation SDK already provides, so excluding it
    // avoids duplicate classes (Maps SDK and Navigation SDK cannot coexist).
    exclude(group = "com.google.android.gms", module = "play-services-maps")
}

dependencies {
    implementation(libs.google.navigation.sdk)
    implementation(libs.google.places.sdk)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.preference.ktx)
    implementation(libs.androidx.media)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
