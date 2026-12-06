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
        // Aliyun mirrors come before the official portal: from mainland China
        // plugins.gradle.org is around 90 KB/s while the mirror is ~3.7 MB/s, and the
        // first sync pulls a few hundred MB of plugin classes. Groups the mirror does
        // not carry simply fall through to the official repositories below.
        maven {
            name = "Aliyun Gradle Plugin"
            url = uri("https://maven.aliyun.com/repository/gradle-plugin")
        }
        maven {
            name = "Aliyun Public"
            url = uri("https://maven.aliyun.com/repository/public")
        }
        gradlePluginPortal()
        mavenCentral()
        mavenLocal()
    }
}

plugins {
    id("com.gtnewhorizons.gtnhsettingsconvention") version("2.0.33")
}
