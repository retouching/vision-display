# Build, CI and release

This page holds the Gradle build, the versions and their locking, the compiler options, the jars, the workflows, the
release and the git hooks. Lot 1 writes the build that this page describes. No snippet of this page has been
compiled: the names listed under "To confirm" are checked at the lot named there.

## Gradle

- The build is Gradle with the Kotlin DSL, run through the wrapper (`./gradlew`), never through a local Gradle.
- `build-logic/` is an included build (`pluginManagement { includeBuild("build-logic") }`) that reads the same
  version catalog. It holds one convention plugin per concern, and a module applies the ones it needs.
- No `allprojects {}` block, no `subprojects {}` block, no logic copied between two `build.gradle.kts` files.
- A module's `build.gradle.kts` holds two things only: the convention plugins it applies and its dependencies.
- `settings.gradle.kts` sets `rootProject.name = "vision-display-root"`: the root project never shares its name
  with the module `:vision-display`.
- `gradle.properties` turns on the configuration cache, the build cache and the parallel execution. A task that
  breaks one of them is fixed, never excluded. The one exception is `resolveAndLockAll`, which resolves every
  configuration at execution time.
- Archives are reproducible: no task changes the file order nor keeps a timestamp.
- Signing and publishing credentials never go in the `gradle.properties` of the repository. On the owner's machine
  they live in `~/.gradle/gradle.properties`.

`gradle.properties`:

```properties
org.gradle.configuration-cache=true
org.gradle.caching=true
org.gradle.parallel=true
```

The convention plugins of `build-logic/`:

| Convention plugin | Applied by | Holds |
|---|---|---|
| `visiondisplay.java` | every module | the toolchain, `--release 21`, the lints, Error Prone, NullAway, Spotless, dependency locking, the two test tasks, the test libraries |
| `visiondisplay.fixtures` | a module whose fakes another module uses; `api`, for `LayoutRules` | the test fixtures, which are never published |
| `visiondisplay.jmh` | a module that has benchmarks | JMH, and `compileJmhJava` in `check` |
| `visiondisplay.shadow` | `vision-display`, `cli` | Shadow and the relocations; for the plugin jar, the version in `plugin.yml` and `verifyPluginJar` |
| `visiondisplay.publish` | `api` alone | the strict Javadoc, the compiled snippets, japicmp, the publication to Maven Central |

The build file of a module, here `backends/bukkit/build.gradle.kts`. The aliases of the catalog are examples: lot 1
fixes them.

Write:

```kotlin
plugins {
    id("visiondisplay.java")
}

dependencies {
    api(project(":core"))

    compileOnly(libs.spigot.api)
    compileOnly(libs.packetevents.spigot)
    compileOnly(libs.netty.transport)

    testImplementation(testFixtures(project(":core")))
}
```

Never:

```kotlin
plugins {
    `java-library`
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(project(":media"))
    compileOnly("org.spigotmc:spigot-api:1.21+")
}

tasks.withType<JavaCompile> {
    options.release = 21
}
```

The second file applies no convention plugin, declares a repository in a module, adds a dependency between two
modules that the table of [architecture.md](architecture.md) does not have, writes a version outside the catalog,
uses a dynamic version, and copies build logic into a module.

## Versions and dependencies

- `gradle/libs.versions.toml` is the one place where a version is written. No version in a build file, no dynamic
  version (`+`, a range, `latest.release`).
- A version is a stable release: no qualifier of any kind (`alpha`, `beta`, `rc`, `M1`, `SNAPSHOT`). The one
  exception is under "Snapshots and repositories".
- The spec of a lot names each library that the lot adds and its version. The version is looked up during the
  sketch, on the release page of the library, never recalled from memory. It is approved with the spec and enters
  the catalog as written.
- A new dependency needs the owner's agreement first. The conditions it meets are S14
  ([security.md](security.md)).
- Agreed in the design, so not asked again: PacketEvents, JSpecify, the JetBrains annotations, a pure-Java zstd
  library, TwelveMonkeys ImageIO for WebP, the Spigot and Paper APIs, Netty as a `compileOnly` dependency of
  `backends/bukkit`, Shadow, the Maven Central publication plugin, japicmp, Error Prone, NullAway, Spotless with
  palantir-java-format, JUnit Jupiter, AssertJ, ArchUnit, JMH. Anything else is a new dependency. The zstd library
  is chosen at lot 1, against the question of "Assumptions checked" in [architecture.md](architecture.md).

The identity of each tool, without its version:

| Purpose | Identity |
|---|---|
| toolchains | plugin `org.gradle.toolchains.foojay-resolver-convention`, in `settings.gradle.kts` |
| format | plugin `com.diffplug.spotless`, with the step `palantirJavaFormat()` |
| static analysis | plugin `net.ltgt.errorprone`, `com.google.errorprone:error_prone_core`, `com.uber.nullaway:nullaway` |
| annotations | `org.jspecify:jspecify`, `org.jetbrains:annotations` |
| tests | `org.junit:junit-bom` of the current major of JUnit, `org.assertj:assertj-core`, ArchUnit with its module for that major |
| benchmarks | plugin `me.champeau.jmh`, `org.openjdk.jmh:jmh-core` |
| fat jars | plugin `com.gradleup.shadow`, never `com.github.johnrengelman.shadow`, its former identifier |
| API comparison | plugin `me.champeau.gradle.japicmp` |
| publication | plugin `com.vanniktech.maven.publish` |

The scope of each dependency, module by module, is the table "The dependencies" of
[architecture.md](architecture.md). The build files follow these rules:

- What the server provides is `compileOnly` and never enters a jar: the Spigot API, the Paper API, PacketEvents and
  Netty. Netty is declared in `backends/bukkit` alone, at the version that the oldest server of the range ships.
- The Spigot API is `compileOnly` in `api`, never `compileOnlyApi`: a module that needs Bukkit declares it itself.
- JSpecify and the JetBrains annotations are `compileOnlyApi` in `api`.
- The server APIs are those of the oldest Minecraft version of the range.

## Snapshots and repositories

- No snapshot, with one exception: the Spigot API and the Paper API, which their projects publish as snapshots
  only. Both are `compileOnly`, are never shaded, and come from their own repository through a content filter. No
  class of a snapshot enters a shipped jar.
- The catalog pins the timestamped build of each of the two snapshots, never the moving `-SNAPSHOT` version: a
  moving version cannot be locked.
- A dynamic version that the documentation of a platform advises is never copied: the catalog names one build.
- Repositories are declared once, in `settings.gradle.kts`, with `FAIL_ON_PROJECT_REPOS`. Every repository that is
  not Maven Central has a content filter, group by group.
- A transitive dependency that no filter lets through is added to the filter of its repository, group by group. A
  filter is never widened to a whole repository.

`settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS

    repositories {
        mavenCentral()

        maven("https://hub.spigotmc.org/nexus/content/repositories/snapshots/") {
            name = "spigot"
            mavenContent { snapshotsOnly() }
            content { includeGroup("org.spigotmc") }
        }

        maven("https://repo.papermc.io/repository/maven-public/") {
            name = "paper"
            content { includeGroup("io.papermc.paper") }
        }

        maven("https://repo.codemc.io/repository/maven-releases/") {
            name = "codemc"
            mavenContent { releasesOnly() }
            content { includeGroup("com.github.retrooper") }
        }
    }
}
```

## Locking and verification

- Dependency locking is on for every configuration of every project, for `build-logic` and for the classpath of
  the build scripts, in `LockMode.STRICT`: a configuration without lock state fails the build. The lockfiles are
  committed.
- `./gradlew dependencies --write-locks` locks the root project alone, which has no dependency. The lockfiles are
  written by `resolveAndLockAll`, a task of `visiondisplay.java` that resolves every configuration of its project.
- Dependency verification is on: `gradle/verification-metadata.xml` holds the SHA-256 of every artifact, the
  plugins included.
- `gradle/wrapper/gradle-wrapper.properties` has a `distributionSha256Sum` entry.
- After a change of the catalog, one command refreshes the lockfiles and the verification metadata. Both are
  committed with the change:

  ```
  ./gradlew resolveAndLockAll --write-locks --write-verification-metadata sha256
  ```

- A checksum that changes for a version that did not change stops the work: the agent asks the owner.
- A lockfile, the verification metadata and the wrapper change only in a commit whose message names the dependency
  or the Gradle version that changes.
- Nobody edits a lockfile or the verification metadata by hand.

In `visiondisplay.java`:

```kotlin
dependencyLocking {
    lockAllConfigurations()
    lockMode = LockMode.STRICT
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
```

## Compilation

The floor is Java 21: every class file targets it. The compiler is the one of JDK 25, and the tests run on both.

- The toolchain is JDK 25 and `options.release = 21`, in every module, `cli` included.
- `test` runs on Java 25 and `testOnJava21` on Java 21. Both are part of `check`.
- `-Xlint:all -Werror`: a warning fails the build. `deprecation` and `removal` are part of `all`, so a call to a
  deprecated method does not compile.
- Error Prone and NullAway run at every compilation, the tests included.
- Spotless checks the format and the licence header (`spotlessCheck`) and fixes them (`spotlessApply`). What it
  formats is in "Formatting" of [java.md](java.md).

In `visiondisplay.java`:

```kotlin
java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

val testOnJava21 = tasks.register<Test>("testOnJava21") {
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(21) }
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath

    useJUnitPlatform()
}

tasks.check {
    dependsOn(testOnJava21)
}
```

### The lints and the checks

```kotlin
tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.compilerArgs.addAll(listOf("-Xlint:all,-serial,-processing", "-Werror"))

    options.errorprone {
        disableWarningsInGeneratedCode = true

        error(
            "MultipleTopLevelClasses", "WildcardImport", "NonFinalStaticField", "FieldCanBeFinal",
            "UnnecessaryDefaultInEnumSwitch", "InterruptedExceptionSwallowed", "BanSerializableRead",
            "BanClassLoader", "DefaultLocale", "ReturnsNullCollection", "SystemExitOutsideMain", "SystemOut")

        error("NullAway")
        option("NullAway:AnnotatedPackages", "party.maigo.visiondisplay")
        option("NullAway:JSpecifyMode", "true")
        option("NullAway:CheckOptionalEmptiness", "true")
    }
}
```

- Two lints are excluded, each with its reason next to it in the convention plugin: `serial` (the exceptions are
  `Serializable` by inheritance and are never serialized) and `processing` (annotations that no processor claims).
- Every default check of Error Prone is fatal through `-Werror`. The call to `error(...)` raises twelve more
  checks to errors.
- `SystemOut` and `SystemExitOutsideMain` are off in `cli`, the one module that prints and exits.
- `MissingDefault` and `Var` stay off. The first asks for the `default` branch that L13
  ([AGENTS.md](../../AGENTS.md)) forbids.
- The default checks expected to stop the first build most often are `ArrayRecordComponent`,
  `FutureReturnValueIgnored`, `MissingSummary` and `UnusedVariable`. The fix is in the code.
- NullAway checks every class under `party.maigo.visiondisplay`, in JSpecify mode. `OnlyNullMarked` is never used:
  with it, a package whose `package-info.java` lacks `@NullMarked` would go unchecked without a message.
- `@SuppressWarnings("NullAway")` is never written; the other rules of nullness are in [java.md](java.md).
- These two lists are the starting lists. Lot 1 adjusts them during its first build, then they are frozen: from
  then on, a change of either list is the owner's call.
- An exclusion is written once, in `visiondisplay.java`, with its reason. Never in the build file of a module,
  never as a `@SuppressWarnings` without a reason.
- A lint that fires on a third-party jar is reported to the owner, never silenced in one module.

### What `check` runs

`./gradlew check` runs the whole build of the seven modules:

| Scope | Tasks |
|---|---|
| every module | `spotlessCheck`; the compilation of the main, test and fixture sources with the lints, Error Prone and NullAway; `test` and `testOnJava21`, which hold the unit tests and the architecture test |
| a module that has benchmarks | `compileJmhJava` |
| `api` | `javadoc`, the compilation of the snippets, `japicmp` |
| `vision-display` | `verifyPluginJar` |

Every resolution also checks the lock state and the checksums of "Locking and verification".

### The tests

- Both test tasks set `java.io.tmpdir` inside `build/`.
- Both run with a bounded heap (`maxHeapSize`) and a default timeout per test: an allocation sized by a hostile
  input fails with `OutOfMemoryError`, and a parser that loops fails. The starting values are 256 MB and 10 s; lot 1
  keeps them or changes them once, in `visiondisplay.java`.
- The shape of a test, the fakes and the fixtures are in [tests.md](tests.md).

### The benchmarks

- Benchmarks never run in `check`. `check` compiles them (`compileJmhJava`) with the compiler options of the tests,
  so that a rename breaks the build on the day it is made.
- The sources that JMH generates are compiled without Error Prone, without NullAway and without `-Werror`.
- `visiondisplay.jmh` applies `me.champeau.jmh`, sets `profilers = ["gc"]` and `resultFormat = "JSON"`, and reads
  `includes` from the property `jmh.includes`.
- One benchmark class runs with `./gradlew :<module>:jmh -Pjmh.includes=<Kernel>Benchmark`. The results are written
  to `<module>/build/results/jmh/results.json` and are never committed.
- No workflow runs a benchmark: a shared runner is too noisy. What a benchmark measures and where its summary goes
  are in [performance.md](performance.md).

## The Javadoc, the snippets and japicmp of `api`

`visiondisplay.publish` holds what the published module needs.

- The Javadoc of `api` is built with `-Xdoclint:all -Werror`: a missing or broken comment fails `check`.
- A code example of the Javadoc is a region of a class under `api/src/snippets/java`, referenced with
  `{@snippet class="..." region="..."}`. `check` compiles these classes, so an example cannot drift from the API.
- `japicmp` compares the jar of `api` with the previous release. The version of that release is the entry
  `api-baseline` of the catalog. The entry is absent until the first release: the task is skipped, and `check`
  passes.
- After a stable release, one commit sets `api-baseline` to the released version and refreshes the lockfiles.
- The elements annotated with `@ApiStatus.Experimental` or `@ApiStatus.Internal` are outside the comparison.
- While the major version is 0, a minor version may break the API. `japicmp` still compares with the previous
  release and reports the break; the break is the owner's call and is committed with `!`. How the task lets an
  accepted break through is settled at the sketch of the first change that breaks a published version.

The Javadoc and the snippets:

```kotlin
val snippets by sourceSets.creating {
    java.srcDir("src/snippets/java")
    compileClasspath += sourceSets.main.get().output + sourceSets.main.get().compileClasspath
}

tasks.javadoc {
    val doclet = options as StandardJavadocDocletOptions

    doclet.addBooleanOption("Xdoclint:all", true)
    doclet.addBooleanOption("Werror", true)
    doclet.addStringOption("-snippet-path", snippets.java.srcDirs.joinToString(File.pathSeparator))
    doclet.overview = "src/main/javadoc/overview.html"
    doclet.encoding = "UTF-8"
}

tasks.check {
    dependsOn(tasks.javadoc, tasks.named(snippets.compileJavaTaskName))
}
```

The comparison. `baselineJar` is the jar of the previous release, resolved from a detached configuration:

```kotlin
val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val baseline = catalog.findVersion("api-baseline")

tasks.register<JapicmpTask>("japicmp") {
    onlyIf("a baseline version is published") { baseline.isPresent }

    oldClasspath.from(baselineJar)
    newClasspath.from(tasks.jar)

    onlyBinaryIncompatibleModified = true
    failOnModification = true
    failOnSourceIncompatibility = true
    annotationExcludes = listOf(
        "@org.jetbrains.annotations.ApiStatus.Experimental", "@org.jetbrains.annotations.ApiStatus.Internal")

    txtOutputFile = layout.buildDirectory.file("reports/japicmp/api.txt")
}
```

## The jars

| Artifact | Module | Made by |
|---|---|---|
| `VisionDisplay-<version>.jar` | `vision-display` | `./gradlew :vision-display:shadowJar` |
| `vision-display-cli-<version>.jar` | `cli` | `./gradlew :cli:shadowJar` |
| `party.maigo.visiondisplay:api:<version>`, with its sources jar and its Javadoc jar | `api` | the release workflow |

- The name of the plugin is `VisionDisplay`: `plugin.yml` has `name: VisionDisplay`, the name that a third-party
  plugin writes in its `depend:`.
- Every library that the plugin needs and that the server does not provide is shaded into the jar and relocated
  under `party.maigo.visiondisplay.libs`, S13 ([security.md](security.md)). PacketEvents is not in the jar.
- One `relocate` call per shaded library. `enableAutoRelocation` is never used: it would also move the classes of
  `api`, and the plugins compiled against `party.maigo.visiondisplay.api` would no longer link.
- The service files are merged (`mergeServiceFiles()`).
- `plugin.yml` has `version: '${version}'`, and the build writes the version of the project there.
- `verifyPluginJar`, a task of `check`, opens the plugin jar and fails in four cases: a `.class` entry outside
  `party/maigo/visiondisplay/`; a `META-INF/services` file that names a class absent from the jar; a signature
  file left behind (`META-INF/*.SF`, `*.RSA`, `*.DSA`); the service file of the Paper backend missing
  ([architecture.md](architecture.md), "The wiring").

In `visiondisplay.shadow`, for the plugin jar:

```kotlin
tasks.shadowJar {
    archiveBaseName = "VisionDisplay"
    archiveClassifier = ""

    mergeServiceFiles()
    relocate("com.twelvemonkeys", "party.maigo.visiondisplay.libs.twelvemonkeys")
}

tasks.processResources {
    val version = project.version.toString()

    inputs.property("version", version)
    filesMatching("plugin.yml") { expand("version" to version) }
}

val verifyPluginJar = tasks.register("verifyPluginJar") {
    val jar = tasks.shadowJar.flatMap { it.archiveFile }
    inputs.file(jar)

    doLast {
        java.util.zip.ZipFile(jar.get().asFile).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toList()
            val leaked = names.filter { it.endsWith(".class") && !it.startsWith("party/maigo/visiondisplay/") }
            val signatures = names.filter { it.matches(Regex("META-INF/[^/]+\\.(SF|RSA|DSA)")) }

            check(leaked.isEmpty()) { "unrelocated classes in the plugin jar: ${leaked.take(10)}" }
            check(signatures.isEmpty()) { "signature files in the plugin jar: $signatures" }
            check(names.any { it.startsWith("META-INF/services/party.maigo.visiondisplay.") }) {
                "the service file of the Paper backend is missing"
            }
        }
    }
}

tasks.check {
    dependsOn(verifyPluginJar)
}
```

The snippet leaves out the fourth case, the service file that names a class absent from the jar.

## The publication of `api`

- `com.vanniktech.maven.publish` is applied to `api` alone. It builds the sources jar and the Javadoc jar, signs
  with a key held in memory, and uploads to the Central Portal. Its version is looked up at the sketch of the lot
  that adds it.
- No other module is published.
- The test fixtures of `api` hold `LayoutRules`, the architecture rules that every module shares ("The rules and
  what holds them" of [architecture.md](architecture.md)). They are never published:

```kotlin
val javaComponent = components["java"] as AdhocComponentWithVariants

javaComponent.withVariantsFromConfiguration(configurations["testFixturesApiElements"]) { skip() }
javaComponent.withVariantsFromConfiguration(configurations["testFixturesRuntimeElements"]) { skip() }
```

## The version of the project

- The version comes from the git tag and is never written in a file of the repository. The release workflow passes
  it to Gradle: `-Pversion=0.1.0` for the tag `v0.1.0`. Without it, a build is `0.0.0-SNAPSHOT`.
- The first release is `0.1.0`, delivered by lot 12. Versions follow semantic versioning: while the major version
  is 0, a minor version may break the API.
- Versions stay in `0.y.z` until the owner decides `1.0.0`. That decision belongs to the owner alone, once
  everything works and the owner has approved it. No agent proposes or prepares a `1.0`.

## The example plugin

`examples/` arrives at lot 12. It is a Gradle build of its own, with its own `settings.gradle.kts`: the root build
does not include it, and the seven modules stay seven. It declares `party.maigo.visiondisplay:api` as a third-party
plugin does, and `ci.yml` compiles it against the artifact of `api` that the same run builds. How that artifact
reaches the example build is settled at the sketch of lot 12.

## The forge and the mirror

`origin` is the owner's forge, `git.oh.rip/sylvain/vision-display`, branch `master`. It is mirrored to GitHub, where
the workflows of `.github/workflows/` run. The workflows are written for GitHub Actions only.

## Rules of the workflows

- Every `uses:` names the full commit SHA of a release, with the version in a comment. A tag can move, a SHA
  cannot.
- `permissions: {}` at the top of each workflow. Each job asks for what it needs: `contents: read` to build,
  `contents: write` for the one job that creates the GitHub release.
- The triggers are `push`, `pull_request` and `workflow_dispatch`. Never `pull_request_target`.
- No `${{ ... }}` expression inside a `run:` script. A tag name, a branch name, a commit message and a pull request
  title are text chosen by someone else: they reach a script through `env:` and are quoted there.
- The release notes are written to a file and passed as a file, never placed in a command line.
- The secrets exist in one job, the one that publishes to Maven Central. It runs in a GitHub environment with the
  owner as required reviewer, after the jobs that build and test, which have no secret. The signing key reaches
  Gradle in memory, never as a file.
- No secret is ever written in the repository, in a log or in a workflow file.
- The release builds what it publishes: no build cache (`--no-build-cache`), the cache of `setup-gradle` disabled,
  `persist-credentials: false` on the checkout.
- `.github/dependabot.yml` follows the actions and the Gradle catalog, weekly. The owner merges an update only once
  the lockfiles and the verification metadata are refreshed on its branch with the command of "Locking and
  verification": without them, strict locking fails the build.

Write:

```yaml
- uses: actions/checkout@<full commit SHA> # v<version>
  with:
    persist-credentials: false

- name: Check the shape of the tag
  env:
    TAG: ${{ github.ref_name }}
  run: |
    [[ "$TAG" =~ ^v[0-9]+\.[0-9]+\.[0-9]+(-[a-z]+\.[0-9]+)?$ ]]
```

Never:

```yaml
- uses: actions/checkout@v<major>

- name: Check the shape of the tag
  run: |
    [[ "${{ github.ref_name }}" =~ ^v[0-9]+ ]]
```

The second file follows a tag that can move, and pastes the name of the tag into the script: a tag named
`v0.1.0;<command>` would run that command.

## CI

`ci.yml` runs on every push to `master`, on every pull request, and on demand:

- `actions/setup-java` installs Temurin 21 and Temurin 25; `gradle/actions/setup-gradle` handles the cache and
  validates the wrapper;
- `./gradlew check`;
- from lot 12, the compilation of `examples/`;
- the plugin jar and the CLI jar, kept 14 days as artifacts; the test reports when a check fails;
- `contents: read`, a timeout, and a `concurrency` rule that cancels a superseded run of a pull request.

## Release

`release.yml` runs when a `v*` tag is pushed:

1. checks the shape of the tag against `^v[0-9]+\.[0-9]+\.[0-9]+(-[a-z]+\.[0-9]+)?$`, before any build;
2. takes the version from the tag;
3. runs every check of `ci.yml`;
4. builds the two jars, their SHA-256 sums and their build provenance attestation;
5. writes the release notes from the Conventional Commits since the previous tag: the breaking changes (`!`), then
   `feat` and `fix`;
6. creates the GitHub release with the jars, the sums and the Javadoc jar;
7. for a stable tag only: checks the presence of the four secrets and publishes `party.maigo.visiondisplay:api` to
   Maven Central (signed, with sources and Javadoc);
8. for a stable tag only: deploys the Javadoc of `api` to GitHub Pages.

| Tag | GitHub release | Maven Central | Javadoc on GitHub Pages |
|---|---|---|---|
| `v0.1.0` | yes | yes | yes |
| `v0.2.0-dev.3` | yes, marked pre-release | no | no |

- A stable tag has no suffix. A pre-release tag never needs the secrets: lot 1 rehearses the chain with one before
  the secrets exist.
- A version published to Maven Central can never be removed. A pre-release tag rehearses the chain without sending
  anything there.
- The release notes are written from the commits: a fix stacked on the commit it corrects would appear there as a
  change of its own. This is the reason of the fixup rule of [AGENTS.md](../../AGENTS.md), "Git".
- The secrets of the GitHub repository are `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD`, `SIGNING_KEY` and
  `SIGNING_PASSWORD`.
- The Javadoc goes online in a job of its own, `javadoc`, which needs no secret: it runs `./gradlew :api:javadoc`,
  uploads `api/build/docs/javadoc` with `actions/upload-pages-artifact` and publishes it with
  `actions/deploy-pages`. Its permissions are `pages: write` and `id-token: write`, and its environment is
  `github-pages`. No other job holds these permissions.
- The site shows the Javadoc of the latest stable version alone: a pre-release tag never deploys, so that the pages
  online always describe an artifact that is on Maven Central.
- GitHub Pages is served from the GitHub mirror. The owner enables it once in the settings of that repository, with
  "GitHub Actions" as the source; until then the `javadoc` job fails and the rest of the release is unaffected.

### Release checklist

Every step that creates a tag, approves a job or changes a secret is the owner's.

1. `ci.yml` passes on the commit of `master` that the tag will name.
2. The in-game checks of a release are done ([tests.md](tests.md), "In-game checks").
3. A pre-release tag on that commit produces a GitHub release with the two jars, their sums and their attestation.
4. The four secrets exist in the GitHub environment of the job that publishes, and GitHub Pages is enabled on the
   GitHub repository with "GitHub Actions" as its source.
5. The owner creates and pushes the stable tag, then approves the job that publishes.
6. The artifact is on Maven Central, the Javadoc is online, and the GitHub release has the two jars.
7. One commit sets `api-baseline` to the released version and refreshes the lockfiles.

## Hooks

Git runs the hooks through `pre-commit`. Lot 1 writes `.pre-commit-config.yaml`, at the root.

- `pre-commit install`, without an option, installs the `pre-commit` hook type alone: neither the check of the
  message nor the check at the push would run. The command that installs the three types is
  `pre-commit install --hook-type pre-commit --hook-type commit-msg --hook-type pre-push`.
- `.pre-commit-config.yaml` sets `default_install_hook_types: [pre-commit, commit-msg, pre-push]`, so that one
  `pre-commit install` per clone installs the three.

| Hook type | Runs |
|---|---|
| commit-msg | the Conventional Commits check, which accepts the `fixup!` subjects that `git commit --fixup` writes |
| pre-commit | `./gradlew spotlessCheck`; the end-of-file and trailing-whitespace fixers; the search for first- and second-person pronouns in `docs/` and `AGENTS.md` ([writing.md](writing.md)) |
| pre-push | `./gradlew check`, on the whole repository |

- The search for pronouns uses `grep`: the hooks need no tool beyond `pre-commit`, git and the JDK.
- Nobody runs a hook by hand (`pre-commit run`). The pre-push hook runs `./gradlew check` on the whole repository,
  and the fixers modify files outside the change.
- Nobody skips or redirects a hook: no `--no-verify`, no `git commit -n`, no `SKIP=`, no `core.hooksPath`. What a
  hook refuses is a finding to fix.
- Under Claude Code, the guard `.claude/hooks/guard-bash.sh` refuses a hook run by hand and a way around the
  hooks. The guard needs `jq` and refuses every command when `jq` is missing ("The hooks and the guard" of
  [workflow.md](workflow.md)).
- A fixer that modifies a file refuses the commit. The modified file is staged and the commit is made again.
- The hooks do not run in CI: `ci.yml` runs `./gradlew check`.

## What an agent never does

- Never create or push a tag, never publish, never change a secret: these are the owner's actions.
- Never edit a workflow, a lint list, a lockfile or the verification metadata to make a failing check pass.
- Never add `[skip ci]` to a commit that changes files ([AGENTS.md](../../AGENTS.md), "Git").

## What holds these rules

| Rule | Held by |
|---|---|
| no repository declared in a module | Gradle, through `FAIL_ON_PROJECT_REPOS` |
| every configuration is locked | Gradle, through `LockMode.STRICT` |
| no artifact changes under an unchanged version | Gradle, through `gradle/verification-metadata.xml` |
| a class file targets Java 21 | the compiler, through `--release 21` |
| the code runs on Java 21 and on Java 25 | `test` and `testOnJava21`, in `check` |
| no warning, no call to a deprecated method | the compiler, through `-Xlint:all -Werror` |
| the checks of the list | Error Prone |
| nullness | NullAway |
| the format and the licence header | `spotlessCheck`, at the pre-commit hook and in `check` |
| a benchmark compiles | `compileJmhJava`, in `check` |
| the Javadoc of `api` is complete, and its examples compile | `:api:javadoc` and the compilation of the snippets, in `check` |
| no break of a published API goes unseen | `japicmp`, in `check`, from the first release |
| no unrelocated class, no orphan service file, no signature file in the plugin jar | `verifyPluginJar`, in `check` |
| the shape of a commit message | the commit-msg hook |
| the whole build passes before a push | the pre-push hook |
| no first- or second-person pronoun in `docs/` and `AGENTS.md` | the pre-commit hook |
| the shape of a tag | the first step of `release.yml` |
| no hook run by hand (`pre-commit run`) | under Claude Code, the guard `.claude/hooks/guard-bash.sh`; review for the other agents |
| no version outside the catalog, no dynamic version, no qualifier | review |
| a version looked up during the sketch, never from memory | review of the spec by the owner |
| no logic in the build file of a module, no `allprojects {}`, no `subprojects {}` | review |
| an exclusion written once, in the convention plugin, with its reason | review |
| the scopes of the dependencies | review, against the table of [architecture.md](architecture.md) |
| an action pinned by SHA, no expression in a `run:`, the secrets in one job, minimal `permissions` | review |
| no `--no-verify`, no `git commit -n`, no `SKIP=`, no `core.hooksPath` | under Claude Code, the guard `.claude/hooks/guard-bash.sh`; review for the other agents |
| a lockfile changes only with the catalog | review |

## To confirm

These points are not verified. Each one names the lot that settles it.

- The Gradle names of the snippets of this page (`lockMode`, `isCanBeResolved`,
  `notCompatibleWithConfigurationCache`, `javaLauncher`, `options.errorprone`, `withVariantsFromConfiguration`):
  lot 1, at the first build.
- Whether one invocation accepts `--write-locks` and `--write-verification-metadata sha256` together, and whether
  it also writes the lock state of `build-logic` and of the classpath of the build scripts, or whether
  `build-logic` needs a run of its own: lot 1.
- Whether Gradle resolves a pinned timestamped snapshot, and how dependency verification treats it: lot 1.
- The coordinates and the timestamp of the Spigot API and of the Paper API of the oldest version of the range, the
  URL of each repository, and the groups of their transitive dependencies that the filters must let through
  (`net.md-5`, `com.mojang`): lot 1.
- The artifact of Netty that holds `Channel`, and the version that the oldest server of the range ships: lot 1.
- The lints that JDK 25 adds to `-Xlint:all` (`dangling-doc-comments`), and the `classfile` warnings on the jars of
  the server APIs: lot 1, at the first build.
- The names and the default severity of the Error Prone checks of this page, the names of the NullAway options, and
  whether `UnusedVariable` accepts a pattern variable named `ignored`: lot 1, on the versions of the catalog.
- Whether the configuration cache and the reproducible archives are defaults of the Gradle version of the catalog:
  lot 1.
- Whether a root project and a module of the same name conflict in the Gradle version of the catalog: lot 1.
- The registration of `testOnJava21` beside the JVM Test Suite plugin, the name of the JUnit parameter of the
  default timeout (`junit.jupiter.execution.timeout.default`), and the name of the ArchUnit module for the JUnit
  major in use: lot 1.
- `me.champeau.jmh` under the configuration cache, the wiring of `jmh.includes`, and the name of the task that
  compiles the sources JMH generates: the first lot that has a benchmark.
- `--snippet-path` passed through `addStringOption` with its leading dash: lot 2.
- japicmp: the names `annotationExcludes` and `failOnSourceIncompatibility`, the resolution of the previous release
  of the same coordinates, and the configuration cache: lot 2 for the names, lot 12 for the first comparison.
- Shadow: the rewriting of class names in a merged service file, the `duplicatesStrategy` that
  `mergeServiceFiles()` needs, and what `enableAutoRelocation` does to a project dependency: lot 5.
- `com.vanniktech.maven.publish`: the Gradle properties it reads for the four secrets, and the signing in memory:
  the lot that adds it.
- GitHub: its recommendation on SHA pinning and on `env:`, the permissions that the attestation and the deployment
  to GitHub Pages require, and whether Dependabot updates a `gradle.lockfile`: lot 1.
- `pre-commit`: `default_install_hook_types` in the installed version, and a Conventional Commits hook that accepts
  `fixup!`: lot 1.
