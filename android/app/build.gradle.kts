plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "page.chek.app"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "page.chek.app"
        minSdk = 28
        targetSdk = 37
        // Matches the iOS app's marketing version. Play only needs versionCode
        // to rise with each upload; it starts at 1 because page.chek.app is a
        // new listing, unlike iOS, which carries on Chibi Manga's build numbers.
        versionCode = 2
        versionName = "2.4"
    }

    // CI signs releases with the Chek release key, which it reads from the
    // ANDROID_KEYSTORE_* secrets (see .github/workflows/android-release.yml).
    // Android only installs an update signed with the same key as the app
    // already on the phone, so every public APK must use this one key.
    val releaseKeystore = System.getenv("ANDROID_KEYSTORE_FILE")?.let(::file)
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storeType = "PKCS12"
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = "chek"
                // A PKCS12 store has one password for the store and its key.
                keyPassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            // R8 removes the material-icons-extended icons nothing uses, and
            // resource shrinking then drops the resources left unreferenced.
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the release key, as on a developer's machine, release
            // builds are signed with the debug key so they can still be
            // installed for testing. Those can't update a published APK.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // Robolectric fetches Android itself, from the mirror settings.gradle.kts uses.
                it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.splashscreen)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.adaptive)
    implementation(libs.compose.icons)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.work)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    debugImplementation(libs.compose.ui.test.manifest)
}

// The big-library benchmark, which only runs when asked for:
//   ./gradlew :app:testDebugUnitTest --tests '*LibraryBenchmark*' -Pbench
val bench = providers.gradleProperty("bench").isPresent
val benchItems = providers.gradleProperty("bench.items").orNull
val benchSeed = providers.gradleProperty("bench.seed").isPresent
val benchSeedFolder = layout.buildDirectory.dir("bench/seed").get().asFile.path
tasks.withType<Test>().configureEach {
    if (bench) {
        systemProperty("chek.bench", "true")
        benchItems?.let { systemProperty("chek.bench.items", it) }
        if (benchSeed) systemProperty("chek.bench.seed", benchSeedFolder)
        maxHeapSize = "2g"
        testLogging.showStandardStreams = true
        // Timings are the point, so a run is never taken from the cache.
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
    }
}
