pluginManagement {
    includeBuild("build-logic")
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "whik"

include(
    "apps:api",
    "apps:simulator",
    "core",
    "infrastructure",
)
