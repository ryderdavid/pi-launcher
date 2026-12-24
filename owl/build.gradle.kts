// The language tiles are written in. It began as Omalauncher's (MIT, licenses/Omalauncher-MIT.txt), copied in its own commit.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { jvmToolchain(17) }

dependencies {
    testImplementation(libs.junit)
}
