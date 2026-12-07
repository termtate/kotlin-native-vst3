plugins { kotlin("multiplatform") version "2.2.20" }
repositories { mavenCentral() }
kotlin {
    explicitApi()
    mingwX64("native") {
        binaries.sharedLib { baseName = "gaincore" }
    }
    sourceSets {
        val nativeMain by getting {
            dependencies { api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2") }
        }
        val nativeTest by getting {
            dependencies { implementation(kotlin("test")) }
        }
    }
}
