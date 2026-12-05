import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Upload key for Google Play; absent on machines that only build debug.
val keyProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "app.vlessa"
    compileSdk = 37
    ndkVersion = "27.3.13750724"

    defaultConfig {
        applicationId = "app.vlessa"
        minSdk = 26
        targetSdk = 36
        versionCode = 35
        versionName = "2.0.3"

        // Vlessa ships only through the stores: no direct-APK update check (Update.kt stays idle).
        buildConfigField("String", "UPDATE_URLS", "\"\"")

        // The ABIs farvater-core.aar is built for (scripts/build-core.sh).
        // The direct APK goes to phones (all ARM) and must stay under Telegram's 50 MB bot upload limit,
        // so it drops x86_64 (emulators, Chromebooks); Play splits by ABI itself.
        ndk {
            abiFilters += if (project.hasProperty("direct")) listOf("arm64-v8a", "armeabi-v7a")
            else listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
        externalNativeBuild {
            ndkBuild {
                // hev-socks5-tunnel registers its JNI methods on this class.
                cFlags += listOf("-DPKGNAME=app/vlessa/vpn", "-DCLSNAME=TProxy")
                // lwIP's checks keep __FILE__ (the project's and the NDK's headers); without
                // the maps the library carries this Mac's paths.
                cFlags += "-ffile-prefix-map=${System.getProperty("user.home")}=~"
                cFlags += "-ffile-prefix-map=${rootDir.absolutePath}=."  // the last match wins
                targets += "hev-socks5-tunnel"
            }
        }
    }

    externalNativeBuild {
        ndkBuild { path = file("src/main/jni/Android.mk") }
    }

    signingConfigs {
        if (keyProps.isNotEmpty()) create("upload") {
            storeFile = rootProject.file(keyProps.getProperty("storeFile"))
            storePassword = keyProps.getProperty("storePassword")
            keyAlias = keyProps.getProperty("keyAlias")
            keyPassword = keyProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keyProps.isNotEmpty()) signingConfig = signingConfigs.getByName("upload")
        }
    }

    // olcRTC's program (scripts/build-olc.sh), run as a separate process for olcrtc:// paths.
    sourceSets["main"].jniLibs.srcDir("libs/olc/jni")

    // The Go core is ~22 MB per ABI uncompressed; compressed it downloads ~3x smaller. Unpacked libraries are
    // also what lets the app run olcRTC's program from the library directory.
    packaging { jniLibs { useLegacyPackaging = true } }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(files("libs/farvater-core.aar"))

    implementation(libs.androidx.core.ktx)
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation(libs.play.app.update)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation("junit:junit:4.13.2")
    // android.jar's org.json throws "not mocked" on the JVM.
    testImplementation("org.json:json:20231013")
}

// A release must not carry this Mac's paths (the account name is in them): fail when a native
// library that goes into the package has "/Users/" in it.
tasks.configureEach {
    if (name == "mergeReleaseNativeLibs") doLast {
        val bad = outputs.files.asFileTree.matching { include("**/*.so") }.files.filter {
            String(it.readBytes(), Charsets.ISO_8859_1).contains("/Users/")
        }
        if (bad.isNotEmpty()) throw GradleException(
            "build-machine paths in " + bad.joinToString { it.parentFile.name + "/" + it.name } +
                " (scripts/build-core.sh builds the core from a neutral directory)"
        )
    }
}
