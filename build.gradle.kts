plugins {
    id("java-library")
    id("com.gradleup.shadow") version "9.2.2"
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://jitpack.io")
    maven("https://repo.opencollab.dev/main/")
}

dependencies {
    compileOnly("com.velocitypowered:velocity-api:3.5.0-SNAPSHOT")
    compileOnly("net.luckperms:api:5.4")
    compileOnly("com.github.networkminesky.mainframe:mainframe-api:578767c23e")
    compileOnly("org.geysermc.geyser:api:2.11.2-SNAPSHOT")

    implementation("net.dv8tion:JDA:6.5.0")
    implementation("com.zaxxer:HikariCP:6.2.1")
    implementation("org.mariadb.jdbc:mariadb-java-client:3.5.3")
    compileOnly("org.mongodb:mongodb-driver-sync:5.3.1")

    testImplementation("org.junit.jupiter:junit-jupiter:5.12.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("com.velocitypowered:velocity-api:3.5.0-SNAPSHOT")
    testImplementation("com.github.networkminesky.mainframe:mainframe-api:578767c23e")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

tasks {
    processResources {
        val props = mapOf("version" to version)
        filesMatching("velocity-plugin.json") {
            expand(props)
        }
    }

    jar {
        archiveClassifier.set("thin")
    }

    shadowJar {
        archiveBaseName.set("MineSkyProxy")
        archiveClassifier.set("")
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
        mergeServiceFiles()
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")

        relocate("com.zaxxer.hikari", "net.mineskyproxy.libs.hikari")
        relocate("org.mariadb", "net.mineskyproxy.libs.mariadb")
        relocate("com.fasterxml.jackson", "net.mineskyproxy.libs.jackson")
        relocate("org.apache.commons", "net.mineskyproxy.libs.commons")
        relocate("gnu.trove", "net.mineskyproxy.libs.trove")
        relocate("okhttp3", "net.mineskyproxy.libs.okhttp3")
        relocate("okio", "net.mineskyproxy.libs.okio")
        relocate("kotlin", "net.mineskyproxy.libs.kotlin")
        relocate("org.jetbrains", "net.mineskyproxy.libs.jetbrains")
        relocate("com.neovisionaries", "net.mineskyproxy.libs.neovisionaries")
    }

    test {
        useJUnitPlatform()
    }

    named("build") {
        dependsOn(shadowJar)
    }
}