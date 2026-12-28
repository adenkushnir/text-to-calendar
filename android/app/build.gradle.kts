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
        versionCode = 11
        versionName = "1.9.0"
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
        resValues = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}
// Ringing the phone from anywhere needs your own Firebase project: its google-services.json (kept out of this public
// repo) goes in this folder; without it the app builds the same and only rings on Nestor's Wi-Fi. The app on the
// public release page is built with -PnoFirebase, so nobody's project goes out with it
val firebaseFile = file("google-services.json")

if (firebaseFile.exists() && !hasProperty("noFirebase")) {
    val firebase = groovy.json.JsonSlurper().parse(firebaseFile) as Map<*, *>
    val project = firebase["project_info"] as Map<*, *>
    val client = (firebase["client"] as List<*>).map { it as Map<*, *> }.first {
        val info = (it["client_info"] as Map<*, *>)["android_client_info"] as Map<*, *>
        info["package_name"] == "io.github.adenkushnir.datebook"
    }
    val key = ((client["api_key"] as List<*>).first() as Map<*, *>)["current_key"] as String
    android.defaultConfig {
        // The names Firebase looks for when the app starts
        resValue("string", "google_app_id", (client["client_info"] as Map<*, *>)["mobilesdk_app_id"] as String)
        resValue("string", "gcm_defaultSenderId", project["project_number"] as String)
        resValue("string", "project_id", project["project_id"] as String)
        resValue("string", "google_api_key", key)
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
    implementation(libs.firebase.messaging)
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
