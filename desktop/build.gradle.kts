import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        optIn.addAll("androidx.compose.material3.ExperimentalMaterial3Api", "androidx.compose.foundation.layout.ExperimentalLayoutApi")
    }
}

dependencies {
    implementation(project(":hermes"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.compose.icons.core)
    implementation(libs.kotlinx.coroutines.swing)
    testImplementation(libs.junit)
}

compose.desktop {
    application {
        mainClass = "io.github.cst1.remindr.desktop.MainKt"
        nativeDistributions {
            providers.gradleProperty("remindr.distDir").orNull?.let { outputBaseDir.set(file(it)) }
            targetFormats(TargetFormat.Dmg, TargetFormat.Deb)
            modules("java.compiler", "java.instrument", "java.net.http", "java.sql", "jdk.unsupported", "jdk.crypto.ec")
            packageName = "remindr"
            packageVersion = "1.0.0"
            description = "remindr desktop companion"
            macOS { iconFile.set(project.file("icons/remindr.icns")) }
            linux { iconFile.set(project.file("icons/remindr.png")) }
        }
    }
}
