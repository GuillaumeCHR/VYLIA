// Apps de référence du score Android (reference_apps.json) et leurs tests : elles garantissent qu'une évolution du
// moteur (:scoring) ne change aucune note. Utilisées aussi par les tests de l'app et de l'annuaire.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    api(project(":scoring"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit4)
}

tasks.test {
    workingDir = rootProject.projectDir
    inputs.dir(rootProject.file("app/src/main/assets")).withPropertyName("appAssets").withPathSensitivity(PathSensitivity.RELATIVE)
}
