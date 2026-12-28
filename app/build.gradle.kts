import java.util.Properties

plugins {
    id("com.android.application")
}

val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use(::load)
}

android {
    namespace = "vn.sanve.be"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "vn.sanve.be"
        minSdk = 33
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        listOf("TELEGRAM_TOKEN" to "telegram.token", "TELEGRAM_CHAT_ID" to "telegram.chatId").forEach { (field, key) ->
            buildConfigField("String", field, "\"${localProperties.getProperty(key, "").trim()}\"")
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
