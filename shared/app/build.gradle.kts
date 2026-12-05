import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
}

val appleTriples =
    mapOf(
        "iosArm64" to "aarch64-apple-ios",
        "iosSimulatorArm64" to "aarch64-apple-ios-sim",
    )
val cargoTargetDirectory = rootProject.layout.projectDirectory.dir("rust/target")

val iosHostSymbols =
    listOf(
        "ChurController",
        "churStorageRoot",
        "churNoteStore",
        "NoteStore",
        "LockPolicy",
        "NoDeviceUnlock",
        "ChurViewController",
        "churUpdateLayout",
        "AdaptiveRegion",
        "IosAdaptiveBars",
        "GateResult",
        "IosPrivacyCover",
        "IosMediaCodec",
        "IosMediaPicker",
        "IosLivePhotoPicker",
        "IosLivePhotoFilesPicker",
        "IosDocumentPicker",
        "IosAudioPicker",
        "IosIncomingShares",
        "PeerSyncCoordinator",
        "IosBackupPicker",
        "IosAlbumExportPicker",
        "IosSpiritRenderer",
        "IosSpiritRendererHost",
    )

kotlin {
    jvmToolchain(
        libs.versions.jdk
            .get()
            .toInt(),
    )

    android {
        namespace = "dev.po4yka.chur.app"
        androidResources { enable = true }
        compileSdk {
            version = release(libs.versions.androidCompileSdk.get().toInt()) {
                minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
            }
        }
        minSdk =
            libs.versions.androidMinSdk
                .get()
                .toInt()
        withHostTest {
            isReturnDefaultValues = true
        }
    }
    iosArm64()
    iosSimulatorArm64()

    targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
        val targetName = name
        binaries.framework {
            baseName = "ChurApp"
            isStatic = true

            val isRelease = "Release" in linkTaskName
            val archive =
                cargoTargetDirectory
                    .file(
                        "${appleTriples.getValue(targetName)}/" +
                            "${if (isRelease) "release" else "debug"}/libchur_ffi.a",
                    )
            linkerOpts(archive.asFile.absolutePath)

            export(project(":shared:core-vault"))
            export(project(":shared:feature-notes"))
            export(project(":shared:core-sync"))
            export(project(":shared:feature-import"))

            val binary = linkTaskProvider
            val headerName = "$baseName.h"
            val required = iosHostSymbols
            val verifyExports =
                tasks.register("verify${linkTaskName.removePrefix("link")}Exports") {
                    description =
                        "Proves the framework header declares every name apps/iosApp/README.md gives the Xcode project."
                    dependsOn(binary)
                    outputs.upToDateWhen { false }
                    val header = binary.flatMap { it.outputFile }
                    doLast {
                        val generated = header.get().resolve("Headers/$headerName")
                        val text = generated.readText()
                        val missing =
                            required.filterNot {
                                text.contains("swift_name(\"$it\")") ||
                                    text.contains("swift_name(\"$it(")
                            }
                        if (missing.isNotEmpty()) {
                            throw GradleException(
                                "$generated declares no ${missing.joinToString()}. " +
                                    "apps/iosApp/README.md has the Xcode project call each of these by name, " +
                                    "so the module of each one needs an export() in shared/app/build.gradle.kts.",
                            )
                        }
                    }
                }
            linkTaskProvider.configure {
                inputs.file(archive)
                dependsOn(
                    ":shared:core-ffi:cargoBuildFfi" +
                        targetName.replaceFirstChar { it.uppercase() } +
                        if (isRelease) "Release" else "",
                )
                finalizedBy(verifyExports)
            }
        }

        binaries
            .withType<org.jetbrains.kotlin.gradle.plugin.mpp.TestExecutable>()
            .configureEach {
                val archive =
                    cargoTargetDirectory
                        .file("${appleTriples.getValue(targetName)}/debug/libchur_ffi.a")
                linkerOpts(archive.asFile.absolutePath)
                val testInfoPlist = project.layout.projectDirectory.file("src/iosTest/resources/Info.plist")
                linkerOpts("-sectcreate", "__TEXT", "__info_plist", testInfoPlist.asFile.absolutePath)
                linkTaskProvider.configure {
                    inputs.file(archive)
                    inputs.file(testInfoPlist)
                    dependsOn(
                        ":shared:core-ffi:cargoBuildFfi" +
                            targetName.replaceFirstChar { it.uppercase() },
                    )
                }
            }
    }

    sourceSets {
        iosTest {
        }
        commonMain.dependencies {
            implementation(project(":shared:core-model"))
            api(project(":shared:core-vault"))
            api(project(":shared:feature-notes"))
            api(project(":shared:core-sync"))
            api(project(":shared:feature-import"))
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.markdown.renderer)
            implementation(libs.markdown.code)
        }
        androidMain.dependencies {
            implementation(libs.haze.core)
            implementation(libs.haze.blur)
            implementation(libs.haze.glass)
            implementation(libs.androidx.activity.compose)
            implementation(libs.filament.android)
            implementation(libs.filament.gltfio)
            implementation(libs.androidx.lifecycle.runtime.ktx)
            implementation(libs.androidx.media3.exoplayer)
            implementation(libs.androidx.media3.datasource)
            implementation(libs.androidx.media3.ui)
        }
        iosMain.dependencies {
            implementation(project(":shared:core-platform-keys"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

tasks.withType<KotlinNativeSimulatorTest>().configureEach {
    standalone.set(false)
    val selected = providers.environmentVariable("CHUR_IOS_TEST_DEVICE")
    if (selected.isPresent) device.set(selected)
    val livePhotoFixtures = rootProject.layout.projectDirectory.dir("tests/media/live-photo-native")
    inputs.dir(livePhotoFixtures).withPathSensitivity(PathSensitivity.RELATIVE)
    environment("CHUR_LIVE_PHOTO_FIXTURES", livePhotoFixtures.asFile.absolutePath)
    environment("SIMCTL_CHILD_CHUR_LIVE_PHOTO_FIXTURES", livePhotoFixtures.asFile.absolutePath)
    val hevcFixtures = rootProject.layout.projectDirectory.dir("tests/media/hevc-main10")
    inputs.dir(hevcFixtures).withPathSensitivity(PathSensitivity.RELATIVE)
    environment("CHUR_HEVC_MAIN10_FIXTURES", hevcFixtures.asFile.absolutePath)
    environment("SIMCTL_CHILD_CHUR_HEVC_MAIN10_FIXTURES", hevcFixtures.asFile.absolutePath)
    val jpegXlFixtures = rootProject.layout.projectDirectory.dir("tests/media/jpeg-xl")
    inputs.dir(jpegXlFixtures).withPathSensitivity(PathSensitivity.RELATIVE)
    environment("CHUR_JPEG_XL_FIXTURES", jpegXlFixtures.asFile.absolutePath)
    environment("SIMCTL_CHILD_CHUR_JPEG_XL_FIXTURES", jpegXlFixtures.asFile.absolutePath)
    val videoFixtures = rootProject.layout.projectDirectory.dir("tests/media/video-acceptance")
    inputs.dir(videoFixtures).withPathSensitivity(PathSensitivity.RELATIVE)
    environment("CHUR_VIDEO_ACCEPTANCE_FIXTURES", videoFixtures.asFile.absolutePath)
    environment("SIMCTL_CHILD_CHUR_VIDEO_ACCEPTANCE_FIXTURES", videoFixtures.asFile.absolutePath)
    val videoDiagnosticsFixtures = rootProject.layout.projectDirectory.dir("tests/media/video-diagnostics")
    inputs.dir(videoDiagnosticsFixtures).withPathSensitivity(PathSensitivity.RELATIVE)
    environment("CHUR_VIDEO_DIAGNOSTICS_FIXTURES", videoDiagnosticsFixtures.asFile.absolutePath)
    environment("SIMCTL_CHILD_CHUR_VIDEO_DIAGNOSTICS_FIXTURES", videoDiagnosticsFixtures.asFile.absolutePath)
    val captureCompatibleFixtures = providers.environmentVariable("CHUR_IOS_CAPTURE_COMPATIBLE_FIXTURES").orElse("0").get()
    environment("CHUR_IOS_CAPTURE_COMPATIBLE_FIXTURES", captureCompatibleFixtures)
    environment("SIMCTL_CHILD_CHUR_IOS_CAPTURE_COMPATIBLE_FIXTURES", captureCompatibleFixtures)
    val videoReports = layout.buildDirectory.dir("reports/video-acceptance/ios").get().asFile.absolutePath
    environment("CHUR_VIDEO_ACCEPTANCE_REPORTS", videoReports)
    environment("SIMCTL_CHILD_CHUR_VIDEO_ACCEPTANCE_REPORTS", videoReports)
}
