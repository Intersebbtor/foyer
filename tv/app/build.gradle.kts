import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "app.foyer.tv"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "app.foyer.tv"
        minSdk = 30
        targetSdk = 36
        versionCode = 130
        versionName = "1.3.0"
    }
    signingConfigs {
        // Release key from keystore.properties (not in git). Without it, or with -PfoyerSigning=debug, the debug key signs.
        val props = rootProject.file("keystore.properties")
        if (props.exists() && findProperty("foyerSigning") != "debug") {
            val p = Properties().apply { props.inputStream().use { load(it) } }
            create("release") {
                storeFile = rootProject.file(p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":tv:core"))
    implementation(project(":tv:home"))
    implementation(project(":tv:system"))
    implementation(project(":tv:channels"))
    implementation(project(":tv:stremio"))
    implementation(project(":tv:link"))
}
