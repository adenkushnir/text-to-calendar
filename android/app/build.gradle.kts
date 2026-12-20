// Build settings for the Datebook app: Android versions, release signing, Compose, and the libraries it uses
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}
android {
    namespace = "io.github.adenkushnir.datebook"
    compileSdk = 37
    defaultConfig {
        applicationId = "io.github.adenkushnir.datebook"
        minSdk = 29
        targetSdk = 37
        versionCode = 10
        versionName = "1.8.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with this PC's debug key, so a release installs over the app already on the phone and the Maps
            // and Gmail setups (which know that key's fingerprint) keep working; it's never going on the Play Store
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}
// Samsung's Health Data SDK can't be shared in this public repo, so it's only used when its file is in app/libs;
// without it a stand-in builds that says Samsung Health isn't available
val samsungHealth = fileTree("libs") { include("samsung-health-data-api*.aar") }
android.sourceSets.getByName("main").kotlin.srcDir(if (samsungHealth.isEmpty) "src/nohealth/java" else "src/samsung/java")
kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.anthropic.java)
    implementation(libs.jackson.kotlin)  // already inside the Claude SDK; Deliberate's Undo uses it too
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.mlkit.entity.extraction)
    implementation(libs.play.services.auth)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)

    // Samsung Health's SDK and the libraries it needs, when its file is there
    if (!samsungHealth.isEmpty) {
        implementation(samsungHealth)
        implementation(libs.gson)
        implementation(libs.kotlin.parcelize.runtime)
    }
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
