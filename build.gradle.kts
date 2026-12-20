plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.compose.compiler) apply false
}

// Unit tests check the German UI texts; English is covered by the same tr() calls.
subprojects {
    tasks.withType<Test>().configureEach {
        systemProperty("user.language", "de")
        systemProperty("user.country", "DE")
    }
}
