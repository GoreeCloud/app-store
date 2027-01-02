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
        // GoreeCloud UI, from its own releases. Its checksums are in gradle/verification-metadata.xml.
        exclusiveContent {
            forRepository {
                ivy {
                    url = uri("https://github.com/GoreeCloud/gc-ui/releases/download")
                    patternLayout { artifact("v[revision]/[artifact]-[revision](-[classifier]).[ext]") }
                    metadataSources { gradleMetadata() }
                }
            }
            filter { includeModule("com.goreecloud.ui", "gc-ui-compose") }
        }
    }
}
rootProject.name = "GoreeCloudAppStore"
include(":trust", ":install", ":app")
