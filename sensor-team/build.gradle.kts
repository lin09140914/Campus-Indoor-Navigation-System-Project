plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
}

abstract class PackageFloorMap : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mapFile: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fingerprints: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun packageMap() {
        val source = mapFile.get().asFile
        source.copyTo(outputDirectory.file(source.name).get().asFile, overwrite = true)
        val fingerprintAsset = outputDirectory.file("eng5_floor1_wifi_fingerprints.json").get().asFile
        val fingerprintSource = fingerprints.files.singleOrNull()
        if (fingerprintSource != null) {
            fingerprintSource.copyTo(fingerprintAsset, overwrite = true)
        } else {
            check(!fingerprintAsset.exists() || fingerprintAsset.delete())
        }
    }
}

android {
    namespace = "com.example.sensorteam"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.example.sensorteam"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val fingerprintSourceFiles = rootProject.fileTree("sensor-data/wifi-fingerprint/raw") {
    include("eng5_floor1_wifi_fingerprints.json")
}

tasks.withType<Test>().configureEach {
    inputs.files(fingerprintSourceFiles).withPathSensitivity(PathSensitivity.RELATIVE)
}

androidComponents {
    onVariants { variant ->
        val variantName = variant.name.replaceFirstChar { it.uppercaseChar() }
        val packageFloorMap = tasks.register<PackageFloorMap>("package${variantName}FloorMap") {
            mapFile.set(rootProject.layout.projectDirectory.file("data/svg/floor-1.svg"))
            fingerprints.from(fingerprintSourceFiles)
        }
        checkNotNull(variant.sources.assets)
            .addGeneratedSourceDirectory(packageFloorMap, PackageFloorMap::outputDirectory)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.webkit)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    testImplementation("junit:junit:4.13.2")

    constraints {
        // Match the versions resolved by the existing Android applications.
        implementation("androidx.collection:collection:1.5.0")
    }
}
