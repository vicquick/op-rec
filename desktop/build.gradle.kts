import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")
    implementation("org.xerial:sqlite-jdbc:3.46.1.3")
    implementation("org.json:json:20240303")
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    // settings and takes go to a throwaway home, never to the real one
    val home = layout.buildDirectory.dir("test-home").get().asFile
    systemProperty("user.home", home.absolutePath)
    doFirst { home.deleteRecursively(); home.mkdirs() }
}

compose.desktop {
    application {
        mainClass = "com.oprec.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.AppImage)
            packageName = "op-rec"
            packageVersion = "0.2.2"
            description = "USB audio recorder and mastering app for the OP-XY"
            // jlink's automatic module detection misses java.sql (sqlite-jdbc loads its
            // driver via Class.forName, which jdeps' static analysis doesn't see) — the
            // packaged .deb crashed at startup with NoClassDefFoundError: java/sql/Connection
            // until this was added explicitly. java.naming is sqlite-jdbc's own transitive
            // need (JNDI lookups in some driver code paths).
            modules("java.sql", "java.naming")
            linux {
                // same artwork as the APK launcher (app/src/main/res/mipmap-xxxhdpi/
                // ic_launcher.png, upscaled 192->512 with Lanczos — an exact crop match,
                // not a re-composite of the raw adaptive-icon layers, which frames
                // differently). Feeds both the .desktop entry's Icon= and the hicolor
                // theme install.
                iconFile.set(project.file("src/main/resources/icon.png"))
            }
        }
    }
}
