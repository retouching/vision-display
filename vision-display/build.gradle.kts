plugins {
    id("visiondisplay.java")
    id("visiondisplay.shadow")
}

dependencies {
    implementation(project(":backends:paper"))
    implementation(project(":media"))

    compileOnly(libs.spigot.api)

    testImplementation(libs.spigot.api)
    testImplementation(testFixtures(project(":api")))
    testImplementation(testFixtures(project(":core")))
}
