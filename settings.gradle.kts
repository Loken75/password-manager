pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
        // Loken314r-vault-crypto, versionnée dans ce dépôt pour que la CI la trouve.
        // exclusiveContent : cet artefact ne vient que d'ici, et rien d'autre n'en vient.
        exclusiveContent {
            forRepository {
                maven {
                    name = "depotMaven"
                    url = uri("depot-maven")
                }
            }
            filter { includeModule("com.loken", "loken314r-vault-crypto") }
        }
    }
}

rootProject.name = "password-manager"
include(":core", ":desktop", ":android")
