plugins {
    id("visiondisplay.java")
    id("visiondisplay.jmh")
}

dependencies {
    api(project(":core"))
    implementation(libs.imageio.webp)

    testImplementation(testFixtures(project(":api")))
    testImplementation(testFixtures(project(":core")))
}
