// Pure Kotlin/JVM: API client, the download engine, and the authentik sign-in
// No Android dependencies, so all of it is unit-tested on the JVM.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.kotlinx.serialization.json)
    api(libs.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
}

tasks.test {
    // LiveServerTest runs only when these are set (scripts/dev-kopyo.sh prints them).
    val live = listOf("KOPYO_IT_URL", "KOPYO_IT_USER", "KOPYO_IT_PASSWORD", "KOPYO_IT_CA")
    live.forEach { key -> System.getenv(key)?.let { environment(key, it) } }
    inputs.property("liveTarget", System.getenv("KOPYO_IT_URL") ?: "")
    testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
