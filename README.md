<div align="center">

# [Moli](https://github.com/ptus815/Moli)

<img src="./screenshot/logo.png" width="120px" style="border-radius:12px"/>

### 一个精仿 AppleMusic 的多音源 Android 音乐客户端

![Android 12 or later](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&amp;logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-blue)
![License](https://img.shields.io/badge/License-GPLv3-orange)
![Status](https://img.shields.io/badge/Development-In%20Progress-yellow)

</div>

---

Language: **中文** | [English](./README_en-US.md) | [日本語](./README_ja-JP.md)

## 项目简介

Moli 是基于 [MeiloX](https://github.com/MeiloX/MeiloX)（上游为 [Mei](https://github.com/ljyh223/Mei)）打造的多音源音乐客户端，默认安装可移除的网易云音源，使用 **Jetpack Compose** 构建，尝试把 iOS 27 下 AppleMusic 的体验带到 Android 上。本仓库在保留上游功能的同时，加入了锁屏、MV、自动混音、迷你播放器同步歌词等扩展功能与性能优化。

项目特色：

- 这是你能在安卓上用到的**最** iOS 的应用，没有之一；
- 这是**首个**支持某特定音源完整移动端协议的三方客户端；
- 支持拓展各种自定义音源。

> MeiloX 是非官方的个人开源项目，不隶属于各音源公司或 Apple；项目本身不提供音乐资源，音乐内容及相关版权归其权利人所有。

## 功能概览

- 特定音源的 Cookie/Mobile 完整协议登录与账号信息展示；
- 搜索歌曲、专辑、歌手和歌单；
- 播放队列、随机播放、循环播放和定时停止；
- 播放历史、喜欢的音乐、歌单管理和本地收藏；
- 专辑详情、歌手主页、每日推荐及 FM 播放；
- 逐字歌词与多语言歌词展示；
- Apple Music 风格全屏播放器、迷你播放器和歌词浮窗；
- 浅色/深色主题、动态专辑背景和 Liquid Glass 交互效果。
- 默认安装且可移除的网易云音源，支持拓展三方音源，以及按用户顺序自动切换播放音源。
- [插件市场](https://github.com/MeiloX/MeiloX-Source-Registry)、启动版本检查和自动更新，支持开发者提交 PR 上架。
- Apple Music 风格音乐锁屏（息屏播放时显示，需在系统「其他权限」中开启「显示悬浮窗」与「锁屏显示」）。
- 迷你播放器同步歌词、自动混音（AutoMix）、MV 视频播放与多平台外部歌单导入。
- 应用内检查更新（稳定 / 预览通道），发现新版本时弹出更新卡片展示更新内容。
- 省电/过热时自动降低网格背景分辨率与帧率的自适应画质。

功能仍在持续调整中，实际可用范围会随版本和音乐源接口状态变化。

## 下载与更新

- 正式版本：[Releases](https://github.com/ptus815/Moli/releases)
- 每次推送 `main` 会自动更新滚动预览版 `prerelease`，并在应用「设置 → 关于 → 检查 beta 版更新」中可见。
- 更新弹窗会展示对应 Release 的更新时间与更新日志。

音源的导入、配置和切换方式见 [音源使用](docs/music-sources.md)。开发者可参考 [插件规范与 SDK](docs/source-plugin-spec.md) 和 [架构与兼容迁移](docs/multi-source-architecture.md)。

## 歌词共享

已接入 [Lyricon Provider](https://tomakino.github.io/lyricon/zh-cn/developer/provider/)、[SuperLyricApi](https://github.com/HChenX/SuperLyricApi) 和 [ColorOS Live Lyrics Bridge](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Bridge) 接口，用于共享歌词、逐字时间、翻译及播放状态。

「设置 → 歌词设置 → 歌词共享」中的「启用歌词共享」默认开启。

## 开源致谢

MeiloX 的界面、歌词和底层能力受以下项目启发或直接使用其开源组件，感谢所有贡献者：

- [MeiloX](https://github.com/MeiloX/MeiloX)：本项目 fork 自该上游仓库，界面、插件系统与多音源架构源于此；
- [Mei](https://github.com/ljyh223/Mei)：上游 Android 项目与基础能力；
- [MeloX](https://github.com/youshen2/MeloX)：iOS 版参考实现与产品方向；
- [Glasmio](https://github.com/NEORUAA/Glasmio)：高质量的 iOS 动画与界面库；
- [amll-ttml-db](https://github.com/Steve-xmh/amll-ttml-db)：高质量逐字歌词数据；
- [accompanist-lyrics-ui](https://github.com/6xingyv/accompanist-lyrics-ui)：歌词模型与渲染组件；
- [Lyricon](https://github.com/tomakino/lyricon)：词幕 Provider SDK；
- [SuperLyricApi](https://github.com/HChenX/SuperLyricApi)：歌词共享 SDK；
- [ColorOS Live Lyrics Bridge](https://github.com/Andrea-lyz/ColorOS-Live-Lyrics-Bridge)：ColorOS 锁屏歌词接口。

## 许可证与第三方声明

MeiloX 主体代码以 [GNU General Public License v3](LICENSE) 发布。MeiloX 是 Mei 的衍生项目，相关上游代码和参考实现仍受其原始版权与许可证约束；第三方库、模型、脚本、字体和视觉素材不因 MeiloX 使用 GPLv3 就自动转为 GPLv3。

重点声明如下：

- [Mei](https://github.com/ljyh223/Mei) 的上游代码遵循 Apache License 2.0；
- [MeloX](https://github.com/youshen2/MeloX) 的相关参考代码遵循其项目的 GPLv3 条款；
- [Glasmio](https://github.com/NEORUAA/Glasmio) 遵循 Apache License 2.0，其保留的第三方代码来源与署名见 [THIRD_PARTY_NOTICES](THIRD_PARTY_NOTICES)；
- [amll-ttml-db](https://github.com/Steve-xmh/amll-ttml-db) 与 [accompanist-lyrics-ui](https://github.com/6xingyv/accompanist-lyrics-ui) 遵循各自仓库公布的许可证和署名要求；
- BeatNet 模型、音频指纹运行时、ONNX Runtime、PV Tool 衍生内容及其它随项目分发的组件，遵循其各自的许可证、版权声明和再分发限制。

完整的来源、版权归属、许可证链接和特殊再分发要求请阅读 [THIRD_PARTY_NOTICES](THIRD_PARTY_NOTICES)。其中 `res/font/sf_pro.ttf` 仅作为个人项目资源使用；请勿从构建产物中单独提取或再分发，公开发布构建版本前请重新核对 Apple 的字体许可条款。

## 软件界面预览

<table width="100%">
  <tr>
    <td width="25%"><img src="./screenshot/2026-11-16/player/Screenshot_2026-11-16-12-17-40-602_com.neoruaa.meilox.jpg" width="100%" alt="Player screenshot 1"></td>
    <td width="25%"><img src="./screenshot/2026-11-16/player/Screenshot_2026-11-16-12-20-48-527_com.neoruaa.meilox.jpg" width="100%" alt="Player screenshot 2"></td>
    <td width="25%"><img src="./screenshot/2026-11-16/player/Screenshot_2026-11-16-12-20-04-075_com.neoruaa.meilox.jpg" width="100%" alt="Player screenshot 3"></td>
    <td width="25%"><img src="./screenshot/2026-11-16/player/Screenshot_2026-11-16-12-22-45-066_com.neoruaa.meilox.jpg" width="100%" alt="Player screenshot 4"></td>
  </tr>
  <tr>
    <td colspan="3" width="75%"><img src="./screenshot/2026-11-16/ui/pad/Screenshot_2026-11-16-13-36-58-88_b4ebea482d4eb8966c92221d11addacb.jpg" width="100%" alt="Tablet player screenshot"></td>
    <td width="25%"><img src="./screenshot/2026-11-16/player/Screenshot_2026-11-16-12-25-00-174_com.neoruaa.meilox.jpg" width="100%" alt="Player screenshot 5"></td>
  </tr>
</table>

<table>
  <tr>
    <td><img src="./screenshot/2026-11-16/ui/phone/Screenshot_2026-11-16-11-52-19-696_com.neoruaa.meilox.jpg" width="200" alt="Phone screenshot 1"></td>
    <td><img src="./screenshot/2026-11-16/ui/phone/Screenshot_2026-11-16-11-53-11-793_com.neoruaa.meilox.jpg" width="200" alt="Phone screenshot 2"></td>
    <td><img src="./screenshot/2026-11-16/ui/phone/Screenshot_2026-11-16-11-55-37-127_com.neoruaa.meilox.jpg" width="200" alt="Phone screenshot 3"></td>
    <td><img src="./screenshot/2026-11-16/ui/phone/Screenshot_2026-11-16-12-00-51-927_com.neoruaa.meilox.jpg" width="200" alt="Phone screenshot 4"></td>
  </tr>
  <tr>
    <td><img src="./screenshot/2026-11-16/ui/phone/Screenshot_2026-11-16-12-02-20-868_com.neoruaa.meilox.jpg" width="200" alt="Phone screenshot 5"></td>
    <td><img src="./screenshot/2026-11-16/ui/phone/Screenshot_2026-11-16-12-16-08-010_com.neoruaa.meilox.jpg" width="200" alt="Phone screenshot 6"></td>
    <td><img src="./screenshot/2026-11-16/ui/phone/Screenshot_2026-11-16-12-07-37-859_com.neoruaa.meilox.jpg" width="200" alt="Phone screenshot 7"></td>
    <td><img src="./screenshot/2026-11-16/ui/phone/Screenshot_2026-11-16-12-09-58-456_com.neoruaa.meilox.jpg" width="200" alt="Phone screenshot 8"></td>
  </tr>
  <tr>
    <td><img src="./screenshot/2026-11-16/ui/phone/Screenshot_2026-11-16-12-04-02-421_com.neoruaa.meilox.jpg" width="200" alt="Phone screenshot 9"></td>
    <td><img src="./screenshot/2026-11-16/ui/phone/Screenshot_2026-11-16-12-11-54-815_com.neoruaa.meilox.jpg" width="200" alt="Phone screenshot 10"></td>
    <td><img src="./screenshot/2026-11-16/ui/phone/Screenshot_2026-11-16-12-13-27-264_com.neoruaa.meilox.jpg" width="200" alt="Phone screenshot 11"></td>
    <td><img src="./screenshot/2026-11-16/ui/phone/Screenshot_2026-11-16-12-13-58-153_com.neoruaa.meilox.jpg" width="200" alt="Phone screenshot 12"></td>
  </tr>
</table>

<table>
  <tr>
    <td><img src="./screenshot/2026-11-16/ui/pad/Screenshot_2026-11-16-13-45-46-10_b4ebea482d4eb8966c92221d11addacb.jpg" width="320" alt="Tablet screenshot 1"></td>
    <td><img src="./screenshot/2026-11-16/ui/pad/Screenshot_2026-11-16-13-42-08-96_b4ebea482d4eb8966c92221d11addacb.jpg" width="320" alt="Tablet screenshot 2"></td>
  </tr>
  <tr>
    <td><img src="./screenshot/2026-11-16/ui/pad/Screenshot_2026-11-16-13-37-33-42_b4ebea482d4eb8966c92221d11addacb.jpg" width="320" alt="Tablet screenshot 3"></td>
    <td><img src="./screenshot/2026-11-16/ui/pad/Screenshot_2026-11-16-13-35-15-01_b4ebea482d4eb8966c92221d11addacb.jpg" width="320" alt="Tablet screenshot 4"></td>
  </tr>
</table>

## 构建新的 APK

本项目支持 **GitHub Actions 云端自动构建**（推荐，无需本地配置 Android SDK）和 **本地源码构建** 两种方式。

---

### 方式一：GitHub Actions 自动构建（推荐）

仓库已内置工作流 [`.github/workflows/main.yml`](.github/workflows/main.yml)（**Build and Release APK**），支持以下触发方式：

| 触发方式 | 说明 | 产物去向 |
| --- | --- | --- |
| **Push 到 `main` 分支** | 每次提交新代码自动运行测试并打包 Release APK | Actions Artifacts + 自动更新 `prerelease` 预览版 Release |
| **手动点击运行（`workflow_dispatch`）** | 随时在 GitHub 网页手动触发，可自选 `release` / `debug` 包 | Actions Artifacts（勾选 `publish_release` 时同步发布到 Releases） |
| **Push 版本标签（`v*`，如 `v2.0.3`）** | 自动构建签名版 Release APK 并创建正式版本发布 | Actions Artifacts + 对应标签的 GitHub Release |
| **Pull Request 到 `main`** | 自动运行单元测试与构建验证 | Actions Artifacts |

#### 1. 如何在 GitHub 上手动触发构建新包

1. 打开仓库页面的 **Actions** 标签页，在左侧选择 **Build and Release APK**。
2. 点击右上角 **Run workflow** 按钮，按需选择参数：
   - **build_type**：`release`（推荐，开启 R8 压缩优化，体积约 40 MB）或 `debug`（调试包）。
   - **run_tests**：构建前是否运行核心单元测试（默认勾选）。
   - **publish_release**：是否同步发布到仓库的 **Releases** 页面（默认不勾选）。
   - **release_notes**：可选，自定义本次发布说明。
3. 点击绿色的 **Run workflow** 开始构建（首次无缓存约 5~8 分钟，后续命中 Gradle 缓存约 3~5 分钟）。
4. 构建完成后，点击该次运行记录，在页面底部的 **Artifacts** 区域即可直接下载已签名的 `.apk` 文件（若推送了 `main` 或勾选了发布，也可直接在仓库右侧 **Releases** 下载）。

#### 2. 配置固定正式签名（可选，推荐用于覆盖升级）

默认情况下，即使不配置任何 Secret，工作流也会自动生成临时签名证书完成 `zipalign` 与 `apksigner` 签名，生成的 APK 可直接安装到手机上。  
但临时签名每次构建都会变化，覆盖安装时系统会提示「签名不一致」。**如果希望以后每次构建的新包都能直接覆盖升级，按以下步骤配置一次签名 Secrets 即可：**

1. 在本地生成你的个人签名密钥（只需执行一次，请妥善保管 `.jks` 文件与密码）：
   ```sh
   keytool -genkeypair -v \
     -keystore moli-release.jks \
     -alias moli \
     -keyalg RSA \
     -keysize 2048 \
     -validity 10000
   ```
2. 将 `moli-release.jks` 转换为单行 Base64 字符串：
   - **Linux / macOS**：
     ```sh
     base64 -w 0 moli-release.jks
     # macOS 若提示不支持 -w 参数请使用：
     base64 -i moli-release.jks | tr -d '\n'
     ```
   - **Windows PowerShell**：
     ```powershell
     [Convert]::ToBase64String([IO.File]::ReadAllBytes("moli-release.jks"))
     ```
3. 打开 GitHub 仓库 → **Settings** → **Secrets and variables** → **Actions** → **New repository secret**，依次添加以下 4 个 Secret：

| Secret 名称 | 填写内容 |
| --- | --- |
| `SIGNING_KEY` | 上一步转换得到的 `moli-release.jks` Base64 字符串 |
| `ALIAS` | 密钥别名（如上面命令中的 `moli`） |
| `KEY_STORE_PASSWORD` | 密钥库密码（keystore password） |
| `KEY_PASSWORD` | 密钥密码（key password） |

配置完成后，后续所有 GitHub Actions 构建都会自动识别并使用你的正式证书签名。

---

### 方式二：本地命令行从源码构建

#### 1. 环境要求

| 组件 | 版本要求 |
| --- | --- |
| **JDK** | JDK 21（推荐 Eclipse Temurin 21） |
| **Gradle** | 9.6.0（项目自带 `./gradlew` 包装脚本） |
| **Android SDK Platforms** | `platforms;android-37.1`、`platforms;android-37.2` |
| **Android Build-Tools** | `build-tools;37.0.0` |
| **NDK** | `ndk;27.1.12297006` |
| **CMake** | `cmake;3.22.1` |

#### 2. 拉取源码（含同级 `Glasmio` 仓库）

本项目默认通过 Gradle 复合构建引用同级目录的 `../Glasmio` 源码，请确保目录结构如下：

```text
workspace/
├── Moli/       # 本仓库
└── Glasmio/    # https://github.com/NEORUAA/Glasmio
```

执行拉取命令：

```sh
git clone https://github.com/ptus815/Moli.git
git clone https://github.com/NEORUAA/Glasmio.git
cd Moli
```

> 如需跳过本地 `Glasmio` 源码、直接拉取 Maven 预编译包，可在所有 `./gradlew` 命令后附加 `-Pglasmio.source=false -Pglasmio.version=latest.release`。

#### 3. 安装所需 Android SDK / NDK / CMake 组件

确保已设置 `ANDROID_HOME`（或 `ANDROID_SDK_ROOT`）环境变量后执行：

```sh
sdkmanager \
  "platform-tools" \
  "platforms;android-37.1" \
  "platforms;android-37.2" \
  "build-tools;37.0.0" \
  "ndk;27.1.12297006" \
  "cmake;3.22.1"
```

#### 4. 构建 Debug APK（开发调试）

```sh
./gradlew :app:assembleDebug
```

产物位于：`app/build/outputs/apk/debug/app-debug.apk`（已自动使用 debug 签名，可直接安装）。

#### 5. 构建并签名 Release APK（日常使用推荐，体积更小、流畅度最佳）

1. **编译未签名 Release 包**（已开启 R8 代码压缩与资源缩减）：
   ```sh
   ./gradlew :app:assembleRelease \
     -x lintVitalRelease \
     -x lintVitalAnalyzeRelease \
     -x lintVitalReportRelease
   ```
   产物位于：`app/build/outputs/apk/release/app-release-unsigned.apk`。

2. **4K 字节对齐（`zipalign`）**：
   ```sh
   BUILD_TOOLS="$ANDROID_HOME/build-tools/37.0.0"
   "$BUILD_TOOLS/zipalign" -f -p 4 \
     app/build/outputs/apk/release/app-release-unsigned.apk \
     app/build/outputs/apk/release/Moli-aligned.apk
   ```

3. **APK 签名（`apksigner`）**：
   - 使用自己的正式签名证书（推荐）：
     ```sh
     "$BUILD_TOOLS/apksigner" sign \
       --ks /path/to/moli-release.jks \
       --ks-key-alias moli \
       --out Moli-release.apk \
       app/build/outputs/apk/release/Moli-aligned.apk
     ```
   - 或临时使用本机 Android Debug 证书签名测试：
     ```sh
     "$BUILD_TOOLS/apksigner" sign \
       --ks ~/.android/debug.keystore \
       --ks-key-alias androiddebugkey \
       --ks-pass pass:android \
       --key-pass pass:android \
       --out Moli-release.apk \
       app/build/outputs/apk/release/Moli-aligned.apk
     ```

4. **校验签名结果**：
   ```sh
   "$BUILD_TOOLS/apksigner" verify --print-certs Moli-release.apk
   ```

#### 6. 进阶与常用命令

- **修改新包版本号**：编辑 [`app/build.gradle.kts`](app/build.gradle.kts) 中的 `versionCode` 与 `versionName`，提交并打上对应 Tag（如 `git tag v2.0.3 && git push origin v2.0.3`）即可触发自动发布。
- **共存安装（修改包名）**：构建时传入 `-Pmei.applicationId=com.neoruaa.meilox.custom` 可与原版共存安装。
- **运行核心单元测试**：
  ```sh
  ./gradlew :app:testDebugUnitTest \
    --tests "com.ljyh.mei.source.playlist.ExternalPlaylistImporterTest" \
    --tests "com.ljyh.mei.customization.CustomizationFeaturesTest" \
    --tests "com.ljyh.mei.source.script.ScriptPluginPolicyTest" \
    --tests "com.ljyh.mei.playback.PlaybackSourcePolicyTest" \
    --tests "com.ljyh.mei.source.SourceResolutionTest"
  ```

---

### 方式三：使用 Android Studio 构建

1. 将 `Moli` 与 `Glasmio` 克隆到同一父目录下。
2. 使用最新版 Android Studio 打开 `Moli` 目录，在 **Settings → Build, Execution, Deployment → Build Tools → Gradle** 中将 **Gradle JDK** 设为 **JDK 21**。
3. 在 **SDK Manager** 中勾选安装 Android 37.2 SDK、Build-Tools `37.0.0`、NDK `27.1.12297006` 和 CMake `3.22.1`。
4. 等待 Gradle Sync 完成后，点击顶部菜单 **Build → Generate Signed App Bundle or APK → APK**，选择你的 Keystore 和 `release` 构建变体即可生成已签名的 Release APK。

---

### 常见问题排查

- **报错 `-Pglasmio.source=true requires Glasmio source at ../Glasmio`**：未将 `NEORUAA/Glasmio` 克隆到与 `Moli` 同级的 `../Glasmio` 目录，克隆后重试或添加 `-Pglasmio.source=false`。
- **手机提示「解析安装包失败」或无法安装**：不要直接安装 `app-release-unsigned.apk`，必须先经过 `zipalign` 和 `apksigner` 签名；或直接下载 GitHub Actions 构建好的已签名 APK。
- **安装新包提示「签名不一致 / 与现有应用冲突」**：说明新旧包的签名证书不同，请先卸载旧版本再安装，或在 GitHub Secrets 中配置固定正式 Keystore 以支持后续无损覆盖更新。

Glasmio 的渲染器、导航视口绑定和 MiniPlayer 原生附件动画说明见
[Glasmio 集成文档](docs/glasmio-integration.md)。

## 免责声明

本项目仅用于学习、研究和个人使用。使用本项目访问各三方音源提供的服务时，请遵守当地法律法规、音乐服务条款及相关版权要求。项目维护者不对第三方服务的可用性、账号状态或音乐内容承担责任。

如果你发现侵权内容、许可证遗漏或不准确的第三方声明，欢迎通过 [Issues](https://github.com/ptus815/Moli/issues) 联系维护者。

<div align="center">

**Made with Jetpack Compose ♥ MeiloX**

</div>
