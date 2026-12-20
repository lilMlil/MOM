plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
}
android {
    namespace = "dev.novelreader"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.novelreader"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.15.0")
    for (suffix in listOf("", "-chinese", "-japanese", "-korean"))
        implementation("com.google.mlkit:text-recognition$suffix:16.0.1")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.8.0")
    testImplementation("junit:junit:4.13.2")
}
