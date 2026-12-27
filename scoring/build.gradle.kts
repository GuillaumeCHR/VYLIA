// Moteur de score VYLIA, en Kotlin multiplateforme, sans Android : règles, score, badges et motifs de sécurité de la
// note Android, et la note iOS (domain/observed : rapport de confidentialité d'iOS). L'app Android, les outils de
// l'annuaire (:directory-cli) et du prototype iOS (:privacy-report-cli) l'utilisent par sa cible JVM ; l'app iOS, par le
// framework VyliaShared. Une même app a la même note Android dans l'app et dans l'annuaire.
//
// Les cibles iOS ne se compilent que sur macOS (intégration continue, .github/workflows/ios-shared.yml). Sur Linux, la
// compilation des métadonnées communes (compileCommonMainKotlinMetadata) vérifie déjà que le code commun n'utilise
// aucune API propre à la JVM.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvm {
        // Bytecode Java 17, comme l'app (le JDK installé peut être plus récent).
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework { baseName = "VyliaShared" }
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            implementation(libs.junit4)
        }
    }
}

tasks.named<Test>("jvmTest") {
    workingDir = rootProject.projectDir
    // Ces fichiers sont lus directement sur le disque : Gradle doit relancer les tests quand l'un change.
    inputs.dir(rootProject.file("app/src/main/assets")).withPropertyName("appAssets").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(rootProject.file("rules/ios")).withPropertyName("iosRules").withPathSensitivity(PathSensitivity.RELATIVE)
}
