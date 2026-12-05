plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
}

val androidAbis =
    mapOf(
        "arm64-v8a" to "aarch64-linux-android",
        "x86_64" to "x86_64-linux-android",
    )

val releaseVaultTest = providers.gradleProperty("churReleaseVaultTest").orNull == "true"
if (releaseVaultTest) layout.buildDirectory.set(layout.projectDirectory.dir("build/release-vault-test"))

android {
    namespace = "dev.po4yka.chur.android"
    compileSdk {
        version = release(libs.versions.androidCompileSdk.get().toInt()) {
            minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
        }
    }
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        applicationId = "dev.po4yka.chur"
        minSdk =
            libs.versions.androidMinSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.androidTargetSdk
                .get()
                .toInt()
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = if (releaseVaultTest) {
            "dev.po4yka.chur.android.ClassicalVaultReleaseTest"
        } else {
            "androidx.test.runner.AndroidJUnitRunner"
        }
        ndk.abiFilters += androidAbis.keys
    }

    buildFeatures {
        compose = true
    }

    if (releaseVaultTest) {
        testBuildType = "release"
        sourceSets.getByName("androidTest").apply {
            setRoot("src/releaseVaultTest")
            assets.srcDir(rootProject.file("test-vectors/compatibility/classical-vault"))
        }
        testOptions.managedDevices.localDevices.create("classicalVaultApi35") {
            device = "Pixel 6"
            sdkVersion = 35
            systemImageSource = "google"
            require64Bit = true
        }
    } else {
        sourceSets.getByName("androidTest").assets.srcDir(rootProject.file("tests/media"))
    }

    signingConfigs {
        create("release") {
            storeFile = file(System.getenv("CHUR_RELEASE_KEYSTORE") ?: "missing-release-keystore.p12")
            storePassword = System.getenv("CHUR_RELEASE_PASSWORD") ?: ""
            keyAlias = "chur-release"
            keyPassword = storePassword
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            ndk.debugSymbolLevel = "FULL"
            signingConfig = signingConfigs.getByName("release")
        }
    }
}

dependencies {
    implementation(project(":shared:app"))
    implementation(project(":shared:core-vault"))
    implementation(project(":shared:core-platform-keys"))
    implementation(project(":shared:core-sync"))
    implementation(project(":shared:feature-import"))
    implementation(project(":shared:feature-notes"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.video)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.security.state)
    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.kotlinx.coroutines.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.media3.exoplayer)
    androidTestImplementation(libs.androidx.media3.ui)
}

val rustDirectory = rootProject.layout.projectDirectory.dir("rust")
val cargoTargetDirectory = rustDirectory.dir("target")

val cargoBuildAndroid =
    tasks.register<Exec>("cargoBuildAndroid") {
        group = "build"
        description = "Builds libchur_jni for every Android ABI"
        workingDir = rootProject.layout.projectDirectory.asFile
        commandLine("scripts/build-native-targets.sh", "android")
        environment("CARGO_TARGET_DIR", cargoTargetDirectory.asFile.absolutePath)
        environment("CHUR_NDK_VERSION", libs.versions.ndk.get())
        inputs.dir(rustDirectory.dir("crates"))
        inputs.file(rustDirectory.file("Cargo.toml"))
        inputs.file(rustDirectory.file("Cargo.lock"))
        inputs.file(rustDirectory.file("rust-toolchain.toml"))
        inputs.file(rootProject.layout.projectDirectory.file("scripts/build-native-targets.sh"))
        androidAbis.values.forEach { triple ->
            outputs.file(cargoTargetDirectory.file("$triple/release/libchur_jni.so"))
        }
    }

abstract class StageJniLibraries : DefaultTask() {
    @get:Input
    abstract val librariesByAbi: MapProperty<String, String>

    @get:InputFiles
    abstract val libraries: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun stage() {
        val destination = output.get().asFile
        destination.deleteRecursively()
        librariesByAbi.get().forEach { (abi, path) ->
            val library = File(path)
            if (!library.exists()) {
                throw GradleException("no JNI adapter for $abi at $path")
            }
            val directory = destination.resolve(abi).apply { mkdirs() }
            library.copyTo(directory.resolve("libchur_jni.so"), overwrite = true)
        }
    }
}

val stageJniLibraries =
    tasks.register<StageJniLibraries>("stageJniLibraries") {
        dependsOn(cargoBuildAndroid)
        val byAbi =
            androidAbis.mapValues { (_, triple) ->
                cargoTargetDirectory.file("$triple/release/libchur_jni.so").asFile.absolutePath
            }
        librariesByAbi.set(byAbi)
        libraries.setFrom(byAbi.values)
        output.set(layout.buildDirectory.dir("chur-jni"))
    }

androidComponents {
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(
            stageJniLibraries,
            StageJniLibraries::output,
        )
    }
}
