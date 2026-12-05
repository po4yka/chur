plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(libs.versions.jdk.get().toInt())

    android {
        namespace = "dev.po4yka.chur.notes"
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.androidMinSdk.get().toInt()
        withHostTest {}
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

val churPublicShellIsolation = tasks.register("churPublicShellIsolation") {
    description = "Fails when the public Notes shell gains a dependency on another module."
    group = "verification"
    val self: String = project.path
    val declared: Set<String> = configurations
        .flatMap { configuration ->
            configuration.dependencies.withType(ProjectDependency::class.java).map { it.path }
        }
        .filterNot { it == self }
        .toSortedSet()
    doLast {
        check(declared.isEmpty()) {
            "the public Notes shell must depend on no other module of this build, and it declares: " +
                declared.joinToString(", ")
        }
    }
}

tasks.named("check").configure { dependsOn(churPublicShellIsolation) }
