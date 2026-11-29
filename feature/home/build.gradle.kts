plugins {
    alias(libs.plugins.stikerin.android.feature)
}

android {
    namespace = "com.ikanasinn.stikerin.feature.home"
}

dependencies {
    implementation(project(":core:whatsapp"))
}

dependencies {
    testImplementation(project(":core:testing"))
}
