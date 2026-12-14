import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.jetbrains.kotlin.serialization)
    id("com.chaquo.python")
    id("kotlin-parcelize")
}

val isFatApkBuild = providers.gradleProperty("fatApkBuild")
    .map(String::toBoolean)
    .orElse(false)

// Stable Audio's public C ABI is audited against this AAR, not LiteRT HEAD.
val stableAudioLiteRtLmVersion = "0.12.0"
val stableAudioRuntimeAbi by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

// Explicit emulator carrier. It never changes production release ABIs or packaged assets.
val isHarnessQaX86 = providers.gradleProperty("adtHarnessQaX86").map(String::toBoolean).orElse(false)
val isHarnessQaMinified = providers.gradleProperty("adtHarnessQaMinified").map(String::toBoolean).orElse(false)
require(!isHarnessQaMinified.get() || isHarnessQaX86.get()) {
    "Minified Harness QA requires the isolated x86 emulator carrier."
}
if (isHarnessQaX86.get()) {
    require(gradle.startParameter.taskNames.none { it.contains("release", ignoreCase = true) }) {
        "The x86_64 Harness carrier is debug-only; release artifacts must remain ARM64."
    }
}

val parquetVersion = "1.15.2"
val parquetHadoopAndroid by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}
val strippedParquetHadoopJar by tasks.registering(Jar::class) {
    archiveBaseName.set("parquet-hadoop-android")
    archiveVersion.set(parquetVersion)
    destinationDirectory.set(layout.buildDirectory.dir("generated/parquet"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from({
        val sourceJar = parquetHadoopAndroid.incoming.files.files.single { file ->
            file.name == "parquet-hadoop-$parquetVersion.jar"
        }
        zipTree(sourceJar)
    }) {
        // parquet-column carries the complete shaded fastutil package. Removing the partial
        // copy from parquet-hadoop avoids Android release duplicate-class failures.
        exclude("shaded/parquet/it/unimi/dsi/fastutil/**")
    }
}

// The Termux terminal libraries provide the mature Android terminal emulator and view used by
// Local Debian. Their published v0.118.0 emulator AAR contains a 4 KiB-aligned libtermux.so, so
// both AARs are pinned by digest and repacked here. The native helper is built from the same tag
// by this app's NDK 29/CMake toolchain with 16 KiB page alignment.
val termuxTerminalVersion = "0.118.0"
val termuxTerminalEmulatorAar by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}
val termuxTerminalViewAar by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

fun sha256ZipEntry(file: File, entryName: String): String = ZipFile(file).use { archive ->
    val entry = requireNotNull(archive.getEntry(entryName)) { "Missing $entryName in ${file.name}" }
    MessageDigest.getInstance("SHA-256")
        .digest(archive.getInputStream(entry).use { it.readBytes() })
        .joinToString("") { "%02x".format(it) }
}

val strippedTermuxTerminalEmulatorAar by tasks.registering(Zip::class) {
    archiveBaseName.set("termux-terminal-emulator-pinned")
    archiveVersion.set(termuxTerminalVersion)
    archiveExtension.set("aar")
    destinationDirectory.set(layout.buildDirectory.dir("generated/termux-terminal"))
    val sourceAar = termuxTerminalEmulatorAar.incoming.files
    inputs.files(sourceAar)
    from({ zipTree(sourceAar.singleFile) }) {
        exclude("jni/**")
    }
    doFirst {
        val source = sourceAar.singleFile
        require(sha256ZipEntry(source, "classes.jar") == "7f8fa017f6add4faa7e2839bc3b1566c7f235b4c053eb8f0178cea9cb8a982c2") {
            "Unexpected Termux terminal-emulator v$termuxTerminalVersion classes digest"
        }
    }
}

val pinnedTermuxTerminalViewAar by tasks.registering(Zip::class) {
    archiveBaseName.set("termux-terminal-view-pinned")
    archiveVersion.set(termuxTerminalVersion)
    archiveExtension.set("aar")
    destinationDirectory.set(layout.buildDirectory.dir("generated/termux-terminal"))
    val sourceAar = termuxTerminalViewAar.incoming.files
    inputs.files(sourceAar)
    from({ zipTree(sourceAar.singleFile) })
    doFirst {
        val source = sourceAar.singleFile
        require(sha256ZipEntry(source, "classes.jar") == "9bceb16dc4d35f412aff579a11fcf4498bd5935dbbee85b9adb11c4ea3ec9068") {
            "Unexpected Termux terminal-view v$termuxTerminalVersion classes digest"
        }
    }
}
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

configurations.configureEach {
    resolutionStrategy.force(
        "org.jetbrains.kotlinx:kotlinx-serialization-core:${libs.versions.serialization.get()}",
        "org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:${libs.versions.serialization.get()}",
        "org.jetbrains.kotlinx:kotlinx-serialization-json:${libs.versions.serialization.get()}",
        "org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:${libs.versions.serialization.get()}"
    )
}

android {
    namespace = "com.example.llamadroid"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.manuxd32.aidoomsdaytoolbox"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.gradleProperty("MOBILE_VERSION_CODE").get().toInt()
        versionName = providers.gradleProperty("VERSION_NAME").get()

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
        buildConfigField("boolean", "IS_FAT_APK_BUILD", isFatApkBuild.get().toString())
        buildConfigField("boolean", "HARNESS_QA_X86", isHarnessQaX86.get().toString())
        manifestPlaceholders["gwpAsanMode"] = "never"
        
        // Limit to arm64 only (CPU features detection uses ARM-specific headers)
        ndk {
            abiFilters += if (isHarnessQaX86.get()) listOf("x86_64") else listOf("arm64-v8a")
        }
        externalNativeBuild.cmake.arguments += "-DADT_HARNESS_QA_X86=${if (isHarnessQaX86.get()) "ON" else "OFF"}"
    }

    signingConfigs {
        getByName("debug") {
            // Uses default debug keystore
        }
        create("release") {
            // Keystore path - set via environment or use default location
            storeFile = file(System.getenv("KEYSTORE_PATH") ?: System.getProperty("user.home") + "/.android/aidoomsdaytoolbox-release.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
            keyAlias = System.getenv("KEY_ALIAS") ?: "release"
            keyPassword = System.getenv("KEY_PASSWORD") ?: ""
            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildTypes {
        getByName("debug") {
            if (isHarnessQaX86.get()) applicationIdSuffix = ".harnessqa"
            if (isHarnessQaMinified.get()) {
                isMinifyEnabled = true
                isShrinkResources = true
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            ndk {
                debugSymbolLevel = "FULL"
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Use release signing for Play Store
            signingConfig = signingConfigs.getByName("release")
        }
        create("forensics") {
            initWith(getByName("debug"))
            isDebuggable = true
            matchingFallbacks += listOf("debug")
            manifestPlaceholders["gwpAsanMode"] = "always"
            ndk {
                debugSymbolLevel = "FULL"
            }
            externalNativeBuild {
                cmake {
                    cFlags += "-fno-omit-frame-pointer"
                    cppFlags += "-fno-omit-frame-pointer"
                }
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        baseline = file("lint-baseline.xml")
        // These compare against the newest version published online, so lint failed with no code change.
        disable += listOf("GradleDependency", "AndroidGradlePluginVersion")
        abortOnError = true
        checkReleaseBuilds = true
        warningsAsErrors = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.10"
    }
    androidResources {
        // Debian and Harness payloads are already XZ-compressed. Avoid a second ZIP
        // compression pass during packaging and decompression while installing them.
        noCompress += "xz"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            // Dependency inventories are build metadata duplicated by Hadoop and Apache SSHD;
            // they are not runtime service descriptors and do not belong in the Android bundle.
            excludes += "META-INF/DEPENDENCIES"
            // Exclude version files that conflict between dynamic feature modules
            excludes += "META-INF/*.version"
            excludes += "META-INF/versions/**"
        }
        jniLibs {
            useLegacyPackaging = true
            // LiteRT-LM GPU should mirror Gallery's native surface. Keep retired QNN/NPU
            // experiments out of the base APK/AAB so their LiteRT dispatch plugins cannot be
            // discovered during ordinary CPU/GPU Engine initialization.
            excludes += setOf(
                "**/libLiteRtCompilerPlugin_Qualcomm.so",
                "**/libLiteRtDispatch_Qualcomm.so",
                "**/libQnn*.so"
            )
        }
    }
    
    // NDK for CPU features detection
    ndkVersion = "29.0.14206865"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    
    testOptions {
        // Room integration tests use the canonical resource catalog and animation manifests.
        unitTests.isIncludeAndroidResources = true
    }

    // Asset Packs for on-demand native binary delivery
    assetPacks += setOf(
        ":asset_upscaler",
        ":asset_debian"
    )
    
    // Dynamic Features for native binaries execution (Install-Time/On-Demand)
    dynamicFeatures += setOf(
        ":feature_llm_baseline", ":feature_llm_dotprod", ":feature_llm_armv9", ":feature_llm_i8mm",
        ":feature_llm_snapdragon_opencl", ":feature_llm_snapdragon_hexagon",
        ":feature_kiwix_baseline", ":feature_kiwix_dotprod", ":feature_kiwix_armv9",
        ":feature_media_baseline", ":feature_media_dotprod", ":feature_media_armv9", ":feature_media_i8mm",
        ":feature_media_snapdragon_vulkan", ":feature_media_snapdragon_opencl",
        ":feature_media_snapdragon_qnn", ":feature_media_snapdragon_hexagon",
        ":feature_upscaler"
    )
}

chaquopy {
    defaultConfig {
        version = "3.13"
    }
}

val tamaDialogWorkbook = layout.projectDirectory.file("src/main/tama-dialogs/pet_dialogs.xlsx")
val tamaDialogGeneratedAssets = layout.buildDirectory.dir("generated/assets/tamaDialogs")
val tamaDialogGeneratedJson = tamaDialogGeneratedAssets.map { it.file("tama/dialogs/pet_dialogs.json") }

val generateTamaDialogCatalog by tasks.registering(Exec::class) {
    inputs.file(tamaDialogWorkbook)
    outputs.file(tamaDialogGeneratedJson)
    commandLine(
        "python3",
        rootProject.file("tools/tama_dialog_excel.py").absolutePath,
        "--workbook",
        tamaDialogWorkbook.asFile.absolutePath,
        "--output",
        tamaDialogGeneratedJson.get().asFile.absolutePath
    )
}

android.sourceSets["main"].assets.srcDir(tamaDialogGeneratedAssets)
android.sourceSets["androidTest"].assets.srcDir("$projectDir/schemas")
if (isHarnessQaX86.get()) {
    android.sourceSets["debug"].assets.srcDir(rootProject.file("generated/harness-qa/assets"))
    android.sourceSets["debug"].jniLibs.srcDir(rootProject.file("generated/harness-qa/jniLibs"))
}

val verifyPackagedProotNative by tasks.registering {
    val nativeDirectory = file("src/main/jniLibs/arm64-v8a")
    val requiredArtifacts = listOf(
        "libproot.so",
        "libproot_loader.so",
        "libproot_broker.so",
        "libandroid-shmem.so",
        "libtalloc_2.so"
    ).map(nativeDirectory::resolve)
    inputs.files(requiredArtifacts)
    doLast {
        requiredArtifacts.forEach { artifact ->
            require(artifact.isFile && artifact.length() > 0L) {
                "Missing packaged arm64 Debian PRoot artifact: ${artifact.absolutePath}"
            }
        }
        val prootElf = requiredArtifacts.first().readBytes().toString(Charsets.ISO_8859_1)
        require(prootElf.contains("\$ORIGIN")) {
            "Packaged PRoot must resolve adjacent signed dependencies through an origin-relative RUNPATH"
        }
        require(!prootElf.contains("/data/data/com.termux/files/usr/lib\u0000")) {
            "Packaged PRoot still contains the non-relocatable Termux RUNPATH"
        }
    }
}

val verifyPackagedMetadataPrivacy by tasks.registering {
    group = "verification"
    description = "Reject build-host home paths in shipped JSON metadata."
    val metadata = fileTree("src/main/assets") { include("**/*.json") }
    inputs.files(metadata)
    doLast {
        val hostHome = Regex("/(?:home|Users)/[^/\\s\"\\\\]+")
        metadata.files.forEach { file ->
            require(!hostHome.containsMatchIn(file.readText())) {
                "Private build-host path in packaged metadata: ${file.name}"
            }
        }
    }
}

val verifyStableAudioRuntimeAbi by tasks.registering {
    group = "verification"
    description = "Require the LiteRT binaries audited for the Stable Audio C ABI."
    inputs.files(stableAudioRuntimeAbi)
    doLast {
        val aar = stableAudioRuntimeAbi.singleFile
        mapOf(
            "arm64-v8a" to "011134b7559289f0ce4789e89bb7cf9adf51b9a2e342acf8b41a799767f25650",
            "x86_64" to "31ab900a5319bdde5f4e95c18c67586d4162e8793293c1ddc9f1e41defde346e"
        ).forEach { (abi, expected) ->
            require(sha256ZipEntry(aar, "jni/$abi/libLiteRt.so") == expected) {
                "LiteRT $abi binary changed: audit Stable Audio ABI and run native graph tests before updating the pin."
            }
        }
    }
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(verifyPackagedProotNative, verifyPackagedMetadataPrivacy, verifyStableAudioRuntimeAbi)
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("Assets") }.configureEach {
    dependsOn(generateTamaDialogCatalog)
}

tasks.matching { it.name.contains("lint", ignoreCase = true) }.configureEach {
    dependsOn(generateTamaDialogCatalog)
}

val generateNativeLibraryBuildIdManifest by tasks.registering(Exec::class) {
    val output = layout.buildDirectory.file("outputs/native-symbols/native-library-build-ids.tsv")
    outputs.file(output)
    commandLine(
        "bash",
        rootProject.file("tools/generate_native_build_id_manifest.sh").absolutePath,
        rootProject.projectDir.absolutePath,
        output.get().asFile.absolutePath
    )
}

val packageReleaseNativeDebugSymbols by tasks.registering(Zip::class) {
    dependsOn("extractReleaseNativeDebugMetadata")
    from(layout.buildDirectory.dir("intermediates/native_debug_metadata/release/extractReleaseNativeDebugMetadata/out"))
    destinationDirectory.set(layout.buildDirectory.dir("outputs/native-symbols"))
    archiveFileName.set("native-debug-symbols-${providers.gradleProperty("VERSION_NAME").get()}.zip")
}

tasks.matching { it.name == "bundleRelease" }.configureEach {
    finalizedBy(generateNativeLibraryBuildIdManifest, packageReleaseNativeDebugSymbols)
}

dependencies {
    implementation(project(":wear-protocol"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.play.services.wearable)

    add("termuxTerminalEmulatorAar", "com.termux.termux-app:terminal-emulator:$termuxTerminalVersion")
    add("termuxTerminalViewAar", "com.termux.termux-app:terminal-view:$termuxTerminalVersion")
    implementation(files(strippedTermuxTerminalEmulatorAar.flatMap { it.archiveFile }))
    implementation(files(pinnedTermuxTerminalViewAar.flatMap { it.archiveFile }))
    
    // Document file support for SAF
    implementation("androidx.documentfile:documentfile:1.0.1")
    
    // Play Asset Delivery for on-demand native binaries
    implementation("com.google.android.play:asset-delivery:2.2.2")
    implementation("com.google.android.play:asset-delivery-ktx:2.2.2")
    
    // Networking
    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    // DB
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.room.paging)
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)
    testImplementation(libs.androidx.paging.testing)
    ksp(libs.androidx.room.compiler)
    // Catalog-referenced so it can never drift from the Room runtime/compiler
    // version, which previously had to be kept in step by hand.
    androidTestImplementation(libs.androidx.room.testing)

    // Image Loading
    implementation(libs.coil.compose)
    
    // Serialization
    implementation(libs.kotlinx.serialization.json)

    // Parquet dataset import for Hugging Face-style training shards
    add("parquetHadoopAndroid", "org.apache.parquet:parquet-hadoop:$parquetVersion")
    implementation(files(strippedParquetHadoopJar))
    implementation("org.apache.parquet:parquet-column:$parquetVersion")
    implementation("org.apache.parquet:parquet-format-structures:$parquetVersion")
    implementation("org.apache.parquet:parquet-common:$parquetVersion")
    implementation("org.apache.parquet:parquet-jackson:$parquetVersion")
    implementation("org.xerial.snappy:snappy-java:1.1.10.7")
    implementation("io.airlift:aircompressor:2.0.2")
    implementation("commons-pool:commons-pool:1.6")
    implementation("com.github.luben:zstd-jni:1.5.6-6")
    implementation(libs.zip4j)
    implementation(libs.snakeyaml)
    implementation("org.apache.hadoop:hadoop-client-api:3.4.1")
    implementation("org.apache.hadoop:hadoop-client-runtime:3.4.1")

    // Official ONNX Runtime Android backend for local ONNX execution
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.31.0")

    // LiteRT-LM chat backend for CPU/GPU packaged models
    // Keep the audited ABI pin shared by the hash gate and runtime dependency.
    // Upgrading or moving this pin requires the audited hash/native tests above.
    //noinspection GradleDependency,UseTomlInstead
    stableAudioRuntimeAbi("com.google.ai.edge.litertlm:litertlm-android:$stableAudioLiteRtLmVersion")
    //noinspection GradleDependency,UseTomlInstead
    runtimeOnly("com.google.ai.edge.litertlm:litertlm-android:$stableAudioLiteRtLmVersion") {
        version { strictly(stableAudioLiteRtLmVersion) }
        exclude(group = "org.jetbrains.kotlin")
    }
    
    // Apache Commons Compress for tar extraction (handles hardlinks)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    
    // PDF
    implementation(libs.pdfbox)
    
    // ML Kit Text Recognition for OCR
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:text-recognition-japanese:16.0.1")
    
    // Model Sharing - HTTP server
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    
    // QR Code generation
    implementation("com.google.zxing:core:3.5.2")
    
    // SSH client (Termux integration)
    implementation("com.jcraft:jsch:0.1.55")

    // Small authenticated SFTP server used only by the explicit Harness recovery export.
    // The server exposes the managed Debian rootfs and has no shell, exec, forwarding, or
    // anonymous mode. OpenSSH scp uses SFTP by default; legacy `scp -O` is intentionally refused.
    implementation("org.apache.sshd:sshd-core:2.19.0") {
        // The app already carries commons-logging through its HTTP/PDF stack. SSHD's JCL bridge
        // exports the same org.apache.commons.logging classes and must not enter the AAB twice.
        exclude(group = "org.slf4j", module = "jcl-over-slf4j")
    }
    implementation("org.apache.sshd:sshd-sftp:2.19.0") {
        exclude(group = "org.slf4j", module = "jcl-over-slf4j")
    }
    // Android's built-in provider is also named BC and does not expose secp384r1 consistently.
    // HarnessSshdPlatform passes this bundled provider by instance to SSHD, without replacing the
    // process-wide Android provider registry.
    implementation("org.bouncycastle:bcprov-jdk15to18:1.72")
    
    // Play Feature Delivery for dynamic modules
    implementation("com.google.android.play:feature-delivery:2.1.0")
    implementation("com.google.android.play:feature-delivery-ktx:2.1.0")

    testImplementation(libs.junit)
    testImplementation("io.mockk:mockk:1.13.11")
    testImplementation("org.json:json:20240303")
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.work.testing)
    // Opt-in Robolectric screenshot renderer (-Pscreenshots=true); compose test rules on the JVM.
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    
    // Retrofit with kotlinx.serialization
    implementation(libs.retrofit.serialization)
}

val releaseFeatureSizeLimitBytes = 190L * 1024L * 1024L
val releaseFeatureSizeExtensions = setOf("apk", "aab", "so")
val releaseFeatureSizeScanRoots = listOf(
    "outputs",
    "intermediates/merged_native_libs/release",
    "intermediates/stripped_native_libs/release"
)
val releaseFeatureModules = listOf(
    ":feature_llm_baseline",
    ":feature_llm_dotprod",
    ":feature_llm_armv9",
    ":feature_llm_i8mm",
    ":feature_llm_snapdragon_opencl",
    ":feature_llm_snapdragon_hexagon",
    ":feature_kiwix_baseline",
    ":feature_kiwix_dotprod",
    ":feature_kiwix_armv9",
    ":feature_media_baseline",
    ":feature_media_dotprod",
    ":feature_media_armv9",
    ":feature_media_i8mm",
    ":feature_media_snapdragon_vulkan",
    ":feature_media_snapdragon_opencl",
    ":feature_media_snapdragon_qnn",
    ":feature_media_snapdragon_hexagon",
    ":feature_upscaler"
)

tasks.register("checkReleaseFeatureSplitSizes") {
    group = "verification"
    description = "Fails release verification if a dynamic feature split exceeds 190 MiB."
    mustRunAfter("bundleRelease")

    doLast {
        val oversized = releaseFeatureModules.flatMap { path ->
            val buildDir = project(path).layout.buildDirectory.asFile.get()
            releaseFeatureSizeScanRoots
                .map { relativePath -> buildDir.resolve(relativePath) }
                .filter { root -> root.exists() }
                .flatMap { root ->
                    root.walkTopDown()
                        .filter { file ->
                            file.isFile &&
                                file.extension in releaseFeatureSizeExtensions &&
                                file.length() > releaseFeatureSizeLimitBytes
                        }
                        .map { file -> path to file }
                        .toList()
                }
        }

        if (oversized.isNotEmpty()) {
            val details = oversized.joinToString("\n") { (module, file) ->
                "$module ${file.name} ${file.length() / (1024L * 1024L)} MiB"
            }
            throw org.gradle.api.GradleException(
                "Dynamic feature payloads must stay below 190 MiB:\n$details"
            )
        }
    }
}

tasks.register<Exec>("repackReleaseBundleForSigning") {
    group = "verification"
    description = "Compresses the release AAB and removes bulky upload-only metadata before signing."
    dependsOn("packageReleaseBundle")
    val intermediaryBundle = layout.buildDirectory.file(
        "intermediates/intermediary_bundle/release/packageReleaseBundle/intermediary-bundle.aab"
    )
    inputs.file(intermediaryBundle)
    outputs.file(intermediaryBundle)
    outputs.upToDateWhen { false }
    commandLine(
        "python3",
        rootProject.file("tools/repack_aab_for_release.py").absolutePath,
        intermediaryBundle.get().asFile.absolutePath,
        intermediaryBundle.get().asFile.absolutePath
    )
}

tasks.register<Exec>("checkReleaseBundle16KbAlignment") {
    group = "verification"
    description = "Fails release verification if any arm64 native library in the release bundle is not 16 KB page-size compatible."
    mustRunAfter("bundleRelease")
    commandLine(
        "python3",
        rootProject.file("tools/check_aab_16kb_alignment.py").absolutePath,
        layout.buildDirectory.file("outputs/bundle/release/app-release.aab").get().asFile.absolutePath
    )
}
tasks.matching { it.name == "signReleaseBundle" }.configureEach {
    dependsOn("repackReleaseBundleForSigning")
}
tasks.matching { it.name == "bundleRelease" }.configureEach {
    finalizedBy("checkReleaseFeatureSplitSizes", "checkReleaseBundle16KbAlignment")
}

// Opt-in real-screen screenshot renderer (docs/screenshot-renderer.md). Normal unit-test runs skip
// everything under screenshots/render; -Pscreenshots=true runs only those classes. Options are passed
// as Gradle properties: -Padt.shots.profile=phone -Padt.shots.locale=en -Padt.shots.keys=a,b
// -Padt.shots.out=/path -Padt.shots.repoRoot=/path -Padt.shots.theme=light|dark -Padt.shots.style=soft|pixel
// -Padt.shots.pixelVariant=candy_pop|pocket_lcd|arcade_night|sunset_cartridge
val screenshotsRequested = providers.gradleProperty("screenshots").map { it == "true" }.orElse(false).get()
tasks.withType<Test>().configureEach {
    if (screenshotsRequested) {
        include("**/screenshots/render/**")
        listOf("profile", "locale", "keys", "out", "repoRoot", "theme", "style", "pixelVariant").forEach { key ->
            providers.gradleProperty("adt.shots.$key").orNull?.let { systemProperty("adt.shots.$key", it) }
        }
        if (providers.gradleProperty("adt.shots.out").orNull == null) {
            systemProperty("adt.shots.out", layout.buildDirectory.dir("screenshots").get().asFile.absolutePath)
        }
        if (providers.gradleProperty("adt.shots.repoRoot").orNull == null) {
            systemProperty("adt.shots.repoRoot", rootDir.absolutePath)
        }
        systemProperty("robolectric.pixelCopyRenderMode", "hardware")
        // Dead proxy so accidental network calls fail fast (localhost stays excluded).
        systemProperty("http.proxyHost", "127.0.0.1")
        systemProperty("http.proxyPort", "9")
        systemProperty("https.proxyHost", "127.0.0.1")
        systemProperty("https.proxyPort", "9")
        // Overridable so release-time screenshot runs can stay within the host RAM budget.
        maxHeapSize = (project.findProperty("adt.shots.maxHeap") as String?) ?: "6g"
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
        testLogging { showStandardStreams = true }
    } else {
        exclude("**/screenshots/render/**")
    }
}
