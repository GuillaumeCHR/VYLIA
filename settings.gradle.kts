pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "VYLIA"
include(":app")
// Bouclier VYLIA (VPN local, tuile des réglages rapides) : isolé pour pouvoir le retirer d'une variante Play.
include(":shield")
// Moteur de score, en Kotlin multiplateforme (JVM pour Android et les outils, iOS pour l'app iOS).
include(":scoring")
// Apps de référence du score Android et leurs tests, partagées par les tests des autres modules.
include(":scoring-fixtures")
// Classement public des notes d'apps populaires : génération à la main, hors de l'appareil (voir directory/).
include(":directory-cli")
// Prototype de la note iOS : rapports de confidentialité d'iOS → notes, sur le poste de dev (rules/ios/).
include(":privacy-report-cli")
