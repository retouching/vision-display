plugins {
    id("visiondisplay.java")
    id("visiondisplay.shadow")
}

dependencies {
    implementation(project(":media"))
    implementation(project(":core"))

    testImplementation(testFixtures(project(":api")))
}

tasks.named<Jar>("jar") {
    manifest {
        attributes["Main-Class"] = "party.maigo.visiondisplay.cli.VisionDisplayCli"
    }
}
