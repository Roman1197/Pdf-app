import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Pure Kotlin Multiplatform module: JVM (also consumed by the Android app) and iOS.
// Platform code (Android, iOS) arrives in the milestone that needs it; see README.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
}

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_11) }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(projects.core.model)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
