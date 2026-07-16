plugins {
    kotlin("multiplatform") version "2.1.20-RC2" apply false
    kotlin("plugin.serialization") version "2.1.20-RC2" apply false
    id("org.jetbrains.compose") version "1.7.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.20-RC2" apply false
}

allprojects {
    group = "moe.ouom.neriplayer"
    version = "1.0.0-SNAPSHOT"
}
