pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "FieldPulsePublic"
include(":app")
include(":gateway-app", ":gateway-edition-app", ":gateway-auth-android", ":gateway-worker-core", ":hybrid-core")
// Gateway 5.0 integration CI includes Full app, Gateway worker app, and shared modules.
// Release validation trigger for the preserved Full, Gateway Worker, and Gateway Edition APK set.
