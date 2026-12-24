import com.android.build.api.artifact.SingleArtifact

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
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // The key is never stored in this project. Without it, release builds come out unsigned.
    val keyFile = providers.environmentVariable("KEYSTORE_FILE").orNull
    if (!keyFile.isNullOrEmpty()) {
        signingConfigs.create("release") {
            storeFile = file(keyFile)
            storePassword = providers.environmentVariable("KEYSTORE_PASSWORD").get()
            keyAlias = "recorder"
            keyPassword = storePassword
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
}

/** Stops the build if the finished app asks for any permission that is not on this list. */
abstract class CheckPermissions : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val manifest: RegularFileProperty

    @get:Input
    abstract val allowed: SetProperty<String>

    @get:OutputFile
    abstract val result: RegularFileProperty

    @TaskAction
    fun check() {
        val found = Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"")
            .findAll(manifest.get().asFile.readText()).map { it.groupValues[1] }.toSet()
        val unexpected = found - allowed.get()
        if (unexpected.isNotEmpty()) throw GradleException("Permissions not allowed in this app: $unexpected")
        result.get().asFile.writeText(found.sorted().joinToString("\n"))
    }
}

val allowedPermissions = setOf(
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION",
    "android.permission.FOREGROUND_SERVICE_MICROPHONE",
    "android.permission.RECORD_AUDIO",
    "android.permission.SYSTEM_ALERT_WINDOW",
    "android.permission.POST_NOTIFICATIONS",
)

androidComponents.onVariants { variant ->
    val name = variant.name.replaceFirstChar { it.uppercase() }
    val check = tasks.register<CheckPermissions>("check${name}Permissions") {
        manifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
        allowed.set(allowedPermissions)
        result.set(layout.buildDirectory.file("permissions/${variant.name}.txt"))
    }
    tasks.matching { it.name == "assemble$name" }.configureEach { dependsOn(check) }
}
