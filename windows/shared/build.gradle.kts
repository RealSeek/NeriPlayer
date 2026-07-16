plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                // Coroutines
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")

                // Serialization
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-protobuf:1.7.3")

                // Network
                api("io.ktor:ktor-client-core:3.0.1")
                implementation("io.ktor:ktor-client-content-negotiation:3.0.1")
                implementation("io.ktor:ktor-serialization-kotlinx-json:3.0.1")

                // DateTime
                implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.6.1")
            }
        }

        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }

        val jvmMain by getting {
            dependencies {
                implementation("io.ktor:ktor-client-okhttp:3.0.1")
                implementation("com.squareup.okhttp3:okhttp:4.12.0")
                implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.0")
            }
        }

        val jvmTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation("io.ktor:ktor-client-mock:3.0.1")
            }
        }
    }
}

// 运行网易云 API 真实测试：./gradlew :shared:runNeteaseApiTest
tasks.register<JavaExec>("runNeteaseApiTest") {
    group = "verification"
    description = "运行网易云 API 真实网络测试"
    val jvmMain = kotlin.jvm().compilations.getByName("main")
    classpath = jvmMain.output.allOutputs + jvmMain.configurations.runtimeDependencyConfiguration!!.let { files(it) }
    mainClass.set("api.netease.NeteaseApiTestKt")
}

tasks.register<JavaExec>("runNeteaseAuthenticatedSmoke") {
    group = "verification"
    description = "使用环境变量中的 MUSIC_U 运行网易云真实认证冒烟测试"
    val jvmMain = kotlin.jvm().compilations.getByName("main")
    classpath = jvmMain.output.allOutputs + jvmMain.configurations.runtimeDependencyConfiguration!!.let { files(it) }
    mainClass.set("api.netease.NeteaseAuthenticatedSmokeKt")
}

tasks.register<JavaExec>("runNeteaseCatalogSmoke") {
    group = "verification"
    description = "运行网易云推荐、排行榜和歌单详情真实网络冒烟测试"
    val jvmMain = kotlin.jvm().compilations.getByName("main")
    classpath = jvmMain.output.allOutputs + jvmMain.configurations.runtimeDependencyConfiguration!!.let { files(it) }
    mainClass.set("api.netease.NeteaseCatalogSmokeKt")
}

tasks.register<JavaExec>("runNeteaseQrSmoke") {
    group = "verification"
    description = "运行网易云二维码创建和轮询真实冒烟测试"
    val jvmMain = kotlin.jvm().compilations.getByName("main")
    classpath = jvmMain.output.allOutputs + jvmMain.configurations.runtimeDependencyConfiguration!!.let { files(it) }
    mainClass.set("api.netease.NeteaseQrSmokeKt")
}

tasks.register<JavaExec>("runBiliSmoke") {
    group = "verification"
    description = "运行 Bilibili 匿名搜索和音频 URL 解析冒烟测试"
    val jvmMain = kotlin.jvm().compilations.getByName("main")
    classpath = jvmMain.output.allOutputs + jvmMain.configurations.runtimeDependencyConfiguration!!.let { files(it) }
    mainClass.set("api.bili.BiliSmokeKt")
}

tasks.register<JavaExec>("runBiliQrSmoke") {
    group = "verification"
    description = "运行 Bilibili 二维码创建和轮询真实冒烟测试"
    val jvmMain = kotlin.jvm().compilations.getByName("main")
    classpath = jvmMain.output.allOutputs + jvmMain.configurations.runtimeDependencyConfiguration!!.let { files(it) }
    mainClass.set("api.bili.BiliQrSmokeKt")
}

tasks.register<JavaExec>("runYouTubeSmoke") {
    group = "verification"
    description = "运行 YouTube 匿名搜索和音频 URL 解析冒烟测试"
    val jvmMain = kotlin.jvm().compilations.getByName("main")
    classpath = jvmMain.output.allOutputs + jvmMain.configurations.runtimeDependencyConfiguration!!.let { files(it) }
    mainClass.set("api.youtube.YouTubeSmokeKt")
}

tasks.register<JavaExec>("runYouTubeSearchSmoke") {
    group = "verification"
    description = "运行 YouTube Music baby 真实搜索冒烟测试"
    val jvmMain = kotlin.jvm().compilations.getByName("main")
    classpath = jvmMain.output.allOutputs + jvmMain.configurations.runtimeDependencyConfiguration!!.let { files(it) }
    mainClass.set("api.youtube.YouTubeSmokeKt")
    args("search-only")
}

tasks.register<JavaExec>("runListenTogetherSmoke") {
    group = "verification"
    description = "运行一起听创建房间、WebSocket 和听众控制真实冒烟测试"
    val jvmMain = kotlin.jvm().compilations.getByName("main")
    classpath = jvmMain.output.allOutputs + jvmMain.configurations.runtimeDependencyConfiguration!!.let { files(it) }
    mainClass.set("listentogether.ListenTogetherSmokeKt")
}
