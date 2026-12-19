import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// M0 engine spike: the PdfDoc interface implemented on Apache PDFBox 2.0.x, which has the same API
// as PdfBox-Android 2.0.27.0 (only the package differs: org.apache.pdfbox vs com.tom_roush.pdfbox).
// Runs on the JVM, so CI checks Hebrew/Russian forms, stamping and page ops on every push.
plugins {
    alias(libs.plugins.kotlinJvm)
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    implementation(projects.core.model)
    implementation(projects.core.pdf)
    implementation(libs.pdfbox)
    implementation(libs.icu4j)
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(projects.core.signatures)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.test {
    // Output PDFs land here; CI uploads them so they can be opened on a phone.
    systemProperty("spike.out", layout.buildDirectory.dir("spike-output").get().asFile.absolutePath)
    systemProperty("fonts.dir", rootProject.file("composeApp/src/commonMain/composeResources/font").absolutePath)
}
