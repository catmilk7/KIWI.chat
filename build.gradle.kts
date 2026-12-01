plugins {
    java
    application
    id("org.openjfx.javafxplugin") version "0.1.0"
}

group = "com.vgu"
version = "ALPHA"

repositories {
    mavenCentral()
}

javafx {
    version = "25.0.5"
    modules = listOf("javafx.controls", "javafx.graphics", "javafx.fxml")
}

application {
    mainClass.set("com.vgu.client.Main")
    // A chat app needs little memory; without a limit Java may take a quarter of the computer's.
    applicationDefaultJvmArgs = listOf("-Xmx512m")
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:6.0.0"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    implementation("org.kordamp.ikonli:ikonli-javafx:12.4.0")
    implementation("org.kordamp.ikonli:ikonli-fontawesome5-pack:12.4.0")
    implementation("io.github.mkpaz:atlantafx-base:2.1.0")
    implementation("io.github.willena:sqlite-jdbc:3.51.3.0")
    implementation("com.google.code.gson:gson:2.10.1")

}

tasks.test {
    useJUnitPlatform()
}

// Packaging: `./gradlew packageApp` builds a self-contained app for the OS it runs on (Windows or Linux).
// jpackage and the JavaFX libraries are platform specific, so one OS cannot build for the other.
val appName = "KIWI.chat"
val appVersion = "1.0.0" // jpackage only accepts a numeric version
val os = org.gradle.internal.os.OperatingSystem.current()
val imageRoot = layout.buildDirectory.dir("jpackage")

val jpackageImage = tasks.register<Exec>("jpackageImage") {
    description = "Builds the app folder (launcher + Java runtime) with jpackage."
    dependsOn(tasks.installDist)

    val windows = os.isWindows
    val supported = os.isWindows || os.isLinux
    val jpackage = File(System.getProperty("java.home"), if (windows) "bin/jpackage.exe" else "bin/jpackage")
    val libs = layout.buildDirectory.dir("install/${project.name}/lib")
    val icon = layout.projectDirectory.file(
        if (windows) "packaging/icon.ico" else "src/main/resources/com/vgu/client/ui/assets/icon/icon.png"
    )
    val image = imageRoot.map { it.dir(appName) }
    val mainJar = tasks.jar.flatMap { it.archiveFileName }

    inputs.dir(libs)
    inputs.file(icon)
    outputs.dir(image)

    executable = jpackage.absolutePath
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "--type", "app-image",
            "--name", appName,
            "--app-version", appVersion,
            "--input", libs.get().asFile.absolutePath,
            "--main-jar", mainJar.get(),
            "--main-class", "com.vgu.client.Launcher",
            "--icon", icon.asFile.absolutePath,
            // jdk.crypto.ec is needed for HTTPS and is not detected automatically
            "--add-modules", "java.desktop,java.logging,java.naming,java.net.http,java.scripting,java.sql,java.xml,jdk.crypto.ec,jdk.unsupported",
            "--java-options", "-Xmx512m",
            "--dest", image.get().asFile.parentFile.absolutePath
        )
    })

    doFirst {
        if (!supported) throw GradleException("Packaging is supported on Windows and Linux only.")
        if (!jpackage.exists()) throw GradleException("jpackage not found at $jpackage. Run Gradle with a full JDK.")
        image.get().asFile.deleteRecursively() // jpackage refuses to overwrite
    }
}

// Windows gets a .zip; Linux gets a .tar.gz, which keeps the executable permissions.
val packageApp: TaskProvider<out AbstractArchiveTask> =
    if (os.isWindows) {
        tasks.register<Zip>("packageApp")
    } else {
        tasks.register<Tar>("packageApp") {
            compression = Compression.GZIP
            useFileSystemPermissions()
        }
    }

packageApp.configure {
    group = "distribution"
    description = "Packages KIWI.chat for this operating system into build/dist."
    dependsOn(jpackageImage)
    from(imageRoot)
    destinationDirectory.set(layout.buildDirectory.dir("dist"))
    val platform = if (os.isWindows) "windows" else "linux"
    val extension = if (os.isWindows) "zip" else "tar.gz"
    archiveFileName.set("$appName-$appVersion-$platform-${System.getProperty("os.arch")}.$extension")
}