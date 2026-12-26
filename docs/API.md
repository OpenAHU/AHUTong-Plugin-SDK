# 插件 API 2：页面和宿主服务

[快速开始](../README.md) · [课程示例完整源码](../plugin/src/main/java/org/openahu/example/CoursePlugin.kt) · [打包与签名](Packaging.md)

包名 `com.ahu.ahutong.core.plugin`，`PLUGIN_API_LEVEL = 2`。以下 Kotlin 片段默认在 `PluginActivity` 子类内使用。接口均来自本仓库的 [plugin-api](../plugin-api/src/main/java/com/ahu/ahutong/core/plugin/)，无需额外 Maven 仓库。

## 1. 从 Android 页面迁移

**把入口当成一个返回 View 的页面，而不是系统 Activity。** 模板中 `src/main` 同时用于 Debug 和 Release。开发时由预览 Activity 挂载，分发后由安大通挂载。不要注册插件 Activity、依赖预览包或把 `context` 强转成 Activity。

| Android 写法 | [PluginActivity](../plugin-api/src/main/java/com/ahu/ahutong/core/plugin/PluginActivity.kt) 写法 |
| --- | --- |
| Activity 构造、Intent | 公开无参构造，构造时只声明 `meta` 和 `capabilities`。每次打开使用新实例。 |
| `onCreate` | 覆盖 `onCreate(savedInstanceState: Bundle?)`，此时才可使用 `context` 和 `host`。不调用抽象的 `super.onCreate()`。 |
| XML / View | 在 `onCreate` 内恰好调用一次 `setContentView(R.layout.page)` 或 `setContentView(view)`。根 View 必须未挂载。`findViewById<T>(id)` 可返回 null。 |
| Jetpack Compose | 可自行接入 Compose 编译插件和依赖，创建 `ComposeView(context)` 并设置内容，再传给 `setContentView`。本模板不自带 Compose；不能把 Composable 或 AndroidX 对象作为宿主协议。 |
| 标题栏和关闭 | `fullScreen` 默认为 `false`。正式宿主中设为 `true` 时插件自行处理系统栏和返回入口。`finish()` 等价于 `host.close()`。预览始终保留场景工具栏。 |
| 生命周期 | `onStart()`、`onResume()`、`onPause()`、`onStop()` 在主线程调用。`onBackPressed(): Boolean` 返回 true 表示内部已处理，否则交还宿主。`onDestroy()` 释放会话、线程和回调。 |
| 页面恢复 | `onSaveInstanceState(outState: Bundle)` 只存非敏感 `String`、`Boolean`、`Int`、`Long`、`Float`、`Double`。总计不超过 32 KiB，包含 null、复杂对象或超限时整个快照可能被丢弃。恢复时允许 `savedInstanceState == null`。 |

也可直接实现 [AhuPlugin](../plugin-api/src/main/java/com/ahu/ahutong/core/plugin/AhuPlugin.kt)：提供 `meta`、`capabilities: Set<PluginCapability>`、`createContentView(context: Context, host: PluginHostServices): View` 和 `onDestroy()`。需要生命周期时用 `host.lifecycle.addObserver(observer)` 注册 `PluginLifecycleObserver`，离开时 `removeObserver(observer)`。`PluginActivity` 已自动注册，不要重复添加。

[PluginMeta](../plugin-api/src/main/java/com/ahu/ahutong/core/plugin/PluginMeta.kt) 按顺序为 `id, title, summary, icon, tint, version, author`；除 `icon` 和 ARGB `tint: Long` 外均为 String。图标用 `PluginIcon.Resource(resId: Int)` 或 `PluginIcon.Bytes(png: ByteArray)`。`isPluginId(id)` 只做契约格式检查；为了兼容发布目录，ID 请用字母或数字开头。清单的 `entryClass` 填类全名，不是 APK 的 applicationId。

`host.pluginContext` 用于插件资源与布局。`host.themeTokens()` 返回 `PluginThemeTokens`，包含 `isDark`、六个 ARGB Long（`primary`、`onPrimary`、`background`、`surface`、`onSurface`、`onSurfaceVariant`）以及 Float 类型的 `cornerRadiusDp`、`bodyFontSizeSp`。给 Android View 设置颜色时对颜色调用 `.toInt()`。

## 2. 服务和授权

在 [manifest.json](../plugin/ahup/manifest.json) 和入口的 `capabilities` 中声明同一组最小能力。宿主负责征求同意；有权限的插件被拒绝时通常不会创建页面。授权不等于服务永远可用：账号切换、撤权、页面关闭后不要复用对象。

| [能力](../plugin-api/src/main/java/com/ahu/ahutong/core/plugin/PluginCapability.kt) | `service(接口::class.java)` | 预览行为 |
| --- | --- | --- |
| `SCHEDULE_READ` | `PluginScheduleService` | 四条虚构课程 / 空列表 / null |
| `EXAM_READ` | `PluginExamService` | 一场虚构考试 / 空列表 / null |
| `GRADE_READ` | `PluginGradeService` | 一条虚构成绩 / 空列表 / null |
| `PLUGIN_STORAGE` | `PluginStorage` | 应用私有 KV 和文件，按插件 ID 区分，切换场景不会清空 |
| `NETWORK` | `PluginHttpClient` | 本地模拟 JSON，示例和空列表为 200，无缓存为 503 |
| `PICK_IMAGE` | `PluginImagePicker` | 真实系统选择器，需用户主动选择 |
| `CAMERA` | `PluginCameraService` | 合成画面和 Bitmap，手电筒只改变预览亮度 |

`PluginActivity.service(type)` 返回可空服务。直接实现接口时使用 `(host as? PluginServices)?.service(type)`；`(host as? PluginServices)?.granted(capability) == true` 可检查当前授权。服务不存在或未获授权时查询返回 null。直接调用 [PluginHostServices](../plugin-api/src/main/java/com/ahu/ahutong/core/plugin/PluginHostServices.kt) 的受限入口或使用失效服务可能抛出 `PluginCapabilityDeniedException`。没有主动索取任意插件权限的 API。

## 3. 学业快照

[三种服务](../plugin-api/src/main/java/com/ahu/ahutong/core/plugin/PluginServices.kt) 的 `read(callback)` 均是异步的。对应 `PluginScheduleCallback`、`PluginExamCallback`、`PluginGradeCallback` 的 `onResult` 在主线程收到可空的列表。区分**没有服务**、**没有可读缓存**和**有效的空列表**：

```kotlin
private fun showSchedule(label: android.widget.TextView) {
    val reader = service(PluginScheduleService::class.java)
    if (reader == null) {
        label.text = "课表服务不可用"
        return
    }
    reader.read { courses ->
        label.text = when {
            courses == null -> "暂无缓存，请先同步课表"
            courses.isEmpty() -> "本学期暂无课程"
            else -> courses.joinToString("\n") { "${it.name} · ${it.room}" }
        }
    }
}
```

| 返回元素 | 字段 |
| --- | --- |
| `PluginCourse` | `name: String`、`room: String`、`weekday: Int`（周一至周日 1–7）、`section: Int`（开始节次）；日期或节次可能为 0。没有周次或结束节次。 |
| `PluginExam` | `course`、`time`、`room` 都是 String。时间是展示文本，不能假设固定时区和格式。 |
| `PluginGrade` | `schoolYear`、`term`、`course`、`score`、`credit`、`gradePoint` 都是 String。分数可能不是数字。 |

正式宿主只读已有快照，不会代插件登录或刷新远端数据。课表和成绩支持本科与研究生，考试目前限本科。切换身份、撤权或离开时回调可能不再送达，不要同步等待。不要记录或上传学业数据。

## 4. KV、文件和图片

[PluginStorage](../plugin-api/src/main/java/com/ahu/ahutong/core/plugin/PluginStorage.kt) 也可通过 `host.storage()` 获取。`getString(key)`、`getLong(key)`、`getBoolean(key)` 在缺失时返回 null。`putString(key, value)`、`putLong(key, value)`、`putBoolean(key, value)` 写入对应类型；`remove(key)` 删除单项，`clear()` 清空本插件的 KV，不会清除文件。不要换类型复用同一个键。

```kotlin
val prefs = service(PluginStorage::class.java)
val day = prefs?.getLong("day") ?: 0L
prefs?.putLong("day", (day + 1) % 8)
```

`host.filesDir(): File` 与 KV 共用 `PLUGIN_STORAGE`，适合保存较大内容。正式宿主按插件和当前账号隔离，预览只有本地测试身份。文件 IO 放在后台。别缓存目录到全局变量，也别把凭据、Cookie 或个人信息写入设置。

`PluginImagePicker.pick(callback)` 和 `host.pickImage(callback)` 接收 `PluginUriCallback.onResult(uri: Uri?)`。一次只发起一个请求，取消时可能得到 null。用 `context.contentResolver.openInputStream(uri)` 读取，不要把 Uri 当本地路径或假设永久授权。预览和正式宿主的系统选择器可能不同。

## 5. HTTPS

清单示例：`"capabilities": ["NETWORK"], "domains": ["api.example.org"]`。只列小写精确域名，不带协议、端口、路径或通配符。代码同步声明 `PluginCapability.NETWORK`。

```kotlin
// 从已有的工作线程调用；网络异常和权限失效由调用方处理。
private fun fetchItems(): String? {
    val client = service(PluginHttpClient::class.java) ?: return null
    val request = PluginHttpRequest(
        "GET", "https://api.example.org/items", emptyMap(), null, 5_000, 10_000
    )
    val response = client.execute(request)
    return if (response.code in 200..299) response.bodyText() else null
}
```

[PluginHttpClient](../plugin-api/src/main/java/com/ahu/ahutong/core/plugin/PluginHttp.kt) 同样可由 `host.http()` 获取。`execute(request)` **阻塞当前线程**。请求依次为 `method: String`、`url: String`、`headers: Map<String, String>`、`body: ByteArray?`、`connectTimeoutMs: Int`、`readTimeoutMs: Int`。响应 `PluginHttpResponse` 提供 `code: Int`、`headers: Map<String, List<String>>`、`body: ByteArray` 和 UTF-8 `bodyText()`。

正式宿主仅允许 HTTPS 443，不允许 URL 用户信息或自定义 Host，不自动重定向，不附带校园会话。请求体按 JSON UTF-8 处理，总调用超时 30 秒，响应最多 8 MiB。预览只校验线程、域名等基本条件并返回固定数据，**不会发送请求**。可以改 [PreviewHost.kt](../plugin/src/debug/java/org/openahu/preview/PreviewHost.kt) 的 `network` 模拟你的响应格式。真实网络、证书及超时行为需要另行联调。

## 6. 相机

通过 `service(PluginCameraService::class.java)` 或 `host.camera()` 获取[相机接口](../plugin-api/src/main/java/com/ahu/ahutong/core/plugin/PluginCameraService.kt)。插件能力授权和系统相机权限是两件事。

1. `hasPermission(): Boolean` 检查系统权限。未授权时由用户操作触发 `requestPermission(callback)`，在 `PluginBooleanCallback.onResult(granted)` 为 true 后继续。
2. 主线程调用 `createPreviewView(): View`，把返回的 View 放进页面，再调用 `startSession(previewView, analyzer)`，保存返回的 `PluginCameraService.CameraSession`。不用分析时传 null。
3. 正式宿主默认使用后置相机，`PluginBitmapConsumer.onBitmap(bitmap)` 在后台只处理最新帧，短边不超过 480 像素。不要直接在这里修改 View。
4. `capture(callback)` 通过 `PluginBitmapCallback.onSuccess(bitmap)` 或 `onError(message)` 返回结果。拍摄回调在主线程处理；相机尚未就绪也可能失败。`setTorch(on)` 在无闪光灯时可能无效。
5. 页面退出或预览 View 被移除时在主线程调用 `session.close()`。模拟帧不能用于验证真实图像质量、方向或设备权限弹窗。

## 7. 独立工程的边界

Debug 使用本地契约实现和预览工具栏；Release 的 `releaseCompileOnly(project(":plugin-api"))` 由正式宿主在运行时提供契约。不要把这项改成 `implementation`，也不要直接引用宿主的业务类。想从其他工程编译引用契约，可用 `:plugin-api:assembleRelease` 生成 `plugin-api/build/outputs/aar/plugin-api-release.aar`，但仅引用 AAR 不会自带预览宿主。

本协议不注册独立系统组件，不提供账号密码、校园 Cookie、支付、通知、桌面小组件、后台常驻任务或任意宿主路由。原生插件与正式宿主同进程，不是安全沙箱。对真实账号、机型、资源加载和受信任签名的验收不能由预览代替。分发前请阅读[打包和发布](Packaging.md)。
