import net.ltgt.gradle.errorprone.errorprone

plugins {
    id("me.champeau.jmh")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
val jmhIncludes = providers.gradleProperty("jmh.includes")

jmh {
    jmhVersion = libs.findVersion("jmh").get().requiredVersion
    profilers.add("gc")
    resultFormat = "JSON"
    if (jmhIncludes.isPresent) {
        includes.set(listOf(jmhIncludes.get()))
    }
}

pluginManager.withPlugin("java-test-fixtures") {
    dependencies {
        add("jmhImplementation", testFixtures(project))
    }
}

tasks.named<JavaCompile>("jmhCompileGeneratedClasses") {
    options.errorprone.enabled = false
    options.compilerArgs.removeAll { it.startsWith("-Xlint") || it == "-Werror" }
}

tasks.named("check") {
    dependsOn(tasks.named("compileJmhJava"))
}
