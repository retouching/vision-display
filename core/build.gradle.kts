plugins {
    id("visiondisplay.java")
    id("visiondisplay.fixtures")
    id("visiondisplay.jmh")
}

dependencies {
    api(project(":api"))
    implementation(libs.zstd.java) {
        // The Clojars POM declares clojure as a transitive dependency, though zstd-java is pure Java.
        exclude(group = "org.clojure", module = "clojure")
    }

    testImplementation(testFixtures(project(":api")))
}
