pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    // Override the older D8/R8 bundled with AGP 8.7.3.
    // The older dexer can emit invalid reference types for certain large
    // Kotlin/Compose methods, causing ART VerifyError at app startup.
    // R8 8.11.32 includes the dex register-allocation fix.
    buildscript {
        repositories {
            google()
            mavenCentral()
        }
        dependencies {
            classpath("com.android.tools:r8:8.11.32")
        }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "AMIZOK"
include(":app")
