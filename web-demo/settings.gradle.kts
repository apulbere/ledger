dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}

// Not part of the root build: it needs GraalVM, so it is built in its own container.
rootProject.name = "web-demo"
