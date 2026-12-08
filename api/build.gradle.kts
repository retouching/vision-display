plugins {
    id("visiondisplay.java")
    id("visiondisplay.fixtures")
    id("visiondisplay.publish")
}

dependencies {
    compileOnlyApi(libs.jspecify)
    compileOnlyApi(libs.jetbrains.annotations)
    compileOnly(libs.spigot.api)
}
