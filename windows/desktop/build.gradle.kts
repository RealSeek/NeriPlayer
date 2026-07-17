import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.bundling.Zip
import java.net.URI
import java.security.MessageDigest
import java.util.jar.JarFile
import java.util.zip.ZipFile

val vlcVersion = "3.0.21"
val vlcArchiveName = "vlc-$vlcVersion-win64.zip"
val vlcDownloadUrl = "https://mirrors.ustc.edu.cn/videolan-ftp/vlc/$vlcVersion/win64/$vlcArchiveName"
val vlcSha256 = "a0b7ec02b50adf6417eed014fb8df50af39690505a4225b85b3dc2ed17d14843"
val vlcArchive = layout.buildDirectory.file("downloads/$vlcArchiveName")
val vlcResourcesRoot = layout.buildDirectory.dir("vlc-app-resources")
val projectLicense = rootProject.file("LICENSE")
val thirdPartyNotices = rootProject.file("THIRD_PARTY_NOTICES.md")
val portableDirectory = layout.buildDirectory.dir("compose/binaries/main/portable")
val portableArchive = portableDirectory.map { it.file("NeriPlayer-1.0.0-portable.zip") }

val prepareVlcRuntime by tasks.registering {
    group = "distribution"
    description = "下载、校验并准备 Windows x64 libVLC 运行时"
    inputs.property("vlcVersion", vlcVersion)
    inputs.property("vlcSha256", vlcSha256)
    inputs.files(projectLicense, thirdPartyNotices)
    outputs.dir(vlcResourcesRoot)

    doLast {
        val archiveFile = vlcArchive.get().asFile
        archiveFile.parentFile.mkdirs()

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        if (!archiveFile.exists() || sha256(archiveFile) != vlcSha256) {
            archiveFile.delete()
            logger.lifecycle("正在从 VideoLAN 下载 VLC $vlcVersion Windows x64 运行时……")
            val connection = URI(vlcDownloadUrl).toURL().openConnection().apply {
                setRequestProperty("User-Agent", "NeriPlayer-Windows-Build/1.0")
                connectTimeout = 30_000
                readTimeout = 60_000
            }
            connection.getInputStream().use { input ->
                archiveFile.outputStream().buffered().use(input::copyTo)
            }
        }

        val actualSha256 = sha256(archiveFile)
        check(actualSha256 == vlcSha256) {
            "VLC 压缩包校验失败：期望 $vlcSha256，实际 $actualSha256"
        }

        val outputDirectory = vlcResourcesRoot.get().dir("windows/libvlc").asFile
        delete(outputDirectory)
        copy {
            from(zipTree(archiveFile)) {
                include("vlc-$vlcVersion/**")
                eachFile {
                    path = path.removePrefix("vlc-$vlcVersion/")
                }
                includeEmptyDirs = false
            }
            into(outputDirectory)
        }

        val licenseDirectory = vlcResourcesRoot.get().dir("windows/licenses").asFile
        delete(licenseDirectory)
        copy {
            from(projectLicense, thirdPartyNotices)
            into(licenseDirectory)
        }
    }
}

plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
        }
    }

    sourceSets {
        val jvmMain by getting {
            resources.srcDir(projectDir)
            resources.include("icon.svg")
            dependencies {
                implementation(project(":shared"))
                implementation(compose.desktop.currentOs)
                implementation(compose.material3)
                implementation(compose.materialIconsExtended)

                // 动态取色（Material You 色板生成，与 Android 版 NeriTheme 一致）
                implementation("com.materialkolor:material-kolor:2.1.1")

                // libVLC for audio playback
                implementation("uk.co.caprica:vlcj:4.8.3")
                implementation("net.java.dev.jna:jna-platform-jpms:5.14.0")
                implementation("com.google.zxing:core:3.5.3")
                // 显式声明，确保 Compose Desktop 安装包包含 YouTube 解析运行时。
                implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.0")
                implementation("com.squareup.okhttp3:okhttp:4.12.0")

                // Coroutines
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
            }
        }

        val jvmTest by getting {
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}

val portableZip by tasks.registering(Zip::class) {
    group = "distribution"
    description = "将 Windows 应用镜像封装为绿色便携版 ZIP"
    dependsOn("createDistributable")
    destinationDirectory.set(portableDirectory)
    archiveFileName.set("NeriPlayer-1.0.0-portable.zip")
    from(layout.buildDirectory.dir("compose/binaries/main/app/NeriPlayer")) {
        into("NeriPlayer")
    }
}

val verifyPortableDistribution by tasks.registering {
    group = "verification"
    description = "校验绿色便携版 ZIP 的 EXE 与运行时"
    dependsOn(portableZip)
    doLast {
        val archive = portableArchive.get().asFile
        check(archive.isFile && archive.length() > 1_000_000L) { "绿色便携版 ZIP 缺失或大小异常" }
        ZipFile(archive).use { zip ->
            check(zip.getEntry("NeriPlayer/NeriPlayer.exe") != null) { "绿色便携版缺少 NeriPlayer.exe" }
            check(zip.getEntry("NeriPlayer/app/resources/libvlc/libvlc.dll") != null) { "绿色便携版缺少 libVLC" }
        }
    }
}

val verifyWindowsDistribution by tasks.registering {
    group = "verification"
    description = "校验 Windows 应用镜像中的在线解析器、VLC 与许可证文件"
    dependsOn("createDistributable", verifyPortableDistribution)

    doLast {
        val appImage = layout.buildDirectory.dir("compose/binaries/main/app/NeriPlayer").get().asFile
        check(appImage.resolve("NeriPlayer.exe").isFile) { "Windows 应用镜像缺少 NeriPlayer.exe" }
        val runtimeRelease = appImage.resolve("runtime/release")
        check(runtimeRelease.isFile && "java.net.http" in runtimeRelease.readText()) {
            "Windows Java 运行时缺少 java.net.http 模块"
        }
        check(appImage.resolve("app/resources/libvlc/libvlc.dll").isFile) { "Windows 应用镜像缺少 libVLC" }
        check(appImage.resolve("app/resources/licenses/LICENSE").isFile) { "Windows 应用镜像缺少项目 LICENSE" }
        check(appImage.resolve("app/resources/licenses/THIRD_PARTY_NOTICES.md").isFile) {
            "Windows 应用镜像缺少第三方许可证说明"
        }
        check(appImage.walkTopDown().any { file ->
            file.isFile && file.name.contains("NewPipeExtractor", ignoreCase = true)
        }) { "Windows 应用镜像缺少 NewPipe Extractor 运行时" }
        val applicationJars = appImage.resolve("app").walkTopDown()
            .filter { it.isFile && it.extension.equals("jar", ignoreCase = true) }
            .toList()
        check(applicationJars.any { jar ->
            runCatching {
                JarFile(jar).use { archive ->
                    archive.getEntry("listentogether/ListenTogetherSessionManager.class") != null
                }
            }.getOrDefault(false)
        }) { "Windows 应用镜像缺少一起听协议与会话运行时" }
        check(applicationJars.any { jar ->
            runCatching {
                JarFile(jar).use { archive ->
                    archive.getEntry("listentogether/DesktopListenTogetherController.class") != null
                }
            }.getOrDefault(false)
        }) { "Windows 应用镜像缺少一起听播放器同步控制器" }
        check(applicationJars.any { jar ->
            runCatching { JarFile(jar).use { archive -> archive.getEntry("icon.svg") != null } }
                .getOrDefault(false)
        }) { "Windows 应用镜像缺少原版运行时图标" }
        check(applicationJars.any { jar ->
            runCatching {
                JarFile(jar).use { archive -> archive.getEntry("api/youtube/YouTubeAuthBundle.class") != null }
            }.getOrDefault(false)
        }) { "Windows 应用镜像缺少 YouTube 结构化鉴权模型" }
        check(applicationJars.any { jar ->
            runCatching {
                JarFile(jar).use { archive ->
                    archive.getEntry("api/youtube/YouTubeMusicSearchClient.class") != null &&
                        archive.getEntry("api/youtube/YouTubeProxySelector.class") != null
                }
            }.getOrDefault(false)
        }) { "Windows 应用镜像缺少 YouTube Music 搜索或代理运行时" }
        check(applicationJars.any { jar ->
            runCatching {
                JarFile(jar).use { archive -> archive.getEntry("auth/YouTubeBrowserLogin.class") != null }
            }.getOrDefault(false)
        }) { "Windows 应用镜像缺少 YouTube Chrome 登录收集器" }
    }
}

tasks.matching { it.name == "packageMsi" || it.name == "packageExe" }.configureEach {
    finalizedBy(verifyWindowsDistribution)
}

tasks.matching { it.name == "prepareAppResources" }.configureEach {
    dependsOn(prepareVlcRuntime)
}

tasks.named<Test>("jvmTest") {
    dependsOn(prepareVlcRuntime)
    systemProperty(
        "compose.application.resources.dir",
        vlcResourcesRoot.get().dir("windows").asFile.absolutePath
    )
}

tasks.register<JavaExec>("runYouTubeChromeLoginSmoke") {
    group = "verification"
    description = "运行 YouTube Chrome 页面 target 与 Cookie 调试链路真实冒烟测试"
    val jvmMain = kotlin.jvm().compilations.getByName("main")
    classpath = jvmMain.output.allOutputs + jvmMain.configurations.runtimeDependencyConfiguration!!.let { files(it) }
    mainClass.set("auth.YouTubeChromeLoginSmokeKt")
}

tasks.register<JavaExec>("runOnlineCatalogSmoke") {
    group = "verification"
    description = "使用本机保存凭据验证 Bilibili 与 YouTube Music 远端歌单"
    val jvmMain = kotlin.jvm().compilations.getByName("main")
    classpath = jvmMain.output.allOutputs + jvmMain.configurations.runtimeDependencyConfiguration!!.let { files(it) }
    mainClass.set("smoke.OnlineCatalogSmokeKt")
}

compose.desktop {
    application {
        mainClass = "moe.ouom.neriplayer.desktop.MainKt"
        dependsOn(prepareVlcRuntime.get())

        nativeDistributions {
            appResourcesRootDir.set(vlcResourcesRoot)
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            modules("java.net.http")
            packageName = "NeriPlayer"
            packageVersion = "1.0.0"
            description = "NeriPlayer - Multi-source Music Player for Windows"
            vendor = "ouom.moe"
            fileAssociation("audio/mpeg", "mp3", "MP3 音频")
            fileAssociation("audio/flac", "flac", "FLAC 音频")
            fileAssociation("audio/wav", "wav", "WAV 音频")
            fileAssociation("audio/mp4", "m4a", "M4A 音频")
            fileAssociation("audio/aac", "aac", "AAC 音频")
            fileAssociation("audio/ogg", "ogg", "Ogg 音频")
            fileAssociation("audio/ogg", "opus", "Opus 音频")

            windows {
                val windowsIcon = project.file("icon.ico")
                if (windowsIcon.exists()) {
                    iconFile.set(windowsIcon)
                }
                menuGroup = "NeriPlayer"
                upgradeUuid = "A5B6C7D8-E9F0-4A5B-8C7D-9E0F1A2B3C4D"
            }
        }
    }
}
