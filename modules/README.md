# 模块市场索引

- `index.json`：模块市场索引，客户端启动模块市场时从本仓库 `main` 分支拉取，并缓存到应用私有目录 `filesDir/modules/catalog.json`。
- 模块包托管在 GitHub Release `modules-v1`，命名规则 `<模块id>-<版本>.tzst`，地址固定为 `https://github.com/Lisir2002/win-runner/releases/download/modules-v1/<文件名>`。
- 字段说明：

| 字段 | 说明 |
|------|------|
| id | 模块唯一标识，运行时 `runtime-*`、组件 `component-*`、驱动 `driver-*` |
| name / description | 展示名称与说明 |
| category | `runtime` / `component` / `driver` |
| version | 模块版本；升级模块时同时修改 `version`、`fileName`、`size`、`sha256`、`url` |
| fileName | Release 附件文件名 |
| size / sha256 | 下载校验用的大小与 SHA-256 |
| url | 模块包下载地址 |
| required | 是否为创建容器前必须安装的模块 |
| unpack | 是否需要在安装后解包到 `content/` 目录（如 cnc-ddraw） |

- 客户端还会根据设备默认 GPU（Adreno → Turnip，其余 → Vortek）动态要求对应的 Vulkan 驱动模块。
