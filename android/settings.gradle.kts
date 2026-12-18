pluginManagement {
    repositories {
        google()
        // GitHub-hosted runners share egress IPs with other jobs. Maven Central rate-limits
        // those IPs with HTTP 429, so use Google's official Central mirror first in Actions.
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            maven("https://maven-central.storage-download.googleapis.com/maven2/") {
                name = "MavenCentralMirror"
            }
        }
        mavenCentral()
        gradlePluginPortal()
        maven("https://maven.aliyun.com/repository/google") {
            name = "GoogleMavenFallback"
            content {
                includeGroupByRegex("androidx\\..*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google\\..*")
            }
        }
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // GitHub-hosted runners share egress IPs with other jobs. Maven Central rate-limits
        // those IPs with HTTP 429, so use Google's official Central mirror first in Actions.
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            maven("https://maven-central.storage-download.googleapis.com/maven2/") {
                name = "MavenCentralMirror"
            }
        }
        mavenCentral()
        // Some networks return 404 for every dl.google.com Maven request.
        // Keep the official repository first and use this only for Google artifacts.
        maven("https://maven.aliyun.com/repository/google") {
            name = "GoogleMavenFallback"
            content {
                includeGroupByRegex("androidx\\..*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google\\..*")
            }
        }
    }
}

rootProject.name = "Continoid"
include(":app", ":core:discovery")
