plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

val routeAssets = tasks.register<Sync>("prepareFloor1RouteAssets") {
    from(rootProject.file("data/drafts/floor-1/graph.json"))
    into(layout.buildDirectory.dir("generated/routeAssets"))
}
tasks.named("preBuild") { dependsOn(routeAssets) }

android {
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/routeAssets").get().asFile)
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

dependencies {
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
}
