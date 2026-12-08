plugins {
    `kotlin-dsl`
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencyLocking {
    lockAllConfigurations()
    lockMode = LockMode.STRICT
}

buildscript.configurations.configureEach {
    resolutionStrategy.activateDependencyLocking()
}

dependencies {
    implementation(libs.plugin.spotless)
    implementation(libs.plugin.errorprone)
    implementation(libs.plugin.shadow)
    implementation(libs.plugin.maven.publish)
    implementation(libs.plugin.japicmp)
    implementation(libs.plugin.jmh)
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
