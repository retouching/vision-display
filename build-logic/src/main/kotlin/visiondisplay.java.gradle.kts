import com.diffplug.spotless.LineEnding
import net.ltgt.gradle.errorprone.errorprone

plugins {
    `java-library`
    id("com.diffplug.spotless")
    id("net.ltgt.errorprone")
}

group = "party.maigo.visiondisplay"
if (version == Project.DEFAULT_VERSION) {
    version = "0.0.0-SNAPSHOT"
}

dependencyLocking {
    lockAllConfigurations()
    lockMode = LockMode.STRICT
    // Gradle normalizes timestamped Maven snapshots to -SNAPSHOT in lockfiles, which then
    // conflicts with the pinned timestamped versions in libs.versions.toml on subsequent runs.
    // Both compileOnly server APIs remain pinned by timestamp in the catalog, verified by SHA-256
    // in gradle/verification-metadata.xml, and all their transitive dependencies stay strictly locked.
    ignoredDependencies.addAll(listOf("org.spigotmc:spigot-api", "io.papermc.paper:paper-api"))
}

project.buildscript.configurations.configureEach {
    resolutionStrategy.activateDependencyLocking()
}

tasks.register("resolveAndLockAll") {
    notCompatibleWithConfigurationCache("Resolves every configuration at execution time")

    doFirst {
        require(gradle.startParameter.isWriteDependencyLocks) { "run with --write-locks" }
    }

    doLast {
        configurations.filter { it.isCanBeResolved }.forEach { it.resolve() }
    }
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

val isCliModule = project.name == "cli"

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.encoding = "UTF-8"
    // serial: exception classes inherit Serializable and are never serialized.
    // processing: annotations (e.g. JSpecify, JetBrains) are not claimed by an annotation processor.
    options.compilerArgs.addAll(listOf("-Xlint:all,-serial,-processing", "-Werror"))

    options.errorprone {
        disableWarningsInGeneratedCode = true

        error(
            "MultipleTopLevelClasses",
            "WildcardImport",
            "NonFinalStaticField",
            "FieldCanBeFinal",
            "UnnecessaryDefaultInEnumSwitch",
            "InterruptedExceptionSwallowed",
            "BanSerializableRead",
            "BanClassLoader",
            "DefaultLocale",
            "ReturnsNullCollection",
        )

        if (isCliModule) {
            disable("SystemExitOutsideMain", "SystemOut")
        } else {
            error("SystemExitOutsideMain", "SystemOut")
        }

        error("NullAway")
        option("NullAway:AnnotatedPackages", "party.maigo.visiondisplay")
        option("NullAway:JSpecifyMode", "true")
        option("NullAway:CheckOptionalEmptiness", "true")
    }
}

val apacheLicenseHeader =
    """
    /*
     * Copyright 2026 retouching
     *
     * Licensed under the Apache License, Version 2.0 (the "License");
     * you may not use this file except in compliance with the License.
     * You may obtain a copy of the License at
     *
     *     http://www.apache.org/licenses/LICENSE-2.0
     *
     * Unless required by applicable law or agreed to in writing, software
     * distributed under the License is distributed on an "AS IS" BASIS,
     * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
     * See the License for the specific language governing permissions and
     * limitations under the License.
     */
    """.trimIndent() + "\n\n"

spotless {
    java {
        lineEndings = LineEnding.UNIX
        palantirJavaFormat()
        removeUnusedImports()
        importOrder()
        formatAnnotations()
        licenseHeader(apacheLicenseHeader, "(package |import |open |module |/\\*\\*|@)")
        trimTrailingWhitespace()
        endWithNewline()
    }

    // Spotless JavaExtension excludes package-info.java from licenseHeader via unsupportedJvmFilesFilter().
    format("packageInfo") {
        target("src/**/package-info.java")
        lineEndings = LineEnding.UNIX
        licenseHeader(apacheLicenseHeader, "(package |/\\*\\*|@)")
        trimTrailingWhitespace()
        endWithNewline()
    }
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
    errorprone(libs.findLibrary("errorprone-core").get())
    errorprone(libs.findLibrary("nullaway").get())
    compileOnly(libs.findLibrary("errorprone-annotations").get())
    testCompileOnly(libs.findLibrary("errorprone-annotations").get())

    testImplementation(platform(libs.findLibrary("junit-bom").get()))
    testImplementation(libs.findLibrary("junit-jupiter").get())
    testRuntimeOnly(libs.findLibrary("junit-platform-launcher").get())
    testImplementation(libs.findLibrary("assertj-core").get())
    testImplementation(libs.findLibrary("archunit-junit6").get())
}

pluginManager.withPlugin("java-test-fixtures") {
    dependencies {
        "testFixturesCompileOnly"(libs.findLibrary("errorprone-annotations").get())
    }
}

val testTmpDir = layout.buildDirectory.dir("tmp/test")

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    maxHeapSize = "256m"
    systemProperty("junit.jupiter.execution.timeout.default", "10s")
    val tmpDirFile = testTmpDir.get().asFile
    systemProperty("java.io.tmpdir", tmpDirFile.absolutePath)

    doFirst {
        tmpDirFile.mkdirs()
    }
}

val testOnJava21 =
    tasks.register<Test>("testOnJava21") {
        javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(21) }
        testClassesDirs = sourceSets.test.get().output.classesDirs
        classpath = sourceSets.test.get().runtimeClasspath
    }

tasks.check {
    dependsOn(testOnJava21)
}
