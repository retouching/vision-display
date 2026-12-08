plugins {
    id("visiondisplay.java")
}

dependencies {
    api(project(":core"))

    testImplementation(testFixtures(project(":api")))
}
