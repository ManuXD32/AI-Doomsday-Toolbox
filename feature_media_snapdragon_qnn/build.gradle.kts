plugins {
    id("com.android.dynamic-feature")
}

android {
    namespace = "com.example.llamadroid.feature.media.snapdragon.qnn"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }

    buildTypes {
        release {
            ndk {
                debugSymbolLevel = "NONE"
            }
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            // libQnnHtpV75Skel.so is a Hexagon ELF; AGP's llvm-strip must never touch
            // it (or the other QAIRT runtime libraries).
            keepDebugSymbols += listOf("**/libQnn*.so")
        }
    }
}

dependencies {
    implementation(project(":app"))
}

tasks.configureEach {
    if (name == "extractReleaseNativeSymbolTables") {
        enabled = false
    }
}
