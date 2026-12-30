import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "de.martin.gedanken"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "de.martin.gedanken"
        // 33: checkRecognitionSupport, triggerModelDownload und EXTRA_SEGMENTED_SESSION
        minSdk = 33
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
    }
    testOptions {
        // Robolectric braucht die Ressourcen und das Manifest
        unitTests.isIncludeAndroidResources = true
    }
    lint {
        error += "HardcodedText"
    }
}

kotlin {
    jvmToolchain(17)
}

// Das Schema jeder Version wird eingecheckt, damit spätere Migrationen prüfbar sind.
room {
    schemaDirectory("$projectDir/schemas")
}

// ScreenshotTest vergleicht mit den Bildern in docs/screenshots. Neu aufnehmen: gradlew testDebugUnitTest -PneueBilder
val screenshots = rootProject.layout.projectDirectory.dir("docs/screenshots")
tasks.withType<Test>().configureEach {
    maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 3)
    inputs.dir(screenshots).withPropertyName("screenshots").optional()
    systemProperty("screenshots", screenshots.asFile.absolutePath)
    systemProperty("neueBilder", providers.gradleProperty("neueBilder").isPresent)
}

// ManifestPermissionTest prüft das zusammengeführte Manifest, also auch das, was Bibliotheken beisteuern.
// Jeder Testlauf bekommt die Manifeste aller Varianten.
androidComponents {
    onVariants { variant ->
        val merged = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
        val name = variant.name
        tasks.withType<Test>().configureEach {
            inputs.file(merged).withPropertyName("mergedManifest.$name")
            doFirst {
                systemProperty("mergedManifest.$name", merged.get().asFile.absolutePath)
            }
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.junit4)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
