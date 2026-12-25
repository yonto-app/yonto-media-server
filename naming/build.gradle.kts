// How videos' names are read and grouped, which Yonto Player's own library is made with too.
plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

group = "app.yonto"

// The sources are beside this file, or in core/naming where the server is part of a larger repository.
val sources = listOf(file("src"), rootDir.resolveSibling("core/naming/src")).first { it.isDirectory }

kotlin {
    jvmToolchain(25)
    jvm()
    sourceSets {
        commonMain {
            kotlin.setSrcDirs(listOf(sources.resolve("commonMain/kotlin")))
            dependencies {
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-core:1.7.3")
            }
        }
        jvmMain { kotlin.setSrcDirs(listOf(sources.resolve("jvmMain/kotlin"))) }
        commonTest {
            kotlin.setSrcDirs(listOf(sources.resolve("commonTest/kotlin")))
            dependencies { implementation(kotlin("test")) }
        }
    }
}

// So that `./gradlew test` runs these too.
tasks.register("test") { dependsOn("jvmTest") }
