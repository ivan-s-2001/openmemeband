plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Single source tree, two installable apps. No flags supplied keeps the existing full app.
val nutritionOnly = providers.gradleProperty("ombNutritionOnly").map { it == "true" }.orElse(false).get()
if (nutritionOnly) layout.buildDirectory.set(layout.projectDirectory.dir("build/nutrition"))

android {
    namespace = "club.touchtech.openmemeband"
    // 37.1: Compose 1.13 needs the API 37 minor release to compile against. targetSdk stays 37.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = if (nutritionOnly) "app.falseheat.openmemeband.nutrition" else "app.falseheat.openmemeband"
        buildConfigField("boolean", "NUTRITION_ONLY", nutritionOnly.toString())
        minSdk = 29
        targetSdk = 37
        // Signed CI allocates a versionCode above every published version. Debug builds have their own package.
        versionCode = System.getenv("OMB_VERSION_CODE")?.toIntOrNull() ?: 63
        // Stable release CI bumps this patch automatically when the previous tag reaches it.
        val baseVersionName = "0.0.23"
        versionName = System.getenv("OMB_VERSION_NAME")?.ifBlank { null } ?: baseVersionName
        // The stable-release workflow enables the updater only in its release variant; debug and local builds stay off.
        val channel = System.getenv("OMB_UPDATE_CHANNEL").orEmpty().filter { it in 'a'..'z' }
        buildConfigField("String", "UPDATE_CHANNEL", "\"$channel\"")
    }

    signingConfigs {
        getByName("debug") {
            // A shared debug key here (gitignored) lets your debug builds update each other across
            // machines. Without it, debug builds use the machine's own default debug key.
            val shared = file("debug.keystore")
            if (shared.isFile) {
                storeFile = shared
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        // Release APKs stay unsigned in Gradle. A separate CI job signs the verified artifact.
        // The Android private key is never passed to project build scripts.
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Russian localization is being added incrementally; Android falls back to default strings.
    // Keep MissingTranslation visible in reports, but retain fatal checks for invalid resources and code.
    lint {
        warning += "MissingTranslation"
        // Band code is compiled but unreachable in the nutrition edition and has no band permissions.
        // Full CI still checks missing permissions on that same source; keep other lite lint checks.
        if (nutritionOnly) disable += "MissingPermission"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets {
        // CI puts the signed band apps here (bandapps/omb-nav.rpk) before assembling; local builds
        // without them just don't offer the bundled install.
        getByName("main") {
            if (nutritionOnly) {
                manifest.srcFile("src/nutrition/AndroidManifest.xml")
            } else {
                assets.directories.add("build/generated/bandapps")
            }
        }
    }
}

dependencies {
    implementation(project(":protocol"))
    testImplementation("junit:junit:4.13.2")
    // Real JSON for local JVM catalogue boundary tests; Android supplies it in the app.
    testImplementation("org.json:json:20250517")

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.datastore.preferences)
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation(libs.core.ktx)
    implementation(libs.health.connect)
    // Reads the password-protected Mi Fitness export (ZipCrypto or AES). Apache-2.0.
    implementation(libs.zip4j)
    implementation(libs.zxing.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
}
