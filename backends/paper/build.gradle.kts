plugins {
    id("visiondisplay.java")
}

dependencies {
    api(project(":backends:bukkit"))

    compileOnly(libs.paper.api)

    testImplementation(libs.paper.api)
    testImplementation(testFixtures(project(":api")))
}
