pluginManagement {
    repositories {
        maven {
            // RetroFuturaGradle / GTNHGradle are only published on the GTNH Maven.
            name = "GTNH Maven"
            url = uri("https://nexus.gtnewhorizons.com/repository/public/")
            mavenContent {
                includeGroup("com.gtnewhorizons")
                includeGroupByRegex("com\\.gtnewhorizons\\..+")
            }
        }
        // If you are building from mainland China and the first sync is slow,
        // add a mirror (e.g. maven.aliyun.com) here — before gradlePluginPortal().
        gradlePluginPortal()
        mavenCentral()
        mavenLocal()
    }
}

plugins {
    id("com.gtnewhorizons.gtnhsettingsconvention") version("2.0.33")
}
