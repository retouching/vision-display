import java.io.File
import me.champeau.gradle.japicmp.JapicmpTask

plugins {
    id("com.vanniktech.maven.publish")
    id("me.champeau.gradle.japicmp")
}

val sourceSets = extensions.getByType<SourceSetContainer>()

val snippets =
    sourceSets.create("snippets") {
        java.srcDir("src/snippets/java")
        compileClasspath += sourceSets.named("main").get().output + sourceSets.named("main").get().compileClasspath
    }

tasks.named<Javadoc>("javadoc") {
    onlyIf("the module has classes beyond package-info.java") { task ->
        (task as Javadoc).source.files.any { it.name != "package-info.java" }
    }

    val doclet = options as StandardJavadocDocletOptions

    doclet.addBooleanOption("Xdoclint:all", true)
    doclet.addBooleanOption("Werror", true)
    doclet.addStringOption("-snippet-path", snippets.java.srcDirs.joinToString(File.pathSeparator))
    doclet.overview = "src/main/javadoc/overview.html"
    doclet.encoding = "UTF-8"
}

val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val baselineVersionString = catalog.findVersion("api-baseline").map { it.requiredVersion }.orElse(null)

fun registerJapicmpTask(baseline: String?): TaskProvider<*> {
    if (baseline == null) {
        return tasks.register("japicmp") {
            onlyIf("a baseline version is published") { false }
        }
    }

    return tasks.register<JapicmpTask>("japicmp") {
        val baselineDependency = dependencies.create("party.maigo.visiondisplay:api:$baseline")
        val baselineConfiguration =
            configurations.detachedConfiguration(baselineDependency).apply {
                isTransitive = false
            }
        oldClasspath.from(baselineConfiguration)
        newClasspath.from(tasks.named("jar"))

        onlyBinaryIncompatibleModified.set(true)
        failOnModification.set(true)
        failOnSourceIncompatibility.set(true)
        annotationExcludes.set(
            listOf(
                "@org.jetbrains.annotations.ApiStatus.Experimental",
                "@org.jetbrains.annotations.ApiStatus.Internal",
            )
        )

        txtOutputFile.set(layout.buildDirectory.file("reports/japicmp/api.txt"))
    }
}

val japicmp = registerJapicmpTask(baselineVersionString)

tasks.named("check") {
    dependsOn(tasks.named("javadoc"), tasks.named(snippets.compileJavaTaskName), japicmp)
}

mavenPublishing {
    coordinates("party.maigo.visiondisplay", "api", project.version.toString())

    publishToMavenCentral()

    if (project.hasProperty("signingInMemoryKey")) {
        signAllPublications()
    }

    pom {
        name = "Vision Display API"
        description = "Public Java API for Vision Display"
        url = "https://github.com/retouching/vision-display"

        licenses {
            license {
                name = "Apache-2.0"
                url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
            }
        }

        developers {
            developer {
                id = "retouching"
                name = "retouching"
            }
        }

        scm {
            url = "https://github.com/retouching/vision-display"
            connection = "scm:git:https://github.com/retouching/vision-display.git"
            developerConnection = "scm:git:ssh://git@github.com/retouching/vision-display.git"
        }
    }
}
