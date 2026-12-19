pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "sidekick"

// The shared brain (plain Java, also built and tested by build.sh with just a JDK).
include(":core")
// Android code shared by phone and watch: alarms, nagging, notifications, watch<->phone sync.
include(":android-common")
include(":phone")
include(":wear")
