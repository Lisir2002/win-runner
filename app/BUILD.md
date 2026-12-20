# 构建与发版约定

## 版本号规则

- 采用 `major.minor.patch` 语义版本，初始版本 **1.0.0**；小改动升 patch（1.0.1、1.0.2…），成组功能升 minor（1.1.0…），不兼容大改动升 major。
- `versionCode = major*100000 + minor*1000 + patch`，可容纳大量小版本；1.0.0 对应 versionCode `100000`。
- 不加 `-rc`、`-alpha`、`-beta` 等预发布后缀。

## 1.1.0 模块市场

- 侧边栏新增「模块市场」，展示运行时、组件、驱动三类模块（25 个），支持下载、进度显示、卸载与更新。
- 模块索引：`https://raw.githubusercontent.com/Lisir2002/win-runner/main/modules/index.json`；模块包托管于 GitHub Release `modules-v1`。
- 模块落盘位置：`filesDir/modules/<模块id>/<版本>/`（App 私有目录，不写外部存储）；下载先写 `.part`，SHA-256 校验通过后原子重命名。
- 添加容器前校验必备模块（运行时 + 默认组件 + 当前设备默认 GPU 驱动），缺失时弹窗并可跳转到模块市场。
- 资源路径在 `TarCompressorUtils` 内按模块映射，原有解压调用无需改动即可读取私有目录下的模块包。

## 版本记录

| 版本 | versionCode | 说明 |
|------|-------------|------|
| 1.0.0 | 100000 | 初始版本，全面汉化（安卓 UI 层） |
| 1.0.1 | 100001 | 容器内补入 Noto Sans SC 中文字体，配置中文字体替代；容器 LC_ALL 回退 en_US.UTF-8 避免缺少 zh_CN 区域导致异常 |
| 1.1.1 | 101001 | 缺失模块弹窗支持滚动；新增一键全部安装，跳转模块市场后自动下载必备模块 |
| 1.1.0 | 101000 | 新增模块市场：运行时、组件与 GPU 驱动拆分为可下载/可卸载模块，支持 GitHub 源、SHA-256 校验与添加容器前必备检查 |

## 发版策略

- 所有对外交付的安装包一律使用 **release 构建类型**，并启用 **R8 压缩（minifyEnabled true）**，不交付 debug 包。
- 固定签名长期不变；更换 keystore 会导致用户无法覆盖安装，必须先卸载旧版，因此除非密钥丢失/泄露，不要更换。

## 固定签名

| 项 | 值 |
|----|----|
| keystore | `app/winlator-release.jks` |
| alias | `winlator` |
| store / key 密码 | 不再写入文档，见本地 `app/keystore.properties`（已 gitignore） |
| 证书 SHA-256 | `E1:F4:92:5B:02:69:59:9E:07:C6:7D:D7:96:20:CD:3E:0E:DA:E9:5D:54:35:95:A0:20:A1:A5:E8:40:6D:9C:79` |
| 有效期至 | 2054-05-07 |

`keystore.properties` 与 `.jks` 包含签名凭据，不要推送到公开仓库。

## 构建命令

```bash
cd app
export JAVA_HOME=/home/user/jdk17
export ANDROID_HOME=/home/user/Android/Sdk
./gradlew assembleRelease
```

产物路径：`app/app/build/outputs/apk/release/app-release.apk`（arm64-v8a）。

## 工具链

- JDK 17
- compileSdk 35，minSdk 26，targetSdk 28
- NDK 24.0.8215888，CMake 3.22.1
- Gradle 8.14.5
