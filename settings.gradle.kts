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
        mavenLocal()   // com.loken:vault-crypto (commun/bibliotheques/vault-crypto, publishToMavenLocal)
    }
}

rootProject.name = "password-manager"
include(":core", ":desktop", ":android")
