// A small app that device tests install and remove: something to find in the list of apps, a chat and a player. It is never shipped.
plugins { alias(libs.plugins.android.application) }

android {
    namespace = "com.ryderdavid.pilauncher.fixture"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig { minSdk = 36; targetSdk = 36; versionCode = 1; versionName = "1" }
}
tasks.configureEach {
    if (name.startsWith("connected") || name.matches(Regex("(un)?install[A-Z].*")) || name.startsWith("device")) {
        doFirst { throw GradleException("Use scripts/device-tests.sh: this task would touch every connected phone.") }
    }
}
