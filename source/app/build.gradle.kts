import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}
android {
    namespace = "app.mobilebrowser"
    compileSdk = 37
    defaultConfig {
        applicationId = "app.mobilebrowser" // Stays as it is: Android would take a new one for a different app, and updates would stop.
        minSdk = 31
        targetSdk = 36
        versionCode = 48
        versionName = "0.12.2"
        // A stand-in for Google Drive while testing: -PsyncTest=http://10.0.2.2:8899. Empty in every released build.
        buildConfigField("String", "SYNC_TEST", "\"${providers.gradleProperty("syncTest").getOrElse("")}\"")
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug") // So it installs straight away. Use your own key before publishing.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true; buildConfig = true }
    // The model engine exists for 64-bit phones only, so its helpers are dead weight in the 32-bit APK.
    packaging { jniLibs { excludes += "lib/armeabi-v7a/libLiteRt*.so" } }
    // The translator's native library is about 16 MB per processor type, so each gets its own APK.
    splits { abi { isEnable = true; reset(); include("arm64-v8a", "armeabi-v7a", "x86_64"); isUniversalApk = false } }
}
/** The app carries the browser extension and hands it to the computer itself. */
abstract class PackExtension : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val from: DirectoryProperty
    @get:OutputDirectory abstract val into: DirectoryProperty
    @TaskAction fun pack() {
        val root = from.get().asFile
        into.get().asFile.listFiles()?.forEach { it.delete() }
        ZipOutputStream(into.file("SearchUP-extension.zip").get().asFile.outputStream()).use { z ->
            root.walkTopDown().filter { it.isFile && !it.name.startsWith(".") }.sortedBy { it.path }.forEach { f ->
                z.putNextEntry(ZipEntry("SearchUP-extension/" + f.relativeTo(root).invariantSeparatorsPath).apply { time = 0 }); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
        }
    }
}
val packExtension = tasks.register<PackExtension>("packExtension") { from.set(rootProject.layout.projectDirectory.dir("extension")) }
androidComponents { onVariants { it.sources.assets?.addGeneratedSourceDirectory(packExtension, PackExtension::into) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.webkit:webkit:1.16.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("com.google.android.gms:play-services-auth:22.0.0")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
    implementation("com.google.mlkit:genai-prompt:1.0.0")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")
    testImplementation("junit:junit:4.13.2")
}
