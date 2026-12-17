pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        // Huawei HMS SDK repository
        maven { url = uri("https://developer.huawei.com/repo/") }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Huawei HMS SDK repository
        maven { url = uri("https://developer.huawei.com/repo/") }
    }
}
rootProject.name = "ParentalControl"
include(":app")
