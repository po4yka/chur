import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

val rustDirectory = rootProject.layout.projectDirectory.dir("rust")
val cargoTargetDirectory = rustDirectory.dir("target")
val iosDeploymentTarget = libs.versions.iosDeploymentTarget.get()

fun registerCargo(
    name: String,
    crate: String,
    triple: String,
    artifact: String,
    release: Boolean,
) = tasks.register<Exec>(name) {
    val profile = if (release) "release" else "debug"
    group = "build"
    description = "Builds the $profile $artifact for $triple"
    workingDir = rustDirectory.asFile
    val cargoArgs = mutableListOf("build", "--locked", "-p", crate, "--target", triple)
    if (release) {
        cargoArgs.add(1, "--release")
    }
    commandLine("cargo", *cargoArgs.toTypedArray())
    environment("CARGO_TARGET_DIR", cargoTargetDirectory.asFile.absolutePath)
    environment("IPHONEOS_DEPLOYMENT_TARGET", iosDeploymentTarget)
    if (System.getenv("CC") == null) {
        environment("CC", "cc")
    }
    inputs.dir(rustDirectory.dir("crates"))
    inputs.dir(rustDirectory.dir("vendor"))
    inputs.file(rustDirectory.file("Cargo.toml"))
    inputs.file(rustDirectory.file("Cargo.lock"))
    inputs.file(rustDirectory.file("rust-toolchain.toml"))
    outputs.file(cargoTargetDirectory.file("$triple/$profile/$artifact"))
}

val appleTriples =
    mapOf(
        "iosArm64" to "aarch64-apple-ios",
        "iosSimulatorArm64" to "aarch64-apple-ios-sim",
    )

val cargoBuildApple =
    appleTriples.mapValues { (name, triple) ->
        registerCargo(
            name = "cargoBuildFfi${name.replaceFirstChar { it.uppercase() }}",
            crate = "chur-ffi",
            triple = triple,
            artifact = "libchur_ffi.a",
            release = false,
        )
    }

val cargoBuildAppleRelease =
    appleTriples.mapValues { (name, triple) ->
        registerCargo(
            name = "cargoBuildFfi${name.replaceFirstChar { it.uppercase() }}Release",
            crate = "chur-ffi",
            triple = triple,
            artifact = "libchur_ffi.a",
            release = true,
        )
    }

val generateChurJni = tasks.register("generateChurJni") {
    val contract = layout.projectDirectory.file("src/commonMain/kotlin/dev/po4yka/chur/ffi/ChurNative.kt")
    val template = layout.projectDirectory.file("src/androidMain/ChurJni.kt.in")
    val directory = layout.buildDirectory.dir("generated/churJni")
    inputs.files(contract, template)
    outputs.dir(directory)
    doLast {
        val declarations = contract.asFile.readText()
            .substringAfter("internal expect object ChurNative {")
            .substringBeforeLast("}")
            .replace("fun ", "external fun ")
            .replace("ChurBuffer", "ByteBuffer")
            .replace("fun playbackPosition(", "fun playbackPositionGet(")
            .replace("fun savePlaybackPosition(", "fun playbackPositionPut(")
            .replace("        destinationOffset: Int,\n", "")
        val output = directory.get().file("dev/po4yka/chur/ffi/ChurJni.kt").asFile
        output.parentFile.mkdirs()
        output.writeText(template.asFile.readText().replace("@COMMON_DECLARATIONS@", declarations.trim()))
    }
}

kotlin {
    jvmToolchain(
        libs.versions.jdk
            .get()
            .toInt(),
    )

    android {
        namespace = "dev.po4yka.chur.ffi"
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        minSdk =
            libs.versions.androidMinSdk
                .get()
                .toInt()
        withHostTest {}
    }

    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.compilations.getByName("main").cinterops.create("chur") {
            definitionFile.set(project.file("src/nativeInterop/cinterop/chur.def"))
            includeDirs(rootProject.file("rust/crates/chur-ffi/include"))
        }
        target.binaries
            .withType<org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable>()
            .configureEach {
                val archive = cargoTargetDirectory.file("${appleTriples.getValue(target.name)}/debug/libchur_ffi.a")
                linkerOpts(archive.asFile.absolutePath)
                linkTaskProvider.configure {
                    inputs.file(archive)
                    dependsOn(cargoBuildApple.getValue(target.name))
                }
            }
    }

    sourceSets {
        getByName("androidMain").kotlin.srcDir(generateChurJni)
        commonMain.dependencies {
            api(project(":shared:core-model"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

appleTriples.keys.forEach { name ->
    tasks.named("cinteropChur${name.replaceFirstChar { it.uppercase() }}") {
        inputs
            .file(rootProject.file("rust/crates/chur-ffi/include/chur.h"))
            .withPropertyName("churHeader")
            .withPathSensitivity(PathSensitivity.RELATIVE)
    }
}

tasks.withType<KotlinNativeSimulatorTest>().configureEach {
    standalone.set(false)
    val selected = providers.environmentVariable("CHUR_IOS_TEST_DEVICE")
    if (selected.isPresent) device.set(selected)
}
