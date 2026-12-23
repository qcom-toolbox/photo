import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Le numéro de build vient de la CI et ne fait qu'augmenter : c'est ce qui permet
// à Android d'installer chaque nouvel APK par-dessus le précédent.
val appVersion: String = providers.gradleProperty("appVersion").get()
val isStable = providers.gradleProperty("stable").isPresent
val buildNumber = providers.gradleProperty("buildNumber").orNull?.toInt() ?: 1

android {
    namespace = "com.qcomtoolbox.calques"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.qcomtoolbox.calques"
        minSdk = 29
        targetSdk = 36
        versionCode = buildNumber
        versionName = if (isStable) appVersion else "$appVersion-build.$buildNumber"
    }

    signingConfigs {
        // Clé de développement. Les APK publics sont re-signés par la CI, voir docs/PUBLICATION.md.
        create("shared") {
            storeFile = rootProject.file("signing/calques.p12")
            storeType = "PKCS12"
            storePassword = "calques-shared"
            keyAlias = "calques"
            keyPassword = "calques-shared"
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            signingConfig = signingConfigs.getByName("shared")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("shared")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.maxHeapSize = "2g"
            it.maxParallelForks = 2
            // Produits par les tests ; déclarés pour être restaurés avec leur résultat mis en cache.
            it.outputs.file(layout.buildDirectory.file("sample.psd"))
            it.outputs.dir(layout.buildDirectory.dir("screens"))
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
        }
    }
    lint { abortOnError = true; checkReleaseBuilds = false }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.core.splashscreen)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    implementation(libs.androidsvg)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    debugImplementation(libs.compose.ui.test.manifest)
}
