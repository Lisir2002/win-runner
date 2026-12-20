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

## 应用内置（未发版）

- 模块市场新增「应用内置」分类（`category: "app"`），由索引 `categories` 动态声明并排在运行时/组件/GPU 驱动之后；后续上架或下架应用只需更新 `modules/index.json`。
- 应用模块字段：`installType`（`portable` 绿色版 / `installer` 安装版，后者标注实验性）、`installDir`（绿色版相对容器 `drive_c` 的目标目录，未填写时默认 `Program Files/<应用名>`）、`executable` 与 `license`（可选）。绿色版 `unpack: true` 时，tzst 解包后的 `content/` 根目录即应用文件根目录。
- 容器创建页与设置页新增「内置应用」选择器：只列出模块市场已下载的应用模块，支持全选/全不选并展示已内置版本与有更新提示；选择结果写入容器 extras `builtinApps`，注入记录写入 `builtinAppRecords`。
- 注入时机：创建容器时与每次容器启动前调用 `BuiltinAppManager.applyPending`，只为尚未注入（或容器内文件丢失）的应用执行，重复启动不会重复注入；绿色版优先硬链接到 `drive_c/<installDir>`，硬链接失败回退复制；安装版仅把安装包放到容器桌面并提示进入容器手动安装。
- 容器设置保存时：取消勾选会移除本容器内由内置功能复制的文件；检测到应用模块已更新时由用户勾选是否重新注入（不会随容器启动自动覆盖旧版本）。
- 模块市场卸载应用模块时只解除各容器的自动内置关系并清除注入记录，不删除容器内文件，避免误删数据。

## 1.2.0 双显示模式

- 新增两套显示模式并持久化到容器 extras `displayMode`：类桌面模式渲染整个虚拟桌面并叠加桌面壳（壁纸、桌面图标、任务栏、开始菜单、启动 exe），移动模式启动后直接进入应用列表，按系统应用/外部应用/最近使用/我的收藏分组并支持搜索，点开应用以单窗口全屏呈现，返回即回列表。
- 两套模式共用同一套底层：容器与 Wine 进程、XServer 窗口树、应用目录、任务模型、输入事件源与窗口内容纹理；切换模式只调整展示与渲染层，不重启会话。
- 类桌面手势：长按相当于右键、双击打开桌面图标、拖动窗口标题栏移动窗口、双指滚动、任务栏返回桌面与切换窗口；移动模式支持点击/拖动/长按右键与双指滚动。
- 系统应用预留原生页面呈现方式（AppDescriptor.presentation）：已内置「文件管理」与「系统信息」两个直接读取容器文件、进程与配置的原生页面，原生页面不可用时自动回退 Wine 窗口。
- 预留多窗口接口：AppTask（任务状态、X11 窗口列表、呈现方式、标题图标与预览快照）、WindowSlot（屏幕矩形与虚拟桌面缩放映射）、LayoutPolicy（默认单窗口全屏策略）、TaskHost（原生页面或 Wine 窗口槽位宿主）与 InputRouter（按槽位分发触摸及悬浮窗拖动），后续分屏/悬浮/最近任务只需替换布局策略。

## 版本记录

| 版本 | versionCode | 说明 |
|------|-------------|------|
| 1.0.0 | 100000 | 初始版本，全面汉化（安卓 UI 层） |
| 1.0.1 | 100001 | 容器内补入 Noto Sans SC 中文字体，配置中文字体替代；容器 LC_ALL 回退 en_US.UTF-8 避免缺少 zh_CN 区域导致异常 |
| 1.2.0 | 102000 | 新增类桌面与移动应用列表两套显示模式，共用同一套会话、窗口树与任务底层，支持无重启切换、双模式手势、原生系统应用框架与多窗口布局接口 |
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
