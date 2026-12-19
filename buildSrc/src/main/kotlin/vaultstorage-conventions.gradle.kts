import net.ltgt.gradle.errorprone.CheckSeverity
import net.ltgt.gradle.errorprone.errorprone

plugins {
    java
    checkstyle
    jacoco
    id("net.ltgt.errorprone")
}

// Precompiled script plugins cannot use the generated `libs` accessors.
val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

group = "com.minecraftcitiesnetwork"
version = providers.gradleProperty("version").get()

val targetJavaVersion = libs.findVersion("java").get().requiredVersion.toInt()

java.toolchain.languageVersion.set(JavaLanguageVersion.of(targetJavaVersion))

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") { name = "papermc" }
    maven("https://repo.codemc.io/repository/maven-public/") { name = "codemc" }
    maven("https://maven.enginehub.org/repo/") { name = "enginehub" }
    maven("https://repo.opencollab.dev/main/") { name = "opencollab" }
    maven("https://repo.minebench.de/") { name = "minebench" }
    maven("https://maven.democracycraft.net/releases") { name = "democracycraft" }
    maven("https://maven.minecraftcitiesnetwork.com/releases") { name = "mccities-releases" }
    maven("https://maven.minecraftcitiesnetwork.com/snapshots") { name = "mccities-snapshots" }
    // Treasury's API, for the shop registry. Filtered, so nothing else resolves from it.
    maven("https://repo.paradaux.io/releases") {
        name = "paradaux-releases"
        content { includeGroup("io.paradaux") }
    }
    // GriefPrevention is published only here. Filtered, so nothing else resolves from it.
    maven("https://jitpack.io") {
        name = "jitpack"
        content { includeGroup("com.github.TechFortress") }
    }
}

dependencies {
    compileOnly(libs.findLibrary("annotations").get())
    testCompileOnly(libs.findLibrary("annotations").get())
    errorprone(libs.findLibrary("errorprone-core").get())
    errorprone(libs.findLibrary("nullaway").get())
    testImplementation(platform(libs.findLibrary("junit-bom").get()))
    testImplementation(libs.findLibrary("junit-jupiter").get())
    testRuntimeOnly(libs.findLibrary("junit-platform-launcher").get())
}

checkstyle {
    toolVersion = libs.findVersion("checkstyle").get().requiredVersion
    configDirectory.set(rootProject.layout.projectDirectory.dir("config/checkstyle"))
}

jacoco {
    toolVersion = libs.findVersion("jacoco").get().requiredVersion
}

tasks {
    withType<JacocoReport>().configureEach {
        reports.xml.required.set(true)
    }

    test {
        useJUnitPlatform()
        // Every test run leaves a coverage report in build/reports/jacoco. It only reports: no
        // threshold fails the build, because most server-bound code is covered by the live specs.
        finalizedBy("jacocoTestReport")
        // A Gradle test JVM inherits no shell environment, so Testcontainers needs the socket named.
        val dockerSocket = listOf(
            File(System.getProperty("user.home"), ".docker/run/docker.sock"),
            File(System.getProperty("user.home"), ".colima/default/docker.sock"),
            File("/var/run/docker.sock"),
        ).firstOrNull { it.exists() }
        if (System.getenv("DOCKER_HOST") == null && dockerSocket != null) {
            environment("DOCKER_HOST", "unix://${dockerSocket.absolutePath}")
            environment("TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE", dockerSocket.absolutePath)
        }
        // Docker Engine 29 rejects API versions below 1.44.
        if (System.getenv("DOCKER_API_VERSION") == null) {
            environment("DOCKER_API_VERSION", "1.44")
            systemProperty("api.version", "1.44")
        }
    }

    withType(JavaCompile::class) {
        options.release.set(targetJavaVersion)
        options.encoding = "UTF-8"
        options.isFork = true
        options.isDeprecation = true
        // The only Error Prone check that runs is NullAway: a value that may be null is not
        // passed, returned or dereferenced where @Nullable does not say so. Main code only.
        options.errorprone {
            disableAllChecks.set(true)
            enabled.set(name == "compileJava")
            check("NullAway", CheckSeverity.ERROR)
            option("NullAway:AnnotatedPackages", "com.minecraftcitiesnetwork.vaultstorage")
        }
    }
}
