pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS

    repositories {
        mavenLocal {
            content {
                includeGroup("party.maigo.visiondisplay")
            }
        }

        mavenCentral()

        maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/") {
            name = "spigot"
            mavenContent { snapshotsOnly() }
            content {
                includeGroup("org.spigotmc")
                includeGroup("net.md-5")
            }
        }
    }
}

rootProject.name = "vision-display-example"
