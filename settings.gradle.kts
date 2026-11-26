pluginManagement {
    repositories {
        // Official repositories first: the Aliyun mirrors below are only a fallback and
        // must never be the first choice, otherwise a mirror outage (or an artifact the
        // mirror does not proxy) fails the whole build instead of falling through.
        google()
        mavenCentral()
        gradlePluginPortal()
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/central") }
        maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // WorkManager's large AAR repeatedly times out from dl.google.com on this network.
        // Scope the mirror to this group only; every other dependency keeps official-first.
        maven {
            url = uri("https://maven.aliyun.com/repository/google")
            content { includeGroup("androidx.work") }
        }
        // PDFBox-Android and its BouncyCastle dependencies live on Maven Central, not on
        // Google's Maven repo. Without this scoped repository Gradle tries dl.google.com
        // first and can spend minutes timing out on artifacts that were never there.
        maven {
            url = uri("https://repo1.maven.org/maven2")
            content {
                includeGroup("com.tom-roush")
                includeGroup("org.bouncycastle")
            }
        }
        google()
        mavenCentral()
        maven { url = uri("https://maven.aliyun.com/repository/google") }
        maven { url = uri("https://maven.aliyun.com/repository/central") }
    }
}

rootProject.name = "TaskWork"
include(":app")
include(":demotarget")
