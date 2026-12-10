import java.util.Properties
import java.io.FileInputStream

plugins {
    id("com.android.application")
    id("com.google.gms.google-services")
}

// Kredensial signing dibaca dari release.properties (TIDAK disimpan dalam repo).
val keystorePropsFile = rootProject.file("release.properties")
val keystoreProps = Properties()
val hasValidSigningProps = keystorePropsFile.exists().also { exists ->
    if (exists) FileInputStream(keystorePropsFile).use { keystoreProps.load(it) }
}.let {
    listOf("storeFile", "storePassword", "keyAlias", "keyPassword").all { key ->
        keystoreProps.getProperty(key) != null
    }
}

android {
    namespace = "com.radio.geminifm"
    compileSdk = 36

    lint {
        checkReleaseBuilds = false
    }

    signingConfigs {
        if (hasValidSigningProps) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    defaultConfig {
        applicationId = "com.radio.geminifm"
        minSdk = 23
        targetSdk = 36
        versionCode = (project.findProperty("vc") as String?)?.toInt() ?: 5
        versionName = (project.findProperty("vn") as String?) ?: "1.3.1" // CI menetapkan vc/vn secara automatik

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        release {
            if (hasValidSigningProps) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    packaging {
        resources {
            excludes.add("/META-INF/{AL2.0,LGPL2.1}")
            excludes.add("META-INF/kotlinx_coroutines_core.version")
        }
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.core:core:1.13.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.drawerlayout:drawerlayout:1.2.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.documentfile:documentfile:1.0.1")

    // MediaSessionCompat + MediaStyle untuk notifikasi dan butang headset
    implementation("androidx.media:media:1.7.0")

    // ExoPlayer / Media3
    implementation("androidx.media3:media3-exoplayer:1.11.1")

    // Push notifikasi ON AIR (FCM)
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-messaging")
}
