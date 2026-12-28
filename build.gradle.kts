import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "zip.sadan"
// nightly releases add a suffix, see .github/workflows/nightly.yml
version = "0.1.0" + providers.gradleProperty("versionSuffix").getOrElse("")

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        // The oldest supported release. `verifyPlugin` checks newer ones.
        intellijIdea("2025.3")
        bundledPlugin("com.intellij.java")
        bundledPlugin("com.intellij.gradle")
        bundledPlugin("org.jetbrains.plugins.terminal")
        bundledPlugin("JavaScript")
        bundledPlugin("NodeJS")
        plugin("PythonCore", "253.28294.334")
        plugin("org.jetbrains.plugins.go", "253.28294.251")
        plugin("com.jetbrains.rust", "253.28294.352")
        plugin("com.intellij.nativeDebug", "253.28294.251")
        testFramework(TestFrameworkType.Platform)
        pluginVerifier()
    }
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.opentest4j:opentest4j:1.3.0")
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        // the Kotlin standard library that 2025.3 ships
        apiVersion = KotlinVersion.KOTLIN_2_2
        languageVersion = KotlinVersion.KOTLIN_2_2
        jvmDefault = JvmDefaultMode.NO_COMPATIBILITY
    }
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "253"
        }
    }
    pluginVerification {
        ides {
            create(IntelliJPlatformType.IntellijIdea, "2025.3")
            create(IntelliJPlatformType.IntellijIdea, "2026.3")
            // these bundle the Python and Go plugins
            create(IntelliJPlatformType.PyCharm, "2025.3")
            create(IntelliJPlatformType.PyCharm, "2026.3")
            // not GoLand 2025.3: the verifier wrongly assumes that it has the Java plugin
            create(IntelliJPlatformType.GoLand, "2026.3")
            // these bundle the Rust plugin and its debugger
            create(IntelliJPlatformType.RustRover, "2025.3")
            create(IntelliJPlatformType.RustRover, "2026.3")
        }
    }
}
