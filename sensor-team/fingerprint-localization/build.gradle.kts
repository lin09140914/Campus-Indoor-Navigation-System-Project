plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

/** Copies the 1F Wi-Fi fingerprint dataset and allowlist into generated assets. */
abstract class PackageFingerprints : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fingerprints: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun packageFingerprints() {
        val sources = fingerprints.files.associateBy { it.name }
        for (name in assetNames) {
            val asset = outputDirectory.file(name).get().asFile
            val source = sources[name]
            if (source != null) {
                source.copyTo(asset, overwrite = true)
            } else {
                check(!asset.exists() || asset.delete())
            }
        }
    }
    companion object {
        val assetNames = listOf(
            "eng5_floor1_wifi_fingerprints.json",
            "eng5_floor1_wifi_fingerprints.bssid-allowlist.json",
        )
    }
}

android {
    namespace = "com.example.fingerprintlocalization"
    compileSdk = 37

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val fingerprintSourceFiles = rootProject.fileTree("sensor-data/wifi-fingerprint/raw") {
    include(PackageFingerprints.assetNames)
}

tasks.withType<Test>().configureEach {
    // Tests that read the real dataset and map metadata resolve these paths from the repository root.
    inputs.files(fingerprintSourceFiles).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(
        rootProject.file("data/svg/floor-1.svg"),
        rootProject.file("data/drafts/floor-1/graph.json"),
    ).withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("repositoryRoot", rootProject.projectDir.absolutePath)
}

androidComponents {
    onVariants { variant ->
        val variantName = variant.name.replaceFirstChar { it.uppercaseChar() }
        val packageFingerprints = tasks.register<PackageFingerprints>("package${variantName}Fingerprints") {
            fingerprints.from(fingerprintSourceFiles)
        }
        checkNotNull(variant.sources.assets)
            .addGeneratedSourceDirectory(packageFingerprints, PackageFingerprints::outputDirectory)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    testImplementation("junit:junit:4.13.2")

    constraints {
        // Match the versions resolved by the existing Android applications.
        implementation("androidx.collection:collection:1.5.0")
    }
}
