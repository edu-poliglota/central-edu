plugins {
    id("com.android.application")
}

// A versão vem da tag do release (v1.0.0 -> 1.0.0); fora de um release é 0.0.0.
val versao = (findProperty("versao") as String?) ?: "0.0.0"
val partes = versao.split(".").map { it.toInt() }

android {
    namespace = "com.edupoliglota.central"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.edupoliglota.central"
        minSdk = 26
        targetSdk = 35
        versionName = versao
        versionCode = maxOf(1, partes[0] * 10000 + partes[1] * 100 + partes[2])
    }

    // A chave fica só nos segredos do GitHub. Toda versão precisa sair com a mesma.
    val chave = System.getenv("ANDROID_KEYSTORE_PATH")
    signingConfigs {
        if (chave != null) create("release") {
            storeFile = file(chave)
            storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("ANDROID_KEY_ALIAS")
            keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (chave != null) "release" else "debug")
        }
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    buildFeatures {
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}

// O app não usa nenhuma biblioteca: só o que já vem no Android.
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
