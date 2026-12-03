plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

android {
    namespace = "com.jadupe.sdk"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        minSdk = 21

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    publishing { singleVariant("release") }

}

dependencies {
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    implementation("androidx.browser:browser:1.8.0")
}

publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = "com.github.newdeveloper360"
            artifactId = "jadupe-android-sdk"
            version = "1.0.0"

            afterEvaluate {
                from(components["release"])
            }
        }
    }
}
