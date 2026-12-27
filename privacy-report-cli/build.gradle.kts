// Prototype de la note iOS (lot 0) : rapports de confidentialité d'iOS (NDJSON) → notes VYLIA iOS, distribution et
// critères du point de décision. Sur le poste de dev, sans réseau ; les rapports restent hors du dépôt.
plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

application {
    mainClass.set("com.vylia.privacyreport.MainKt")
}

dependencies {
    implementation(project(":scoring"))
}

tasks.named<JavaExec>("run") {
    // Chemins relatifs (règles, rapports) lus depuis la racine du dépôt.
    workingDir = rootProject.projectDir
}
