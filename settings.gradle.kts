pluginManagement {
    repositories {
        google()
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
rootProject.name = "Hannibal Lecteur"
include(":app")

// Kit graphisme commun (sous-module Git) : couleurs, police et textes partagés par mes apps.
include(":kit-base")
project(":kit-base").projectDir = file("kit-graphisme-app/kit-base")
