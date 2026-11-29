plugins {
    alias(libs.plugins.stikerin.android.library)
    alias(libs.plugins.stikerin.hilt)
    alias(libs.plugins.room)
}

android {
    namespace = "com.ikanasinn.stikerin.core.database"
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

android {
    // Exported schemas let MigrationTestHelper build every old version in tests.
    sourceSets.getByName("test").assets.srcDir("$projectDir/schemas")
}

dependencies {
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext.junit)
}
