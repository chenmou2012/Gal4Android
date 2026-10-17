// 内嵌的修改版 Winlator 11.2（上游：github.com/brunodev85/winlator，GPL-3.0，见本目录 LICENSE）。
// 作为库编进 Gal4Android，组件跑在独立的 :wine 进程里（见 src/main/AndroidManifest.xml）。

import com.github.luben.zstd.ZstdInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream

plugins {
    // AGP 已由根项目的 com.android.application 加载，这里直接按 id 应用，无需单独解析插件标记。
    id("com.android.library")
}

val upstreamPackage = "com.winlator"
val hostPackage = providers.gradleProperty("gal4.applicationId").get()
require(hostPackage.length == upstreamPackage.length) {
    "gal4.applicationId 必须与 $upstreamPackage 等长（${upstreamPackage.length} 个字符），当前是 $hostPackage"
}

android {
    namespace = "com.winlator"
    compileSdk = 36
    ndkVersion = "24.0.8215888"

    defaultConfig {
        minSdk = 26
        buildConfigField("String", "HOST_PACKAGE", "\"$hostPackage\"")
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild {
            cmake { arguments += "-DG4A_APP_PACKAGE=$hostPackage" }
        }
        consumerProguardFiles("proguard-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }

    externalNativeBuild {
        cmake {
            version = "3.22.1"
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    lint {
        checkReleaseBuilds = false
    }
}

/**
 * rootfs 等资源包里的 glibc、Wine、Box64 和图形驱动把 /data/data/com.winlator/ 编译进了文件
 * （包括 ELF 的动态链接器路径）。构建时解压每个 .tzst，把 com.winlator 等长替换成宿主包名，
 * 再重新压缩。等长替换不改变文件和 ELF 结构；tar 头的校验和由 commons-compress 重新计算。
 *
 * 压缩用本机的 zstd 命令（macOS：brew install zstd），参数与上游一致（19 级 + 128 MiB 窗口）且多线程；
 * zstd-jni 在这里只能单线程，19 级要几十分钟。不在 PATH 里时用 -Pgal4.zstd=/path/to/zstd 指定。
 */
abstract class PatchPackagePaths : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val source: DirectoryProperty

    @get:Input
    abstract val fromPackage: Property<String>

    @get:Input
    abstract val toPackage: Property<String>

    @get:Internal
    abstract val zstd: Property<String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun patch() {
        val from = fromPackage.get()
        val to = toPackage.get()
        val fromBytes = from.toByteArray()
        val toBytes = to.toByteArray()
        val sourceRoot = source.get().asFile
        val outRoot = output.get().asFile
        outRoot.deleteRecursively()
        var total = 0
        sourceRoot.walkTopDown().filter { it.isFile }.forEach { input ->
            val target = File(outRoot, input.relativeTo(sourceRoot).path)
            target.parentFile.mkdirs()
            if (!input.name.endsWith(".tzst")) {
                val data = input.readBytes()
                total += replaceAll(data, fromBytes, toBytes)
                target.writeBytes(data)
                return@forEach
            }
            var matches = 0
            val process = ProcessBuilder(zstd.get(), "-q", "-f", "-19", "--long=27", "-T0", "-o", target.path, "-")
                .redirectErrorStream(true).start()
            TarArchiveInputStream(ZstdInputStream(input.inputStream().buffered())).use { tin ->
                val tout = TarArchiveOutputStream(process.outputStream.buffered(1 shl 20))
                tout.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                tout.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX)
                while (true) {
                    val entry = tin.nextEntry ?: break
                    if (entry.name.contains(from)) entry.name = entry.name.replace(from, to)
                    if (entry.linkName?.contains(from) == true) {
                        entry.linkName = entry.linkName.replace(from, to)
                        matches++
                    }
                    if (entry.isFile) {
                        val data = tin.readAllBytes()
                        matches += replaceAll(data, fromBytes, toBytes)
                        entry.size = data.size.toLong()
                        tout.putArchiveEntry(entry)
                        tout.write(data)
                    } else {
                        tout.putArchiveEntry(entry)
                    }
                    tout.closeArchiveEntry()
                }
                tout.finish()
                tout.close()
            }
            val log = process.inputStream.bufferedReader().readText()
            if (process.waitFor() != 0) throw GradleException("zstd 压缩 ${input.name} 失败：$log")
            total += matches
            if (matches > 0) logger.lifecycle("patchPackagePaths: ${input.name} 替换 $matches 处")
        }
        logger.lifecycle("patchPackagePaths: 共替换 $total 处 $from -> $to")
    }

    private fun replaceAll(data: ByteArray, from: ByteArray, to: ByteArray): Int {
        var matches = 0
        var i = 0
        while (i <= data.size - from.size) {
            if (data[i] == from[0] && (from.indices).all { data[i + it] == from[it] }) {
                System.arraycopy(to, 0, data, i, to.size)
                matches++
                i += from.size
            } else {
                i++
            }
        }
        return matches
    }
}

val patchPackagePaths = tasks.register<PatchPackagePaths>("patchPackagePaths") {
    source.set(layout.projectDirectory.dir("upstream-assets"))
    fromPackage.set(upstreamPackage)
    toPackage.set(hostPackage)
    zstd.set(providers.gradleProperty("gal4.zstd").orElse("zstd"))
    output.set(layout.buildDirectory.dir("generated/gal4android/assets"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(patchPackagePaths, PatchPackagePaths::output)
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.4.0")
    implementation("androidx.preference:preference:1.2.1")
    implementation("com.google.android.material:material:1.4.0")
    implementation("com.github.luben:zstd-jni:1.5.2-3@aar")
    implementation("org.tukaani:xz:1.7")
    implementation("org.apache.commons:commons-compress:1.20")
    implementation("androidx.lifecycle:lifecycle-process:2.5.1")
}
