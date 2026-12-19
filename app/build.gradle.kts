plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

android {
    // Keep field scans in one repository location and package them only for debug replay.
    sourceSets["debug"].assets.srcDir(rootProject.file("sensor-data/position-traces/2026-12-08"))
    namespace = "com.example.campusindoornavigation"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.example.campusindoornavigation"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

tasks.withType<Test>().configureEach {
    // PositionContractTest reads the 1F draft graph and destinations from the repository root.
    inputs.files(
        rootProject.file("data/drafts/floor-1/graph.json"),
        rootProject.file("data/drafts/floor-1/destinations.json"),
        file("src/main/assets/navigation/graph.json"),
        file("src/main/assets/navigation/destinations.json"),
    ).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("repositoryRoot", rootProject.projectDir.absolutePath)
}

dependencies {
    // Localization Team's Wi-Fi fingerprint positioning (sensor-team/fingerprint-localization).
    implementation(project(":fingerprint-localization"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    testImplementation("junit:junit:4.13.2")
}
