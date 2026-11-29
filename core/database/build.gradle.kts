plugins {
    alias(libs.plugins.stikerin.android.library)
    alias(libs.plugins.stikerin.hilt)
    alias(libs.plugins.room)
}

android {
    namespace = "id.stikerin.core.database"
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    api(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.coroutines.android)
}
