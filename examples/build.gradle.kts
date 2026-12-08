plugins {
    java
}

group = "party.maigo.visiondisplay.example"
version = "0.1.0"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.compilerArgs.addAll(listOf("-Xlint:all,-serial,-processing", "-Werror"))
}

val visionDisplayVersion = providers.gradleProperty("visionDisplayVersion").orElse("0.0.0-SNAPSHOT")

dependencies {
    compileOnly("party.maigo.visiondisplay:api:${visionDisplayVersion.get()}")
    compileOnly("org.spigotmc:spigot-api:1.21-R0.1-20240807.214924-87")
}
