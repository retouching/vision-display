plugins {
    id("visiondisplay.java")
}

dependencies {
    api(project(":core"))

    compileOnly(libs.spigot.api)
    compileOnly(libs.packetevents.spigot)
    compileOnly(libs.netty.transport)

    testImplementation(testFixtures(project(":api")))
    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.spigot.api)
    testImplementation(libs.packetevents.spigot)
    testImplementation(libs.netty.transport)
}
