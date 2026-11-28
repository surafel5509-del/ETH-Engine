// NEXUS 3D Studio — pure-Kotlin engine core.
// Zero Android dependencies so it compiles/tests on any JVM (CI, server, desktop).
plugins {
    kotlin("jvm") version "1.9.24"
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
dependencies {
    testImplementation(kotlin("test"))
}
tasks.test { useJUnitPlatform() }
