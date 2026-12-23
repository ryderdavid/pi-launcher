import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val version = providers.gradleProperty("pi.version").get()
val (major, minor, patch) = version.split(".").map(String::toInt)

// This app's own key. The password comes from the Keychain through scripts/build-apk.sh.
val signingFile = providers.environmentVariable("PIL_KEYSTORE").orNull
val signingPassword = providers.environmentVariable("PIL_PW").orNull

// Firebase settings stay out of git. Without the file the app builds and works, but gets no pushes.
val firebase = file("google-services.json").takeIf { it.exists() }?.let {
    val json = JsonSlurper().parse(it) as Map<*, *>
    val project = json["project_info"] as Map<*, *>
    val client = (json["client"] as List<Map<*, *>>).first { c -> ((c["client_info"] as Map<*, *>)["android_client_info"] as Map<*, *>)["package_name"] == "com.ryderdavid.pilauncher" }
    mapOf(
        "google_app_id" to (client["client_info"] as Map<*, *>)["mobilesdk_app_id"].toString(),
        "gcm_defaultSenderId" to project["project_number"].toString(),
        "project_id" to project["project_id"].toString(),
        "google_api_key" to ((client["api_key"] as List<Map<*, *>>).first()["current_key"]).toString(),
    )
}.orEmpty()

android {
    namespace = "com.ryderdavid.pilauncher"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "com.ryderdavid.pilauncher"
        minSdk = 36
        targetSdk = 36
        versionCode = major * 10_000 + minor * 100 + patch
        versionName = version
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        firebase.forEach { (name, value) -> resValue("string", name, value) }
    }
    signingConfigs {
        create("own") {
            if (signingFile != null) {
                storeFile = file(signingFile)
                storePassword = signingPassword
                keyAlias = "pi-launcher"
                keyPassword = signingPassword
            }
        }
    }
    buildTypes {
        // Installs beside the real one, so tests never touch its data.
        debug { applicationIdSuffix = ".dev"; resValue("string", "app_name", "Pi dev") }
        release {
            resValue("string", "app_name", "Pi")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signingFile != null) signingConfig = signingConfigs.getByName("own")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The notices of what this app is made with travel inside it.
    sourceSets.getByName("main").assets.srcDir(rootProject.file("licenses"))
    buildFeatures { compose = true; buildConfig = true; resValues = true }
    packaging { resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/LICENSE*") }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "3g"
                it.maxParallelForks = 3
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                it.systemProperty("roborazzi.test.record", providers.gradleProperty("pictures").getOrElse("false"))
                it.systemProperty("pi.slow", providers.gradleProperty("slow").getOrElse("false"))
            }
        }
    }
    dependenciesInfo { includeInApk = false; includeInBundle = false }
    lint { abortOnError = true; warningsAsErrors = false; checkReleaseBuilds = false }
}

dependencies {
    implementation(project(":owl"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)
    implementation(libs.agui.core)
    implementation(libs.biometric)
    implementation(libs.window)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.code.scanner)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.window.testing)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)

    androidTestImplementation(libs.test.runner)
    androidTestImplementation(libs.test.junit)
    androidTestImplementation(libs.uiautomator)
}

// Gradle's own device tasks run on every phone that is connected, and the owner's daily phone may be
// one of them. scripts/device-tests.sh names its device instead.
tasks.configureEach {
    if (name.startsWith("connected") || name.matches(Regex("(un)?install[A-Z].*")) || name.startsWith("device")) {
        doFirst { throw GradleException("Use scripts/device-tests.sh: this task would touch every connected phone.") }
    }
}
