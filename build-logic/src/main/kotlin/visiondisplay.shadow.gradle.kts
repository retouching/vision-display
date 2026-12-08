import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import java.util.zip.ZipFile

plugins {
    java
    id("com.gradleup.shadow")
}

val isPluginModule = project.name == "vision-display"

val shadowJarTask =
    tasks.named<ShadowJar>("shadowJar") {
        archiveBaseName = if (isPluginModule) "VisionDisplay" else "vision-display-cli"
        archiveClassifier = ""

        if (!isPluginModule) {
            manifest {
                attributes["Main-Class"] = "party.maigo.visiondisplay.cli.VisionDisplayCli"
            }
        }

        filesMatching("META-INF/services/**") {
            duplicatesStrategy = DuplicatesStrategy.INCLUDE
        }
        mergeServiceFiles()
        relocate("org.replikativ", "party.maigo.visiondisplay.libs.replikativ")
        relocate("com.twelvemonkeys", "party.maigo.visiondisplay.libs.twelvemonkeys")
    }

if (isPluginModule) {
    tasks.named<ProcessResources>("processResources") {
        val projectVersion = project.version.toString()

        inputs.property("version", projectVersion)
        filesMatching("plugin.yml") {
            expand("version" to projectVersion)
        }
    }

    val verifyPluginJar =
        tasks.register("verifyPluginJar") {
            val jarFile = shadowJarTask.flatMap { it.archiveFile }
            inputs.file(jarFile)

            doLast {
                ZipFile(jarFile.get().asFile).use { zip ->
                    val entries = zip.entries().asSequence().toList()
                    val names = entries.map { it.name }.toSet()

                    val leaked =
                        names.filter {
                            it.endsWith(".class") && !it.startsWith("party/maigo/visiondisplay/")
                        }
                    val signatures = names.filter { it.matches(Regex("META-INF/[^/]+\\.(SF|RSA|DSA)")) }

                    check(leaked.isEmpty()) { "unrelocated classes in the plugin jar: ${leaked.take(10)}" }
                    check(signatures.isEmpty()) { "signature files in the plugin jar: $signatures" }

                    val serviceEntries =
                        entries.filter {
                            it.name.startsWith("META-INF/services/") && !it.isDirectory
                        }
                    val missingProviders = mutableListOf<String>()
                    for (entry in serviceEntries) {
                        zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).useLines { lines ->
                            lines
                                .map { it.substringBefore('#').trim() }
                                .filter { it.isNotEmpty() }
                                .forEach { className ->
                                    val classPath = className.replace('.', '/') + ".class"
                                    if (classPath !in names) {
                                        missingProviders.add("${entry.name} -> $className")
                                    }
                                }
                        }
                    }

                    check(missingProviders.isEmpty()) {
                        "orphan META-INF/services entries in the plugin jar: $missingProviders"
                    }

                    val paperProviderService =
                        "META-INF/services/party.maigo.visiondisplay.backend.bukkit.bootstrap.TaskSchedulerProvider"
                    check(paperProviderService in names) {
                        "the service file of the Paper backend is missing: $paperProviderService"
                    }
                }
            }
        }

    tasks.named("check") {
        dependsOn(verifyPluginJar)
    }
}
