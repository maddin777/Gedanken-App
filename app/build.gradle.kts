import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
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
        versionCode = 1
        versionName = "0.1.0"
    }

    buildFeatures {
        compose = true
    }
    lint {
        error += "HardcodedText"
    }
}

kotlin {
    jvmToolchain(17)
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

    testImplementation(libs.junit4)
}
