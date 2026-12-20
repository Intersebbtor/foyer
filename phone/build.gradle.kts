import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "app.foyer.companion"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        applicationId = "app.foyer.companion"
        minSdk = 29
        targetSdk = 36
        versionCode = 110
        versionName = "1.1.0"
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
            // No R8 here: the companion is small and the unshrunk build is the one tested on a real phone.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":protocol"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.foundation)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.icons)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    debugImplementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.ui.tooling.preview)
    testImplementation(libs.kotlin.test.junit)
}

/** Copies the TV release APK into the companion's assets, so the phone can update the TV without internet. */
abstract class BundleTvApk : DefaultTask() {
    @get:InputFile abstract val apk: RegularFileProperty
    @get:OutputDirectory abstract val outDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val dir = outDir.get().asFile.apply { mkdirs() }
        apk.get().asFile.copyTo(File(dir, "foyer-tv.apk"), overwrite = true)
    }
}

val bundleTvApk = tasks.register<BundleTvApk>("bundleTvApk") {
    dependsOn(":tv:app:assembleRelease")
    apk.set(rootProject.layout.projectDirectory.file("tv/app/build/outputs/apk/release/app-release.apk"))
    outDir.set(layout.buildDirectory.dir("generated/tvApk"))
}

androidComponents {
    onVariants { variant -> variant.sources.assets?.addGeneratedSourceDirectory(bundleTvApk, BundleTvApk::outDir) }
}
