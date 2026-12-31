plugins {
    alias(libs.plugins.stikerin.android.application)
    alias(libs.plugins.stikerin.android.compose)
    alias(libs.plugins.stikerin.hilt)
}

android {
    namespace = "com.ikanasinn.stikerin"

    defaultConfig {
        // Final package (see CLAUDE.md): the WhatsApp sticker provider authority is derived from it.
        applicationId = "com.ikanasinn.stikerin"
        versionCode = 11
        versionName = "1.1.0"

        // Optional backup (see README): the Authentik provider, its public client and the API.
        // gradle.properties has the production server; example.com values show the backup as not set up.
        buildConfigField("String", "BACKUP_AUTH_ISSUER", backupSetting("stikerin.backup.authIssuer"))
        buildConfigField("String", "BACKUP_AUTH_CLIENT_ID", backupSetting("stikerin.backup.authClientId"))
        buildConfigField("String", "BACKUP_API_URL", backupSetting("stikerin.backup.apiUrl"))
        // AppAuth's redirect activity listens on <applicationId>:/oauth2redirect.
        manifestPlaceholders["appAuthRedirectScheme"] = "com.ikanasinn.stikerin"
    }

    buildFeatures {
        buildConfig = true
    }

    // Release signing comes from the environment (GitHub Secrets in CI); the keystore is never
    // committed. Without it the release build is left unsigned and cannot be installed.
    val keystorePath = System.getenv("STIKERIN_KEYSTORE_PATH")
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("STIKERIN_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("STIKERIN_KEY_ALIAS")
                keyPassword = System.getenv("STIKERIN_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    androidResources {
        // WhatsApp reads files through the provider; keep WebP uncompressed like the sample.
        noCompress += "webp"
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:data"))
    implementation(project(":core:database"))
    implementation(project(":core:webp"))
    implementation(project(":core:whatsapp"))
    implementation(project(":core:sync"))
    implementation(project(":core:segmentation"))
    implementation(project(":feature:editor"))
    implementation(project(":feature:home"))
    implementation(project(":feature:pack"))
    implementation(project(":feature:picker"))
    implementation(project(":feature:settings"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
}

/** A quoted string for buildConfigField, from a Gradle property (gradle.properties, -P or ORG_GRADLE_PROJECT_*). */
fun backupSetting(name: String): String {
    val value = providers.gradleProperty(name).orNull.orEmpty()
    return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
