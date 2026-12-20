<p align="center">
	<img src="logo.png" width="376" height="128" alt="Win-Runner Logo" />
</p>

# Win-Runner

基于 Winlator 11.3 的二次开发版本：在 Android（arm64）上通过 Wine + Box64 运行 Windows 应用，并新增可拆卸的**模块市场**。

## 主要特性

- **模块市场**（侧边栏入口）：把内置运行时、Windows 组件与 GPU 驱动拆成可独立下载、更新、卸载的模块，安装包体积从约 161 MB 降到约 20 MB。
- **模块全部保存在 App 私有目录**：`filesDir/modules/<模块id>/<版本>/`，不写入外部存储；下载先写 `.part` 临时文件，校验 SHA-256 后原子重命名。
- **添加容器前必备检查**：缺少运行时或当前设备默认 GPU 驱动等必备模块时弹窗提示，并可一键跳转模块市场。
- **全面汉化**与容器内中文字体修复（Noto Sans SC + 注册表字体替代 + locale 回退）。
- 固定签名 + release + R8，版本号规则 `major.minor.patch`（versionCode = major*100000 + minor*1000 + patch）。

## 模块市场

- 索引地址：`https://raw.githubusercontent.com/Lisir2002/win-runner/main/modules/index.json`
- 模块包：GitHub Release `modules-v1`，文件名 `<模块id>-<版本>.tzst`
- 索引字段：`id`、`name`、`category`（runtime / component / driver）、`version`、`fileName`、`size`、`sha256`、`url`、`required`、`description`、`unpack`
- 共 25 个模块：
  - 运行时：`runtime-rootfs`、`runtime-rootfs-patches`、`runtime-container-pattern`、`runtime-box64`、`runtime-pulseaudio`
  - 组件（WinComponents，逐个拆出）：`component-wincomponent-{direct3d,directsound,directmusic,directshow,directplay,xaudio,vcrun2005,vcrun2010,wmdecoder}`
  - 组件（DXWrapper，逐个拆出）：`component-dxvk-2.4.1`、`component-dxvk-1.10.3`、`component-vkd3d-2.14.1`、`component-d7vk-1.11`、`component-d8vk-1.0`、`component-cnc-ddraw-6.6`
  - GPU 驱动（每套单一驱动一个模块）：`driver-turnip`、`driver-vortek`、`driver-virgl`、`driver-zink`、`driver-gladio`
- 离线回退顺序：GitHub 远程索引 → `filesDir/modules/catalog.json` → APK 内置 `assets/modules_catalog.json`。

## 目录结构

- `app/`：Android 工程（Gradle 根目录，`:app` 模块位于 `app/app`）
- `vortek/`、`gladio/`：渲染器子模块源码（已作为普通目录纳入本仓库）
- `android_alsa/`、`glibc_patches/`：辅助源码
- `modules/index.json`：模块市场索引
- `app/BUILD.md`：构建与发版约定、版本记录

> 上游仓库中用于构建 rootfs 的主机侧大体积二进制（`installable_components/`、`wine_addons/`）未纳入本仓库，客户端构建不需要它们。

## 构建

```bash
cd app
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/Android/Sdk
./gradlew assembleRelease
```

产物：`app/app/build/outputs/apk/release/app-release.apk`（arm64-v8a，R8 压缩，固定签名）。
签名凭据 `winlator-release.jks` 与 `keystore.properties` 只保存在本地，已通过 `.gitignore` 排除，不进入仓库。

## 上游项目

- Winlator: https://github.com/brunodev85/winlator
- Winlator App: https://github.com/brunodev85/winlator-app
- Vortek: https://github.com/brunodev85/vortek
- Gladio: https://github.com/brunodev85/gladio
