plugins {
    id("visiondisplay.java")
}

dependencies {
    api(project(":core"))

    compileOnly(libs.spigot.api)
    compileOnly(libs.packetevents.spigot)
    compileOnly(libs.netty.transport)

    testImplementation(testFixtures(project(":api")))
}
