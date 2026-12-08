plugins {
    id("com.android.application")
}
android {
    namespace = "app.ezcall.android.legacy"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.kiancall.sender.legacy"
        minSdk = 23
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
}
