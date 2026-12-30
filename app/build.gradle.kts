import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing lives OUTSIDE the repository (COK-22): credentials are read from
// <user.home>/.cookies-extractor/keystore.properties (store.file absolute path,
// store.password, key.alias, key.password). Debug builds and the test suite never
// touch it; release builds fail loudly when the file is missing or incomplete.
val keystorePropertiesFile = file(System.getProperty("user.home") + "/.cookies-extractor/keystore.properties")
val releaseKeystore = Properties().apply {
    if (keystorePropertiesFile.exists()) keystorePropertiesFile.inputStream().use { load(it) }
}
val hasReleaseCredentials = !releaseKeystore.isEmpty() &&
    listOf("store.file", "store.password", "key.alias", "key.password")
        .all { !releaseKeystore.getProperty(it).isNullOrBlank() }

val allowUnsignedRelease = file("fdroid-unsigned-marker").exists()

fun releaseCredential(key: String): String =
    releaseKeystore.getProperty(key)?.takeIf { it.isNotBlank() }
        ?: error("$keystorePropertiesFile is missing or has a blank '$key'")

android {
    namespace = "com.cookiesextractor.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.cookiesextractor.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 14
        versionName = "1.5.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (hasReleaseCredentials) {
            create("release") {
                storeFile = keystorePropertiesFile.parentFile.resolve(releaseCredential("store.file"))
                storePassword = releaseCredential("store.password")
                keyAlias = releaseCredential("key.alias")
                keyPassword = releaseCredential("key.password")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".spike"
            resValue("string", "app_name", "Cookie Extractor prova")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseCredentials) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    val validateReleaseCredentials = tasks.register("validateReleaseCredentials") {
        doLast {
            check(hasReleaseCredentials || allowUnsignedRelease) {
                "release build requires $keystorePropertiesFile (absolute store.file, " +
                    "store.password, key.alias, key.password); see README, Release signing"
            }
        }
    }
    tasks.matching { it.name in setOf("assembleRelease", "bundleRelease") }.configureEach {
        dependsOn(validateReleaseCredentials)
    }

    kotlinOptions {
        jvmTarget = "21"
    }
}

dependencies {
    implementation(project(":core:contract"))
    implementation(project(":core:platform"))
    implementation(project(":feature:cookiemanager"))
    implementation(project(":feature:odoo"))

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}
