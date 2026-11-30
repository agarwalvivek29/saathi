plugins { id("com.android.application") }

android {
    namespace = "com.saathi.app"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.saathi.app"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }
    buildTypes { release { isMinifyEnabled = false } }
}
