import java.time.Duration

// Kotlin and serialization are the versions Yonto Player is built with.
plugins {
    kotlin("jvm") version "2.4.20"
    kotlin("multiplatform") version "2.4.20" apply false
    kotlin("plugin.serialization") version "2.4.20"
    application
}

group = "app.yonto"
version = "1.0.0"

kotlin {
    jvmToolchain(25)
}

dependencies {
    implementation(project(":naming"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.xerial:sqlite-jdbc:3.53.4.0")
    testImplementation(kotlin("test"))
}

application {
    mainClass.set("app.yonto.media.MainKt")
    applicationName = "yonto-media-server"
    // One small heap that is given back, since a NAS runs this beside everything else it does, and little of it kept for
    // what is new, since a third would be room a big library can't use (`Memory` in Scanner.kt). Only the quick compiler,
    // since the other takes 40 MB of its own while the first scan reads the names, and Docker ends a small container for it.
    // sqlite-jdbc loads a native library, which JDK 25 warns about unless allowed.
    applicationDefaultJvmArgs = listOf("-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-XX:MaxRAMPercentage=50", "-XX:MaxNewSize=16m", "-XX:-UsePerfData", "--enable-native-access=ALL-UNNAMED")
}

tasks.test {
    useJUnitPlatform()
    // The JDK's HTTP server reads its limits once per JVM, so each class gets the ones the server sets.
    forkEvery = 1
    timeout = Duration.ofMinutes(5)
    // The contract is in this folder, or the one it is in where the server is part of a larger repository.
    val contracts = listOf(projectDir, projectDir.parentFile).map { it.resolve("contracts") }.first { it.isDirectory }
    val vectors = listOf("content-source-http-v1.json", "library-layout-v1.json").map(contracts::resolve)
    inputs.files(vectors).withPropertyName("vectors").withPathSensitivity(PathSensitivity.NAME_ONLY)
    systemProperty("yonto.media.contracts", contracts.toRelativeString(projectDir))
    // Every test again, none answered from the build cache.
    if (providers.gradleProperty("yonto.rerunTests").map { it != "false" }.getOrElse(false)) {
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
    }
}
