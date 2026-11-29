plugins {
    alias(libs.plugins.stikerin.android.feature)
}

android {
    namespace = "id.stikerin.feature.home"
}

dependencies {
    implementation(project(":core:whatsapp"))
}

dependencies {
    testImplementation(project(":core:testing"))
}
