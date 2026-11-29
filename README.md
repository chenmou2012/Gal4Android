# Gal4Android（原型）

Gal4Mac 的 Android 移植原型：一个 galgame 库管理和启动器。内置修改版 Winlator（Box64 + Wine），
和 Mac 版一样默认用 Wine 运行 Windows 原版，每个游戏一个专属容器，退出后回到启动器并记录游玩时长。

| 引擎 | 默认运行器 | 备选 |
|---|---|---|
| TyranoScript | 内置 Wine | 外部 Winlator、内置 WebView |
| KiriKiri / KAG | 内置 Wine | 外部 Winlator、Kirikiroid2 |
| Ren'Py | 内置 Wine | 外部 Winlator、JoiPlay |
| NScripter | 内置 Wine | 外部 Winlator、ONScripter |
| Unity、SiglusEngine、RealLive 等 | 内置 Wine | 外部 Winlator |

## 内置 Wine（`winlator/` 模块）

来自 Winlator 11.2（GPL-3.0，见 `winlator/LICENSE`），改动如下：

- **包名必须是 12 个字符。** rootfs 里的 glibc、Wine、Box64 把 `/data/data/com.winlator/` 编译进了二进制（包括 ELF 解释器路径），
  构建时 `patchPackagePaths` 解压 `winlator/upstream-assets/` 下的每个 `.tzst`，把 `com.winlator` 等长替换成
  `gradle.properties` 里的 `gal4.applicationId`（当前为 `gal4.android`）后重新压缩。原生代码的路径由 CMake 的 `G4A_APP_PACKAGE` 传入。
  首次构建这一步要几分钟，需要本机有 `zstd` 命令（`brew install zstd`，不在 PATH 时用 `-Pgal4.zstd=...` 指定）。
- **targetSdk 固定为 28。** Wine 要直接执行数据目录里的二进制，targetSdk 29 起系统禁止，整个 App 因此都是 28。
- **独立的 `:wine` 进程和任务栈。** Winlator 靠结束进程来清理 Wine 环境，放在单独进程里不会影响启动器界面和局域网接收服务。
- 入口 `ExternalLaunchActivity`：按容器名找到或创建游戏专属容器（配置见 `core/.../RuntimeProfile.kt`），直接运行 exe；
  游戏退出时通过 PendingIntent 回调游玩时长。
- **内置中日文字体。** Winlator 的 rootfs 和容器模板里没有 CJK 字体。`winlator/src/main/assets/fonts/` 里放了
  Noto Sans SC 的子集（SIL OFL 1.1，约 5 MB，覆盖 CJK 基本区、假名、全角字符和常用符号），创建容器时由 `core/CJKFonts.java`
  复制到 `C:\windows\Fonts`，并在注册表里把它挂到 Tahoma 等界面字体的 FontLink 后面、把 MS Gothic / SimSun / 微软雅黑等
  常用字体名替换成它。在这之前创建的容器会在下次从 Gal4Android 启动时补装。
- **性能和画面。** 在麒麟 9000 上实测（吉里吉里游戏）后做了这些调整：
  - 所有引擎默认用 DXVK（Direct3D → Vulkan）。WineD3D 要经过 OpenGL → Gladio → Vulkan 多一层，标题画面约 18 帧，DXVK 约 25 帧。
    之前用 WineD3D 创建的容器在下次启动时迁移一次。
  - Vortek 交换链改成多缓冲（`vortekrenderer/src/xwindow_swapchain.c`）：游戏画在自己的 2~3 张图上，present 时等渲染完成后
    复制到窗口的 3 份显示缓冲区中没在显示的那一份，复制完成后再由 Java 换上去（`VortekRendererComponent.showWindowBuffer`）。
    上游只有一张图且直接画在正在显示的窗口缓冲区上，屏幕会读到画了一半的帧（闪烁），CPU 和 GPU 也只能轮流工作。
  - 打开 Box64 的持久翻译缓存（DynaCache，容器里的 `~/.cache/box64`），翻译过的代码下次启动直接复用。
  - 容器的核心列表设为性能核心（`core/CPUAffinity.java`），由 Wine 在游戏进程里自己设置亲和性。在华为的内核上，
    从别的进程调用 sched_setaffinity 会返回成功但不生效，所以没有从应用里直接绑定线程。
    点击后的卡顿主要来自游戏主线程经 Box64 转译后满载一个核心。
- 库模块的 R 常量不是 final，原来 `switch (R.id.xxx)` 的写法改成了 if/else。
- 启动器右上角的 “Wine” 打开 Winlator 原本的界面，用于首次初始化、管理容器和调整操控设置。

## 按需安装运行器

启动游戏时，如果推荐的运行器没装，会弹窗询问是否下载：

1. 只从运行器的官方 GitHub Release 下载，版本和 SHA-256 都固定在 `core/.../Runner.kt` 里。
2. 下载到缓存目录，边下载边校验，校验失败就丢弃。
3. 通过 PackageInstaller 安装。系统会请用户确认；第一次还要在设置里允许本 App 安装未知应用。

| 运行器 | 版本 | 大小 | targetSdk | 说明 |
|---|---|---|---|---|
| Winlator（外部，备选） | 11.2 | 150 MB | 28 | 官方提供 SHA-256 |
| Kirikiroid2 | 1.3.9 | 31 MB | 11 | 上游没有校验值，用首次下载时算出的值固定。包名是 `org.tvp.kirikiri2_free_10309`。Android 14+ 无法安装，下载前就会拦截 |

JoiPlay 和 ONScripter 没有可靠的直链，只能提示用户自行安装。

## 结构

- `core/`：纯 Kotlin/JVM 模块，不依赖 Android。
  - `EngineDetector`：移植自 Gal4Mac，基于 `FileTree` 抽象，文件名匹配不区分大小写。
  - `RunnerResolver`：按引擎选择运行器。
  - `LibraryStore`：把游戏库存为 `library.json`。
  - `RunnerDownloader`：下载并校验运行器安装包。
- `winlator/`：内置的修改版 Winlator（Android 库，Java + CMake），见上文。
- `app/`：Compose 界面。
  - `DocumentTree`：基于 SAF 的 `FileTree` 实现，直接查询 DocumentsContract。
  - `TyranoActivity`：通过 WebViewAssetLoader 把游戏目录映射为 https 源，在 App 内运行。
  - `RunnerLauncher`：拉起外部运行器。
  - `RunnerInstaller`：用 PackageInstaller 安装下载好的运行器。

## 命令

```bash
./gradlew :core:test          # 核心逻辑单元测试（JVM，无需设备）
./gradlew :app:assembleDebug  # 生成 app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

需要 JDK 17+、NDK 24.0.8215888、CMake 3.22.1，以及在 `local.properties` 中设置 `sdk.dir`。
目前只构建 arm64-v8a。

## 原型的限制

- 外部运行器（Kirikiroid2、JoiPlay、Winlator）没有公开的“打开指定目录”接口，目前只负责拉起对应 App，用户需要在其中再选一次游戏目录。
- 内置 Wine 只能运行内部存储里的游戏（需要真实路径）。
- 内置 Wine 只带一款简体中文字形的黑体（Noto Sans SC），日文汉字按中文字形显示，指定明朝体/宋体的游戏也会显示成黑体；
  CJK 扩展区的生僻字仍会显示成方块。Wine 的区域仍是 en_US，不做转区，依赖系统代码页的非 Unicode 日文游戏可能乱码。
- TyranoScript 只支持未打包的版本（根目录、`resources/app/` 或 `www/` 下有 `index.html`），暂不支持 `package.nw` 和 asar 封包。
- 还没有压缩包导入、存档管理和 Steam 元数据。
