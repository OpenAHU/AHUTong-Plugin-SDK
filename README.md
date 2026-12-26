# AHUTong Plugin SDK

在 Android Studio 里独立编写、运行和打包安大通插件。**只需这一个仓库**，不用克隆安大通、安装宿主 APK、登录校园账号、初始化子模块，也不用申请签名密钥就能看到页面。

**API 2 · AHUP v4 · Android 8.0+**　[服务与方法](docs/API.md) · [打包和发布](docs/Packaging.md) · [课程插件](plugin/src/main/java/org/openahu/example/CoursePlugin.kt) · [声明式示例](examples/page/)

## 第一次运行

1. 准备支持 AGP 8.13.2 的 Android Studio、JDK 17 或 21（推荐 21）、Android SDK Platform 36 和 API 26+ 设备或模拟器。首次 Gradle 同步需要下载依赖。
2. 克隆本仓库或下载源码 ZIP 解压。用 Android Studio **打开仓库根目录**，不是 `plugin/` 子目录。等待 Gradle 同步结束。
3. 在 Build Variants 选择 `plugin` 的 `debug`，运行 `plugin`。手机会安装独立的「课程速览」预览应用 `org.openahu.example.preview`，不覆盖安大通。
4. 选择「示例数据 / 空列表 / 无缓存 / 拒绝授权」。试试「下一个」筛选星期，点击中间的星期回到全部。系统返回先清除筛选，再退出。改一行 [CoursePlugin.kt](plugin/src/main/java/org/openahu/example/CoursePlugin.kt) 后重新 Run，即可调试真实插件入口。

命令行也可以完成同一流程。先设置 `JAVA_HOME`、`ANDROID_HOME`，或让 Android Studio 生成本地 `local.properties`。Windows 在仓库根目录执行：

```powershell
.\gradlew.bat :plugin:installDebug
adb shell am start -n org.openahu.example.preview/org.openahu.preview.PreviewActivity
```

macOS / Linux 把 `.\gradlew.bat` 换成 `./gradlew`；若解压工具未保留执行位，可用 `bash gradlew`。只构建不安装时执行 `:plugin:assembleDebug`。**日常写页面不需要 Python**。

## 从示例开始写自己的插件

| 要改什么 | 位置 |
| --- | --- |
| 插件业务和 UI | [plugin/src/main/java](plugin/src/main/java/)；保留公开无参构造，用 `PluginActivity` 或 `AhuPlugin`。 |
| ID、版本、入口类、权限、域名 | [plugin/ahup/manifest.json](plugin/ahup/manifest.json)；与 Kotlin `meta`、`capabilities` 同步修改。新 ID 用自己的命名空间。 |
| 入口图标与 Android 资源 | [plugin/ahup/icon.png](plugin/ahup/icon.png) 是包图标，`plugin/src/main/res/` 是运行时界面资源。 |
| 模拟数据与预览控制 | [PreviewHost.kt](plugin/src/debug/java/org/openahu/preview/PreviewHost.kt)、[PreviewActivity.kt](plugin/src/debug/java/org/openahu/preview/PreviewActivity.kt)，只进入 Debug。 |
| 接口定义 | [plugin-api](plugin-api/src/main/java/com/ahu/ahutong/core/plugin/)，与宿主 API 2 使用相同的包名和签名。插件项目不要修改它。 |

### 一个最小页面

将下面的类放进 `plugin/src/main/java/org/openahu/example/HelloPlugin.kt`，并把清单改成下方 JSON。一个包只有一个入口。切换示例后，记得将本仓库针对课程名称的 UI 测试改成你自己的页面断言。

```kotlin
package org.openahu.example

import android.os.Bundle
import android.widget.TextView
import com.ahu.ahutong.core.plugin.*

class HelloPlugin : PluginActivity() {
    override val meta = PluginMeta(
        "org.example.hello", "招呼", "第一个插件",
        PluginIcon.Resource(R.drawable.plugin_icon), 0xFF126556L, "1.0.0", "示例作者"
    )
    override val capabilities = emptySet<PluginCapability>()

    override fun onCreate(savedInstanceState: Bundle?) {
        setContentView(TextView(context).apply {
            text = "你好，安大通。点击关闭"
            setTextColor(host.themeTokens().onSurface.toInt())
            setOnClickListener { finish() }
        })
    }
}
```

```json
{
  "id": "org.example.hello",
  "title": "招呼",
  "summary": "第一个插件",
  "tint": "0xFF126556",
  "author": "示例作者",
  "version": "1.0.0",
  "entryClass": "org.openahu.example.HelloPlugin",
  "capabilities": []
}
```

## 独立运行与实际分发的区别

| 目标 | 怎么做 | 依赖安大通吗？ |
| --- | --- | --- |
| 调试业务、界面、生命周期、授权和各种空状态 | Run `plugin` 的 Debug 变体 | 不依赖，内置本地预览宿主 |
| 生成原生插件载荷和 `.ahup` | `:plugin:assembleRelease` + [打包脚本](scripts/pack_ahup.py) | 不依赖，Release 只编译引用 API，不包含预览或契约副本 |
| 只做文字、课程速览 | 改 [examples/page](examples/page/) 两份 JSON，用 Python 打包 | 编写和打包不依赖，展示需要兼容宿主 |
| 使用真实校园数据、正式安装或在线分发 | 在支持 API 2 的安大通中联调并按签名规则发布 | 依赖宿主授权与实际环境；自签原生包不能直接装入正式宿主 |

预览提供合成课表、考试、成绩、固定 HTTP 响应、模拟相机、真实系统单图选择和预览应用自己的存储。**不访问真实校园接口，不申请摄像头权限，不连接生产服务。** 示例支持系统 View 和 XML；若使用 Compose，需自行引入依赖，并验证正式宿主类加载和 ViewTree 兼容性。独立预览不是系统沙箱，也不是生产签名替代方案。

## 编译和测试

```powershell
.\gradlew.bat :plugin-api:assembleRelease :plugin:assembleDebug :plugin:assembleRelease :plugin:testDebugUnitTest :plugin:lintDebug :plugin:lintRelease
```

有设备时执行 `.\gradlew.bat :plugin:connectedDebugAndroidTest`。其中一项测试会把本工程刚构建的 Release APK 放入 **测试 APK** 中，使用独立类加载器创建页面，确认插件入口来自载荷而非预览代码。不会从网络加载程序。部分系统限制后台启动测试 Activity 时，需要先允许测试应用在前台显示，或使用 Android Studio 模拟器。

Python 3.10+ 用于 AHUP 打包。先安装依赖，构建两种 APK 后再执行打包回归用例：

```powershell
python -m pip install -r requirements.txt
python -B -m unittest discover -s scripts -p "test_*.py" -v
python -B scripts/pack_ahup.py dist/courses.ahup --source plugin/ahup --apk plugin/build/outputs/apk/release/plugin-release-unsigned.apk --ephemeral
```

脚本拒绝覆盖现有文件。`--ephemeral` 只验证打包链路；**不是正式签名**。发布前阅读[交付清单](docs/Packaging.md)。

## 许可与来源

契约和打包工具源自 [OpenAHU/AHUTong-Android · 0050058f](https://github.com/OpenAHU/AHUTong-Android/tree/0050058f8903e2c0ce9bd1baf477f107025b0cb6)。本仓库沿用 [GNU GPL v3](LICENSE)。Gradle Wrapper 等第三方组件保留其各自许可。示例数据均为虚构，不含任何个人凭据或线上签名材料。
