# 从源码到 .ahup

[回到快速开始](../README.md) · [API 参考](API.md)

AHUP v4 是带签名的 ZIP，**不是可直接安装的 Android 安装包**。原生插件的 APK 是内部载荷；Debug 预览 APK 才是能独立安装运行的应用。所有命令都在本仓库根目录执行。

## 1. 准备环境

Python 3.10+，推荐使用隔离的虚拟环境。安装 `python -m pip install -r requirements.txt`。无需安大通源码、校园账号或发布密钥。

## 2. 选择一种方式

### 声明式：只需要 JSON 和图片

编辑 [manifest.json](../examples/page/manifest.json)、[page.json](../examples/page/page.json) 和图标：

```powershell
python -B scripts/pack_ahup.py dist/page.ahup --source examples/page --ephemeral
```

只想生成一个内置的自签课表示例时，可独立执行 `python -B scripts/pack_ahup.py dist/demo.ahup --demo`。该模式不读取项目里的清单。

- `entryClass` 固定为 `declarative`。无权限纯文字页使用 `capabilities: []`，课表行需要 `SCHEDULE_READ`。不能声明其他能力。
- `page.json` 的 `rows` 为 1–64 行。`text` 行包含 `title`、`text`；`schedule` 行包含 `title`，由宿主显示当前缓存课表。标题/正文分别最多展示 100/4096 个字符。
- 有效自签声明式包可在兼容宿主开启「允许本地导入」后，手动确认并授权。每次临时签名都不同，不能直接覆盖上次的同 ID 安装。开发升级场景请固定证书。

### 原生：用同一份 Kotlin 页面生成载荷

```powershell
.\gradlew.bat :plugin:assembleRelease
python -B scripts/pack_ahup.py dist/courses-1.0.0.ahup --source plugin/ahup --apk plugin/build/outputs/apk/release/plugin-release-unsigned.apk --ephemeral
```

`--apk` 指向 Gradle 生成的 **Release** 单 APK。不指定时从源目录读 `plugin.apk`。不要给工具 Debug APK、AAB、拆分 APK 或 AAR。脚本检查 DEX 中是否定义入口类，拒绝把 SDK 契约或 `org.openahu.preview` 预览代码打入插件。入口必须在真实运行时用公开无参构造实例化，并实现 `AhuPlugin`。如果自行启用 R8，请保留实际入口，例如：

```proguard
-keep class org.openahu.example.CoursePlugin { *; }
```

## 3. 对照清单

| 位置 | 字段 / 限制 |
| --- | --- |
| 根目录 `manifest.json` | UTF-8，签名后 ≤ 64 KiB。`id` 与 `meta.id` 相等，1–64 位，字母或数字开头，后续允许字母、数字、点、下划线、连字符。 |
| 元数据 | `title`、`author`、`version` 非空；`summary` 为字符串，`tint` 形如 `0xFF126556`。版本名保持与发布信息一致。 |
| 入口与能力 | `entryClass` 为类全名或 `declarative`；`capabilities` 为字符串数组，和 Kotlin 集合一致。有 `NETWORK` 时提供非空 `domains`，其余情况省略或用空数组。 |
| 根目录 `icon.png` | PNG ≤ 1 MiB。与 APK 内的 drawable 分开。 |
| 根目录 `page.json` 或 `plugin.apk` | 二选一。页面 ≤ 128 KiB，APK ≤ 32 MiB；线上整包还需 ≤ 25,000,000 字节。工具另限制 APK 中 DEX 解压合计 ≤ 128 MiB。 |

仅以上三份文件入包。工具自动填入 `format=4`、`apiLevel=2`、`sdkVersion=2.0.0`、`icon`、证书、公钥证书指纹和签名，排序去重能力与域名。执行成功打印输出路径、字节数、整包 SHA-256；输出文件已存在时会失败，请改用新文件名。不要在打包后修改内容。

## 4. 固定开发证书和正式发行

脚本支持匹配的 RSA 私钥（至少 2048 位，未加密 PEM）与 X.509 PEM 证书。仅限受控的本机开发签名，路径可由环境变量提供：

```powershell
python -B scripts/pack_ahup.py dist/page-1.0.0.ahup --source examples/page --key "$env:AHUP_KEY_PEM" --cert "$env:AHUP_CERT_PEM"
```

`--ephemeral` 在内存中生成一次性测试证书，不保存私钥，也不能与 `--key`、`--cert` 混用。不要把私钥放进仓库、示例、压缩包、工单或聊天记录。正式签名由有权限的发布方完成；本项目不提供生产密钥、自行添加信任或绕过宿主授权的功能。

| 使用场景 | 允许的签名 |
| --- | --- |
| 独立预览 | 正常 Android Debug 签名，不需要 AHUP 证书 |
| 声明式本地导入 | 合法签名，未知签名需用户手动确认 |
| 原生本地导入、全部在线包 | 仅宿主认可的可信签名；通过个人证书验签不等于受信任 |

交付评审时提供源码、构建步骤、最小权限说明、网络域名用途、兼容宿主范围、测试结果及版本名。发布方应确认插件 ID 和 `versionName` 与清单完全一致，插件自身的正整数 `versionCode` 递增。宿主版本上下限使用真实 APK `versionCode`，不是 API 等级。上线后由兼容宿主按目录自动安装，不自动授予插件权限。不能覆盖内置、手动导入的同名插件或自动降级。不要以变更证书的方式更新已安装插件。

## 5. 发布前自检

- 预览的示例、空列表、无缓存和拒绝场景都能工作；退出、返回和旋转后没有残留任务。
- 用 `:plugin:connectedDebugAndroidTest` 检查源码页面与 Release 类加载，修改模板后同步调整示例断言。
- 已测试 Android 版本、ABI、资源、混淆和依赖；没有依赖宿主私有类、校园会话或全局变量。
- 敏感业务没有写入日志和恢复状态；网络与相机均遵循用户授权。生产签名和真实宿主验收独立进行。
