import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.vylia.privacy"
    compileSdk {
        // Compose 1.13 exige l'API 37.1 au moins : version mineure, d'où la forme release(…) { minorApiLevel }.
        version = release(libs.versions.compileSdk.get().toInt()) { minorApiLevel = libs.versions.compileSdkMinor.get().toInt() }
    }

    defaultConfig {
        // Bouclier (VPN local, module :shield) : à false, Se protéger et la pastille disparaissent, la barre du bas
        // passe à quatre destinations. Préparé pour une variante Play sans bouclier.
        buildConfigField("boolean", "SHIELD_ENABLED", "true")
        applicationId = "com.vylia.privacy"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 33
        versionName = "0.11.5"
    }

    // Clé de signature release : jamais dans le dépôt. Ses coordonnées sont lues dans un fichier local
    // (~/.config/vylia/release-key.properties, ou VYLIA_RELEASE_KEY_PROPERTIES) ; sans lui, la release n'est pas signée.
    val releaseKey = providers.environmentVariable("VYLIA_RELEASE_KEY_PROPERTIES")
        .orElse(providers.provider { "${System.getProperty("user.home")}/.config/vylia/release-key.properties" })
        .map { file(it) }
        .get()
    if (releaseKey.isFile) {
        val props = Properties().apply { releaseKey.inputStream().use { load(it) } }
        signingConfigs.create("release") {
            storeFile = file(props.getProperty("storeFile"))
            storePassword = props.getProperty("storePassword")
            keyAlias = props.getProperty("keyAlias")
            keyPassword = props.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            // Essai d'une release sur un téléphone qui a déjà la version de développement : -Pvylia.idSuffix=.releasetest
            providers.gradleProperty("vylia.idSuffix").orNull?.let { applicationIdSuffix = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":shield"))
    implementation(project(":scoring"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit4)
    testImplementation(project(":scoring-fixtures"))
    testImplementation(libs.kotlinx.coroutines.test)
}

// Les tests lisent des assets directement sur le disque (src/main/assets) : Gradle doit les relancer quand l'un change.
tasks.withType<Test>().configureEach {
    inputs.dir("src/main/assets").withPropertyName("assets").withPathSensitivity(PathSensitivity.RELATIVE)
}
