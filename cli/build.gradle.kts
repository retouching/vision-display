plugins {
    id("visiondisplay.java")
    id("visiondisplay.shadow")
}

dependencies {
    implementation(project(":media"))
    implementation(project(":core"))

    testImplementation(testFixtures(project(":api")))
}
