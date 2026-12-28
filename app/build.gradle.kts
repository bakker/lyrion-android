plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

// Build identity for bug reports: the GitHub Actions run number and commit, empty for local builds.
val ciRunNumber: String = System.getenv("GITHUB_RUN_NUMBER").orEmpty()

// Version comes from the release tag in CI (see .github/workflows/release.yml).
val appVersionName = providers.gradleProperty("appVersionName").getOrElse("0.1.0-dev")
// Every CI build gets a higher version code than the one before, so Android, and Android Auto
// (which remembers per package and version whether it accepts an app), see each nightly as a
// new version. Local builds stay at 1.
val appVersionCode = providers.gradleProperty("appVersionCode").map { it.toInt() }
    .getOrElse(ciRunNumber.toIntOrNull() ?: 1)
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
val nightlyKeystorePath: String? = System.getenv("NIGHTLY_KEYSTORE_PATH")

android {
    namespace = "io.github.bakker.lyrion.app"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "io.github.bakker.lyramp"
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
        // Nightly builds are signed with a private key from the NIGHTLY_KEYSTORE_* repository
        // secrets, so a newer nightly installs over an older one and nobody else can sign an APK
        // that does. Without them (local builds, pull requests from forks) Android's own
        // per-machine debug key is used.
        if (nightlyKeystorePath != null) {
            getByName("debug") {
                storeFile = file(nightlyKeystorePath)
                storePassword = System.getenv("NIGHTLY_STORE_PASSWORD")
                keyAlias = System.getenv("NIGHTLY_KEY_ALIAS")
                keyPassword = System.getenv("NIGHTLY_KEY_PASSWORD")
            }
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

    // The built-in Tailscale is native code (about 7 MB compressed per CPU type), so each CPU type
    // gets its own APK, plus a universal one. Play builds an app bundle and splits it itself.
    // ARM only: no phone that LyrAMP targets is x86/x86_64 (that's emulators and some Chromebooks).
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    packaging {
        // Compressed in the APK: a much smaller download for GitHub and F-Droid users.
        jniLibs.useLegacyPackaging = true
        // ARM only (see splits): drop the x86 code that libraries bring along, universal APK too.
        jniLibs.excludes += setOf("lib/x86/**", "lib/x86_64/**")
    }

    testOptions {
        unitTests {
            // Screenshot tests (Robolectric + Roborazzi) render the real Compose UI on the JVM.
            isIncludeAndroidResources = true
            all { it.systemProperty("roborazzi.test.record", "true") }
        }
    }

    dependenciesInfo {
        // F-Droid asks for this block to be left out of APKs.
        includeInApk = false
        includeInBundle = false
    }
}

// The built-in Tailscale (tailscale/, Go) is built into an Android library with gomobile.
// It needs Go and the NDK; see tailscale/README.md.
val tailscaleAar = layout.projectDirectory.file("libs/tsbridge.aar")
val buildTailscale by tasks.registering(Exec::class) {
    description = "Builds the built-in Tailscale (Go, via gomobile) into app/libs/tsbridge.aar."
    val goDir = rootProject.layout.projectDirectory.dir("tailscale")
    inputs.files(
        fileTree(goDir) {
            include("**/*.go", "go.mod", "go.sum", "build-aar.sh")
            exclude("**/*_test.go", "internal/**", ".bin/**")
        },
    )
    outputs.file(tailscaleAar)
    workingDir(goDir)
    val sdkDir = androidComponents.sdkComponents.sdkDirectory
    doFirst { environment("ANDROID_HOME", sdkDir.get().asFile.path) }
    commandLine("bash", "build-aar.sh", tailscaleAar.asFile.path)
}
tasks.named("preBuild") { dependsOn(buildTailscale) }

dependencies {
    implementation(project(":core"))
    implementation(files(tailscaleAar))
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
    implementation(libs.work.runtime)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
