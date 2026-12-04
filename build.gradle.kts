plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    alias(libs.plugins.compose.compiler) apply false
}

val rustDirectory = layout.projectDirectory.dir("rust")
val cargoTargetDirectory = rustDirectory.dir("target")

val hostTarget: String =
    run {
        val architecture =
            when (System.getProperty("os.arch")) {
                "aarch64", "arm64" -> "aarch64"
                else -> "x86_64"
            }
        val system = System.getProperty("os.name")
        when {
            system.startsWith("Mac") -> "$architecture-apple-darwin"
            system.startsWith("Linux") -> "$architecture-unknown-linux-gnu"
            else -> error("Chur builds its native libraries on macOS and Linux only")
        }
    }

val hostLibraryDirectory = cargoTargetDirectory.dir("$hostTarget/debug")
val hostLibraryFile = hostLibraryDirectory.file(System.mapLibraryName("chur_jni"))

val cargoBuildHostJni =
    tasks.register<Exec>("cargoBuildHostJni") {
        group = "build"
        description = "Builds libchur_jni for the host, for the JVM host tests"
        workingDir = rustDirectory.asFile
        commandLine("cargo", "build", "--locked", "-p", "chur-jni", "--target", hostTarget)
        environment("CARGO_TARGET_DIR", cargoTargetDirectory.asFile.absolutePath)
        environment("IPHONEOS_DEPLOYMENT_TARGET", libs.versions.iosDeploymentTarget.get())
        if (System.getenv("CC") == null) {
            environment("CC", "cc")
        }
        inputs.dir(rustDirectory.dir("crates"))
        inputs.dir(rustDirectory.dir("vendor"))
        inputs.file(rustDirectory.file("Cargo.toml"))
        inputs.file(rustDirectory.file("Cargo.lock"))
        inputs.file(rustDirectory.file("rust-toolchain.toml"))
        outputs.dir(hostLibraryDirectory)
    }

subprojects {
    tasks.withType<Test>().configureEach {
        dependsOn(cargoBuildHostJni)
        inputs
            .file(hostLibraryFile)
            .withPropertyName("churHostJniLibrary")
            .withPathSensitivity(PathSensitivity.NONE)
        systemProperty("java.library.path", hostLibraryDirectory.asFile.absolutePath)
        val jpegXlFixtures = rootProject.layout.projectDirectory.dir("tests/media/jpeg-xl")
        inputs.dir(jpegXlFixtures).withPathSensitivity(PathSensitivity.RELATIVE)
        environment("CHUR_JPEG_XL_FIXTURES", jpegXlFixtures.asFile.absolutePath)
    }

    dependencyLocking {
        lockAllConfigurations()
    }
}
