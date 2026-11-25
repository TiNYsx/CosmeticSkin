plugins {
    java
}

group = "dev.tinysx"
version = "0.4.11"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    // Compiled against the 1.21.11 API (no server internals are used), runs on 1.21 - 26.3.
    // Nothing else is shaded: the JDBC/Hikari dependencies went away with the wardrobe storage.
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

tasks {
    compileJava {
        options.release.set(21)
        options.encoding = "UTF-8"
    }
    processResources {
        val v = project.version.toString()
        inputs.property("version", v)
        filesMatching("plugin.yml") { expand("version" to v) }
    }
}
