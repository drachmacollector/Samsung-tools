plugins {
    alias(libs.plugins.android.application)
}

// Every commit gets a higher number, so Android always accepts the newer app as an update.
val commitCount = providers.exec { commandLine("git", "rev-list", "--count", "HEAD") }
    .standardOutput.asText.map { it.trim().toInt() }

android {
    namespace = "com.drachmacollector.screenrecorder"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.drachmacollector.screenrecorder"
        minSdk = 30
        targetSdk = 36
        versionCode = commitCount.get()
        versionName = "0.1.${commitCount.get()}"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation(libs.junit)
}
