// NEXUS 3D Studio — pure-Kotlin engine core.
// Zero Android dependencies so it compiles/tests on any JVM (CI, server, desktop).
plugins {
    // Version supplied by the root build script (apply false): avoids
    // "already on the classpath with an unknown version" errors.
    kotlin("jvm")
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
dependencies {
    testImplementation(kotlin("test"))
}
tasks.test { useJUnitPlatform() }
