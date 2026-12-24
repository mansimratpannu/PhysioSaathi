// Build file for the app module.
// Note: Android Gradle Plugin 9 has Kotlin support built in, so we only add the Compose compiler plugin.
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)   // code generator used by Room
}

// Firebase (Auth + Firestore) is configured by app/google-services.json, committed
// to the repository so CI builds have cloud backup enabled (it holds project
// identifiers, not a password). The google-services plugin is applied only when
// that file is present, so a checkout without it still builds; the app then reports
// cloud backup as "not set up" rather than crashing. See FIREBASE_SETUP.md.
val hasGoogleServices = file("google-services.json").exists()
if (hasGoogleServices) {
    apply(plugin = "com.google.gms.google-services")
}

// ---------------------------------------------------------------------------------------------
// Release signing.
//
// The upload key never goes in the repository. Its location and passwords come from either
// local.properties (on your own computer) or environment variables (on a build server), with
// the environment winning when both are set:
//
//   local.properties             environment variable
//   releaseStoreFile=...         PHYSIO_RELEASE_STORE_FILE      path to the .jks / .keystore
//   releaseStorePassword=...     PHYSIO_RELEASE_STORE_PASSWORD
//   releaseKeyAlias=...          PHYSIO_RELEASE_KEY_ALIAS
//   releaseKeyPassword=...       PHYSIO_RELEASE_KEY_PASSWORD
//
// A relative store path is read from the repository root (where local.properties is).
//
// With none of the four set, a release build still builds -- it just comes out unsigned, which
// is what CI does to prove that shrinking has not broken the build. Play will refuse an unsigned
// bundle, so nothing unsigned can reach patients by accident. With only some of them set, the
// build stops and names what is missing, rather than quietly producing an unsigned bundle that
// somebody then tries to upload.
// ---------------------------------------------------------------------------------------------
val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

fun releaseSetting(property: String, environment: String): String? =
    (System.getenv(environment) ?: localProperties.getProperty(property))?.trim()?.takeIf { it.isNotEmpty() }

val releaseSigning = mapOf(
    "releaseStoreFile / PHYSIO_RELEASE_STORE_FILE" to releaseSetting("releaseStoreFile", "PHYSIO_RELEASE_STORE_FILE"),
    "releaseStorePassword / PHYSIO_RELEASE_STORE_PASSWORD" to releaseSetting("releaseStorePassword", "PHYSIO_RELEASE_STORE_PASSWORD"),
    "releaseKeyAlias / PHYSIO_RELEASE_KEY_ALIAS" to releaseSetting("releaseKeyAlias", "PHYSIO_RELEASE_KEY_ALIAS"),
    "releaseKeyPassword / PHYSIO_RELEASE_KEY_PASSWORD" to releaseSetting("releaseKeyPassword", "PHYSIO_RELEASE_KEY_PASSWORD"),
)
val hasReleaseSigning = releaseSigning.values.all { it != null }
if (!hasReleaseSigning && releaseSigning.values.any { it != null }) {
    val missing = releaseSigning.filterValues { it == null }.keys.joinToString(", ")
    throw GradleException("Release signing is half set up. Missing: $missing. See RELEASE_CHECKLIST.md.")
}

android {
    namespace = "com.physiosaathi"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.physiosaathi"
        minSdk = 26
        targetSdk = 37
        // versionCode is what Play compares: every bundle uploaded to Play, to any track, needs a
        // higher number than the last one, and it can never go back down. Add 1 for each upload.
        // versionName is only what people see in the store. See RELEASE_CHECKLIST.md.
        versionCode = 1
        versionName = "0.1.0"

        // Needed to run anything in src/androidTest (the migration tests) on a device.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // The OAuth "Web application" client id that Google signs its id tokens for.
        //
        // Read from local.properties, which is not in the repository, so a checkout without
        // one still builds -- it just builds without the Google button, which the login screen
        // handles rather than crashing. It is not a secret (every copy of an app ships its
        // own), but it is per-project configuration, and baking one developer's into the
        // source would quietly sign everybody else's build in to the wrong project.
        // Read by hand rather than with java.util.Properties: inside android {}, "java"
        // resolves to the Java plugin's extension, not the package.
        val googleClientId: String = rootProject.file("local.properties")
            .takeIf { it.exists() }
            ?.readLines()
            ?.firstOrNull { it.trimStart().startsWith("googleWebClientId=") }
            ?.substringAfter("=")
            ?.trim()
            .orEmpty()
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleClientId\"")
        // Whether this build carries a Firebase project (see the top of this file).
        buildConfigField("boolean", "FIREBASE_CONFIGURED", hasGoogleServices.toString())
        // Empty means the real project. Only a debug build can say otherwise, below.
        buildConfigField("String", "FIREBASE_EMULATOR_HOST", "\"\"")
    }

    signingConfigs {
        // Every debug build, here and on GitHub, is signed with the one throwaway key in the repo.
        // It is the key Firebase has a Google sign-in client for, and builds from either place
        // install over each other. See .github/ci/README.md.
        getByName("debug") {
            storeFile = rootProject.file(".github/ci/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseSigning.getValue("releaseStoreFile / PHYSIO_RELEASE_STORE_FILE")!!)
                storePassword = releaseSigning.getValue("releaseStorePassword / PHYSIO_RELEASE_STORE_PASSWORD")
                keyAlias = releaseSigning.getValue("releaseKeyAlias / PHYSIO_RELEASE_KEY_ALIAS")
                keyPassword = releaseSigning.getValue("releaseKeyPassword / PHYSIO_RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // ./gradlew installDebug -PfirebaseEmulatorHost=127.0.0.1 runs the whole app, both
            // sides of it, against Firebase on this computer. See FIREBASE_SETUP.md.
            val emulatorHost = providers.gradleProperty("firebaseEmulatorHost").orNull.orEmpty()
            buildConfigField("String", "FIREBASE_EMULATOR_HOST", "\"$emulatorHost\"")
        }
        release {
            // R8: removes unused code and shortens names (the dex was 35.7 MB unshrunk), and
            // then removes resources nothing points at. The rules that keep MediaPipe, Room and
            // Credential Manager working are in proguard-rules.pro. MediaPipe reaches some of
            // its classes by reflection from native code, which no unit test exercises -- so
            // after any change to these rules, try pose detection on a real phone with a
            // release build before uploading.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        // For GOOGLE_WEB_CLIENT_ID below.
        buildConfig = true
    }

    // The in-app language picker needs ALL languages inside the app. Without this, Google Play
    // would only install the phone's own language and Punjabi/Hindi could be missing.
    bundle {
        language {
            enableSplit = false
        }
    }

    // MigrationTestHelper reads the committed schema JSON at runtime, so the schemas folder has
    // to travel with the test APK as assets. Without this the migration tests fail with
    // "Cannot find the schema file in the assets folder".
    sourceSets {
        getByName("androidTest") {
            assets.srcDirs(files("$projectDir/schemas"))
        }
    }

    // The JVM tests in src/test that need Android (ViewModels, Room, the screens) run on
    // Robolectric, which needs the app's merged resources to look strings up and draw screens.
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.maxHeapSize = "2g" }
        }
    }

    // Only ship the languages we actually translate (keeps the APK small).
    androidResources {
        localeFilters += listOf("en", "pa", "hi")
        // MediaPipe reads the model straight from the APK, so it must not be compressed.
        noCompress += "task"
    }
}

// Room writes the database layout to app/schemas as JSON. Those files are committed: a migration
// is written against the previous version's layout, and Room can only check one it has on disk.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)          // needed for the in-app language picker
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)

    // Signing in with Google, through Credential Manager (the Google Sign-In SDK it replaced
    // is deprecated). credentials-play-services-auth is the part that actually talks to
    // Google Play services, and is why the button has to be hidden on a phone without them.
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.google.id)

    // Cloud backup and family/doctor sharing: Firebase Auth + Firestore.
    // Deliberately no Analytics and no Crashlytics: nothing about a patient's
    // recovery is measured or reported. See PRIVACY.md and FIREBASE_SETUP.md.
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)

    // Pin kotlinx-serialization for the whole app.
    //
    // Navigation Compose brings 1.7.3; Room's migration code is built against 1.8.1. On the app
    // itself that difference never shows, because the app does not read schema JSON at runtime.
    // The migration tests do, and they died with AbstractMethodError inside the serializer.
    //
    // The fix belongs here rather than in the test dependencies: AGP resolves the androidTest
    // classpath consistently with the app's, so the test classpath takes whatever version the
    // app settles on and cannot be raised on its own.
    implementation(platform(libs.kotlinx.serialization.bom))

    // Local database (Room). KSP generates the database code at build time.
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Camera (CameraX) and body tracking (MediaPipe Pose Landmarker)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mediapipe.tasks.vision) {
        // MediaPipe also brings an on-device LLM runtime (~48 MB) that only the Image Embedder
        // task uses. Pose detection does not need it, so we leave it out to keep the app small.
        exclude(group = "com.google.ai.edge.litertlm")
        // NOT excluded, though it is tempting: MediaPipe brings Google's telemetry uploader
        // (com.google.android.datatransport, "Cloud Client Telemetry"). While the app had no
        // INTERNET permission it could not send anything, so nobody had to care. Now that the
        // app may go online, it can.
        //
        // Removing it at the dependency level was tried and reverted. MediaPipe's
        // TasksStatsLoggerFactory builds TasksStatsProtoLogger unconditionally -- there is a
        // TasksStatsDummyLogger in the AAR but nothing selects it -- and that logger holds a
        // RemoteLoggingClient which references the datatransport classes directly. Excluding
        // them compiles cleanly and would, in all likelihood, throw NoClassDefFoundError the
        // moment a Pose Landmarker is created, which is the whole app. It must be tried on a
        // real phone before it goes anywhere near a release.
    }

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    // Android on the JVM, so the screens' ViewModels, the database upgrades and a few screens
    // can be tested on every push without a phone. Robolectric supplies Android itself;
    // androidx.test.ext:junit gives the AndroidJUnit4 runner and ApplicationProvider.
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    // The empty activity the Compose test rule shows a screen in. Debug builds only: it never
    // reaches a release, and unit tests run against the debug variant.
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // Instrumented tests: they need a device or emulator, and are run with
    // `.\gradlew.bat connectedDebugAndroidTest`. Only the database migrations are tested this
    // way; everything that can be tested without Android is in src/test instead.
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.room.testing)
}
