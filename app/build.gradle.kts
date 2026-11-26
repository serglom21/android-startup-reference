import io.sentry.android.gradle.extensions.InstrumentationFeature
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("io.sentry.android.gradle")
}

val sentrySdk = providers.gradleProperty("sentrySdkVersion").get()
val sentryPlugin = providers.gradleProperty("sentryPluginVersion").get()
val fileIo = providers.gradleProperty("fileIo").orElse("false").get() == "true"

val localProperties =
    Properties().apply {
        val file = rootProject.file("local.properties")
        if (file.exists()) {
            file.inputStream().use { load(it) }
        }
    }
val sentryDsn = localProperties.getProperty("SENTRY_DSN")?.trim().orEmpty()
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

android {
    namespace = "dev.sample.startupref"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.sample.startupref"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "SENTRY_SDK", "\"$sentrySdk\"")
        buildConfigField("String", "SENTRY_PLUGIN", "\"$sentryPlugin\"")
        buildConfigField("String", "SENTRY_DSN", "\"$sentryDsn\"")
        buildConfigField("String", "STARTUP_MODE", "\"before\"")
    }

    flavorDimensions += "fileio"
    productFlavors {
        create("fileIoOff") {
            dimension = "fileio"
            buildConfigField("boolean", "FILE_IO_ENABLED", "false")
        }
        create("fileIoOn") {
            dimension = "fileio"
            buildConfigField("boolean", "FILE_IO_ENABLED", "true")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }

    packaging {
        resources {
            excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
        }
    }
}

// Plugin 6.24.0 applies one instrumentation feature set to the whole build.
// Build one flavor per invocation and pass the matching -PfileIo value.
gradle.taskGraph.whenReady {
    val names = allTasks.map { it.path }
    val wantsOn = names.any { it.contains("FileIoOn") }
    val wantsOff = names.any { it.contains("FileIoOff") }
    if (wantsOn && wantsOff) {
        throw GradleException(
            "Build one file-I/O flavor at a time. Plugin 6.24.0 applies one instrumentation set per build.",
        )
    }
    if (wantsOn && !fileIo) {
        throw GradleException("fileIoOn requires -PfileIo=true")
    }
    if (wantsOff && fileIo) {
        throw GradleException("fileIoOff requires -PfileIo=false (or omit -PfileIo)")
    }
}

sentry {
    includeProguardMapping.set(false)
    autoUploadProguardMapping.set(false)
    uploadNativeSymbols.set(false)

    autoInstallation {
        enabled.set(true)
        sentryVersion.set(sentrySdk)
    }

    tracingInstrumentation {
        enabled.set(true)
        features.set(
            setOfNotNull(
                InstrumentationFeature.OKHTTP,
                InstrumentationFeature.FILE_IO.takeIf { fileIo },
            ),
        )
    }
}

configurations.configureEach {
    exclude(group = "io.sentry", module = "sentry-android-ndk")
    exclude(group = "io.sentry", module = "sentry-native-ndk")
    resolutionStrategy.eachDependency {
        if (requested.group == "io.sentry" &&
            requested.name != "sentry-android-ndk" &&
            requested.name != "sentry-native-ndk"
        ) {
            useVersion(sentrySdk)
            because("Keep every io.sentry artifact on $sentrySdk. Plugin 6.24.0 catalogs 8.61.0.")
        }
    }
}

dependencies {
    implementation("io.sentry:sentry-android:$sentrySdk")
    implementation("io.sentry:sentry-okhttp:$sentrySdk")
    implementation("io.sentry:sentry-android-fragment:$sentrySdk")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
