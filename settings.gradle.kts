pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Resilient Maven Central mirror: CI occasionally receives a false not-found response
        // for the JUnit test dependency from repo.maven.apache.org.
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        mavenCentral()
    }
}
rootProject.name = "FieldPulsePublic"
include(":app")
include(":gateway-app", ":gateway-edition-app", ":gateway-auth-android", ":gateway-worker-core", ":hybrid-core")
// Gateway 5.0 integration CI includes Full app, Gateway worker app, and shared modules.
// Release validation trigger for the preserved Full, Gateway Worker, and Gateway Edition APK set.
