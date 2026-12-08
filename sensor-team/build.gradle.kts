plugins {
    alias(libs.plugins.android.application)
}

abstract class PackageFloorMap : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mapFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun packageMap() {
        val source = mapFile.get().asFile
        source.copyTo(outputDirectory.file(source.name).get().asFile, overwrite = true)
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

androidComponents {
    onVariants { variant ->
        val variantName = variant.name.replaceFirstChar { it.uppercaseChar() }
        val packageFloorMap = tasks.register<PackageFloorMap>("package${variantName}FloorMap") {
            mapFile.set(rootProject.layout.projectDirectory.file("data/svg/floor-1.svg"))
        }
        checkNotNull(variant.sources.assets)
            .addGeneratedSourceDirectory(packageFloorMap, PackageFloorMap::outputDirectory)
    }
}

dependencies {
    // Positioning code, fingerprint dataset and location permissions come from the library.
    implementation(project(":fingerprint-localization"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.webkit)
    implementation(libs.kotlinx.coroutines.android)

    constraints {
        // Match the versions resolved by the existing Android applications.
        implementation("androidx.collection:collection:1.5.0")
    }
}
