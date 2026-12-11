plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Número da compilação vem do GitHub Actions: cada APK novo tem versionCode maior.
val buildNumber = (System.getenv("VERSION_CODE") ?: "1").toInt()

// O Spotify App Remote SDK não está no Maven: é um .aar baixado do repositório
// oficial (spotify/android-sdk) para app/libs. Sem ele, o app compila com uma
// implementação que informa "SDK ausente" e usa apenas Deep Links.
val spotifyAar = file("libs/spotify-app-remote-release-0.8.0.aar")
val hasSpotifySdk = spotifyAar.exists()

android {
    namespace = "br.vitoria.nfcautomations"
    compileSdk = 35

    defaultConfig {
        applicationId = "br.vitoria.nfcautomations"
        minSdk = 29
        targetSdk = 35
        versionCode = buildNumber
        versionName = "0.3.$buildNumber"
        buildConfigField("boolean", "HAS_SPOTIFY_SDK", hasSpotifySdk.toString())
        // Redirect URI padrão sugerido para o Spotify (pode ser alterado no app).
        manifestPlaceholders["redirectSchemeName"] = "nfcautomations"
        manifestPlaceholders["redirectHostName"] = "spotify-callback"
        manifestPlaceholders["redirectPathPattern"] = ".*"
    }

    signingConfigs {
        create("release") {
            val keystore = System.getenv("KEYSTORE_FILE")
            if (keystore != null) {
                storeFile = file(keystore)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (System.getenv("KEYSTORE_FILE") != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    sourceSets["main"].java.srcDir(if (hasSpotifySdk) "src/spotify/java" else "src/nospotify/java")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    packaging {
        resources.excludes += setOf("META-INF/AL2.0", "META-INF/LGPL2.1", "META-INF/*.kotlin_module")
    }
}

// Documentação (README e docs/*.md) incluída no APK para leitura offline em Ajustes › Documentação.
val copyDocs by tasks.registering(Copy::class) {
    from(rootProject.file("docs"))
    from(rootProject.file("README.md"))
    include("*.md")
    into(layout.buildDirectory.dir("generated/docsAssets/docs"))
}
android.sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/docsAssets"))
tasks.named("preBuild") { dependsOn(copyDocs) }

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.biometric)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.zxing.core)
    implementation(libs.reorderable)

    if (hasSpotifySdk) {
        implementation(files(spotifyAar))
        implementation(libs.gson)
    }

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
