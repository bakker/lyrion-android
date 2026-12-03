plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

// Version comes from the release tag in CI (see .github/workflows/release.yml).
val appVersionName = providers.gradleProperty("appVersionName").getOrElse("0.1.0-dev")
val appVersionCode = providers.gradleProperty("appVersionCode").map { it.toInt() }.getOrElse(1)

// Build identity for bug reports: the GitHub Actions run number and commit, empty for local builds.
val ciRunNumber: String = System.getenv("GITHUB_RUN_NUMBER").orEmpty()
val ciCommit: String = System.getenv("GITHUB_SHA").orEmpty()
val isPrerelease = appVersionName.contains('-')
// Pre-release and nightly builds carry the run and short commit, e.g. 0.1.0-dev+57.ab12cd3.
val fullVersionName = if (isPrerelease && ciRunNumber.isNotEmpty() && ciCommit.isNotEmpty()) {
    "$appVersionName+$ciRunNumber.${ciCommit.take(7)}"
} else {
    appVersionName
}

// Release signing is read from environment variables so no key material lives in the repo.
val keystorePath: String? = System.getenv("SIGNING_KEYSTORE_PATH")

android {
    namespace = "io.github.bakker.lyrion.app"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "io.github.bakker.lyrion"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = fullVersionName
        buildConfigField("String", "ISSUE_REPO", "\"bakker/Lyrion-android\"")
        buildConfigField("boolean", "IS_PRERELEASE", isPrerelease.toString())
        buildConfigField("String", "CI_RUN_NUMBER", "\"$ciRunNumber\"")
        buildConfigField("String", "GIT_COMMIT", "\"$ciCommit\"")
    }

    signingConfigs {
        // A committed, non-secret debug key: every CI debug build is signed the same way,
        // so a newer nightly APK installs over an older one.
        getByName("debug") {
            storeFile = file("debug-signing.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    dependenciesInfo {
        // F-Droid asks for this block to be left out of APKs.
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.coil.compose)
    implementation(libs.media3.session)
    implementation(libs.media3.datasource)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.coil.network.okhttp)
}
