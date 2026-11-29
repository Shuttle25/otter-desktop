plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
    alias(libs.plugins.ksp)
}
kotlin { jvmToolchain(21) }
dependencies {
    // D151: substituted by the otter-android engine projects (settings.gradle.kts)
    implementation("app.ottermsg.engine:data-jvm"); implementation("app.ottermsg.engine:database-jvm")
    implementation(compose.desktop.currentOs); implementation(compose.material3); implementation(compose.materialIconsExtended)
    implementation(compose.components.resources)
    implementation(libs.room.runtime); implementation(libs.coroutines.swing)
    implementation(libs.sqlite); implementation(libs.sqlite.jdbc) // D154: encrypted database driver
    implementation(libs.jna); implementation(libs.jna.platform); implementation(libs.bouncycastle.prov) // D153: keys at rest
    implementation(libs.twelvemonkeys.jpeg); implementation(libs.twelvemonkeys.webp); implementation(libs.metadata.extractor) // D156: photos
    implementation(libs.dagger); ksp(libs.dagger.compiler)
    testImplementation(libs.junit); testImplementation(libs.coroutines.test); testImplementation(compose.desktop.uiTestJUnit4)
}
compose.desktop {
    application {
        mainClass = "app.ottermsg.desktop.MainKt"
        nativeDistributions { packageName = "otter-desktop"; packageVersion = "0.1.0" }
    }
}
compose.resources {
    packageOfResClass = "app.ottermsg.desktop.res"
    generateResClass = always
}
// `-Potter.allowPlaintext=true -Potter.dataDir=/path -Potter.downloadsDir=/path` reach the app as system properties (debug/loopback testing only)
tasks.withType<JavaExec>().matching { it.name == "run" }.configureEach {
    listOf("otter.allowPlaintext", "otter.dataDir", "otter.downloadsDir").forEach { key ->
        providers.gradleProperty(key).orNull?.let { systemProperty(key, it) }
    }
}
