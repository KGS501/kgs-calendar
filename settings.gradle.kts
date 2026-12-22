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
    // DataStore dropped the Intel iOS simulator (iosX64) after 1.3.0-alpha03, so only builds that ask
    // for that target with -PkgsIosX64=true use the alpha. Every shipped build uses the stable version.
    if (providers.gradleProperty("kgsIosX64").orNull == "true") {
        versionCatalogs { create("libs") { version("datastore", "1.3.0-alpha03") } }
    }
}

rootProject.name = "KGS Calendar"
include(":app")
include(":core:data")

include(":core:shared", ":shared:ui")
// The Windows app.
include(":desktopApp")
