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
        // Convention: bump versionCode on every build that gets installed (phone or
        // bench), and versionName per field-verified milestone. The field notes in
        // tmp/ name the build, so the two must never repeat.
        versionCode = 2
        versionName = "1.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // MAPS_API_KEY from secrets.properties is injected by the secrets plugin as
        // BuildConfig.MAPS_API_KEY and as the ${MAPS_API_KEY} manifest placeholder.
    }

    buildTypes {
        release {
            // AGP 9's unified switch: `enable = true` turns on R8 code shrinking AND resource
            // optimization (it replaces isMinifyEnabled + isShrinkResources). Safe here because the
            // app code has no reflection, the manifest components are kept by AGP, and the
            // Navigation/Maps SDKs ship consumer ProGuard rules. Debug builds are untouched, so the
            // dev/bench workflow does not change. A release build still needs a device pass (Maps/Nav
            // render under R8) before it ships.
            optimization {
                enable = true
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
    // The hand-reviewed findings (the SDK location calls need permissions the app
    // already requests) live in lint-baseline.xml; everything not in the baseline is
    // new, and a new error fails the build. Warnings are reported, never fatal.
    lint {
        baseline = file("lint-baseline.xml")
        abortOnError = true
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
