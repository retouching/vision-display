pluginManagement {
    includeBuild("build-logic")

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
        mavenCentral()

        maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/") {
            name = "spigot"
            mavenContent { snapshotsOnly() }
            content {
                includeGroup("org.spigotmc")
                includeGroup("net.md-5")
            }
        }

        maven("https://repo.papermc.io/repository/maven-public/") {
            name = "paper"
            content {
                includeGroup("io.papermc.paper")
                includeGroup("com.mojang")
                includeGroup("net.md-5")
            }
        }

        maven("https://repo.codemc.io/repository/maven-releases/") {
            name = "codemc"
            mavenContent { releasesOnly() }
            content {
                includeGroup("com.github.retrooper")
            }
        }

        maven("https://repo.clojars.org/") {
            name = "clojars"
            mavenContent { releasesOnly() }
            content {
                includeGroup("org.replikativ")
            }
        }
    }
}

rootProject.name = "vision-display-root"

include(
    ":api",
    ":core",
    ":media",
    ":backends:bukkit",
    ":backends:paper",
    ":vision-display",
    ":cli",
)
