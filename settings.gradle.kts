pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "0.10.0" }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google(); mavenCentral()
        maven("https://build-artifacts.signal.org/libraries/maven/") { content { includeGroup("org.signal") } }
    }
}
rootProject.name = "otter-desktop"
include(":app")
// D151: the engine is built from otter-android, never copied
val engineDir = providers.gradleProperty("otter.android.dir").getOrElse("../otter-android")
// A release is built only from otter-android main (D151): make a dev engine checkout impossible to miss
if (engineDir != "../otter-android") logger.warn("WARNING: engine linked from $engineDir, not ../otter-android (dev build, never a release)")
includeBuild(engineDir) {
    dependencySubstitution {
        substitute(module("app.ottermsg.engine:data-jvm")).using(project(":core:data-jvm"))
        substitute(module("app.ottermsg.engine:database-jvm")).using(project(":core:database-jvm"))
    }
}
