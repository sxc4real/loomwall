# 织影壁纸 · LoomWall

原创独立的 **Android 动态网页壁纸接收与播放工具** + **Windows 轻量一键传图伴侣**。

免 Root、不修改任何第三方软件、可与官方 Wallpaper Engine 并存，局域网点对点直传，无云端服务器、无广告、无数据收集。

> 作者 B 站主页：[修喵咪次](https://space.bilibili.com/306397776)

---

## 下载与安装

前往本仓库 **[Releases](https://github.com/sxc4real/loomwall/releases)** 页面下载最新版附件：

| 文件 | 平台 | 说明 |
| --- | --- | --- |
| `LoomWall-2.3.6.apk` | Android 8.0+ (API 26+) | 手机端接收与动态壁纸播放器（R8 精简版，约 2.5 MB） |
| `LoomWallSender.exe` | Windows 10 / 11 | 电脑端轻量传图工具（单文件 ~130 KB，免安装运行库） |
| `SHA256SUMS.txt` | — | 安装包 SHA256 校验值 |

---

## 核心特性

### 手机端 · 织影壁纸 (`android/`)
- **精致暗色 / 素白多主题 UI**：曜石、素白、暖岩、绯点四套主题一键切换，支持 120Hz 高刷流畅滑动与实时参数预览
- **三种导入方式**：
  1. **电脑伴侣一键发送**：内置 UDP 自动发现（`38471`）与 HTTP 上传接收（`38470`），带 **6 位配对码** 校验与同名覆盖检测
  2. **内置网页直传**：浏览器访问手机显示的地址，支持**直接拖入网页壁纸文件夹或 ZIP**，浏览器离线自动打包发送
  3. **本地 ZIP 导入**：支持任意标准 `project.json` + `index.html` 网页壁纸包
- **通用网页壁纸渲染引擎**：
  - 本地 `shouldInterceptRequest` 拦截 + 独立虚拟域（`https://<id>.loomwall.local/`），无需明文 HTTP 内部服务
  - 支持帧率上限、渲染分辨率倍率（最低 `10%`）、音频开关与自动恢复渲染进程
  - 自动解析 `project.json` 中 `slider / bool / combo / text` 属性及多语言标签，滑块调节时面板自动透明化便于实时构图
- **智能手势调整与桌面防误触**：
  - 自带 `offsetx / offsety / scalectrl` 参数的壁纸：双指缩放、长按拖动**直接驱动人物参数**，四周铺满无黑边，松手自动同步参数滑块
  - 双指旋转画面（靠近 `0° / ±90° / ±180°` 自动磁吸并轻震动提示），旋转后拖动方向自动逆旋转匹配手指
  - 无布局参数的第三方网页壁纸：自动开启**防黑边夹紧**，缩放下限保持铺满，放大后可在画面内自由平移
  - 桌面模式仅透传干净的轻点（Tap）并经变换逆矩阵映射坐标，桌面翻页滑屏**不会**误拖移位
- **壁纸库管理与轮播**：统一 2 列卡片网格、实时搜索、时间/名称排序、长按多选批量删除、全局循环 / 自定义播放列表轮播

### 电脑端 · 织影传图 (`pc-sender/`)
- **C# + WPF（.NET Framework 4.8）** 原生编写，零第三方依赖，Win10/11 双击即开
- 自动识别 Steam 注册表与多盘符 `libraryfolders.vdf`，仅筛选 Wallpaper Engine `web` 网页壁纸（本地 + 创意工坊）
- 自动发现局域网内的 LoomWall 手机端并记住上次 IP 与 6 位配对码
- 搜索、来源筛选、排序、单击选择、`Ctrl` 多选批量发送、双击直发、拖入任意外部文件夹 / ZIP
- 发送采用 UTF-8 `STORE` 模式打包临时 ZIP，传输完成自动删除，启动时顺带清理残留临时包

---

## 快速使用

1. 在手机安装并打开 **织影壁纸（LoomWall）**，切换到 **「配对」** 页，确保手机与电脑连接同一局域网（Wi-Fi）。
2. 在电脑双击运行 **`LoomWallSender.exe`**：
   - 软件会自动扫描你已安装的 Wallpaper Engine 网页壁纸并自动发现手机；
   - 输入手机「配对」页显示的 **6 位配对码**（自动记住）；
   - 双击任意壁纸卡片（或 `Ctrl` 多选后点「发送到手机」）即可传送。
3. 在手机「画廊」中打开壁纸预览，调整构图/参数后点击 **「设为桌面」**（若部分系统如 HyperOS 限制直连预览，请在系统动态壁纸列表中选择「织影壁纸」一次，后续换壁纸点「仅更新当前桌面画面」即可）。

> 没有安装 Wallpaper Engine 也没关系：直接打开手机「配对」页给出的浏览器地址，拖入任意网页壁纸文件夹或 ZIP 即可导入。

---

## 局域网对接协议

可供其他动态壁纸工具自由接入：

| 接口 | 方法 | 说明 |
| --- | --- | --- |
| UDP `38471` | 广播 `LOOMWALL_DISCOVER` | 手机回复 JSON（设备名 / IP / HTTP 端口 / 版本，不含配对码） |
| `/api/ping` | `GET` | 查询设备信息（不含配对码） |
| `/api/check-title?title=...` | `GET` | 检查手机壁纸库是否存在同名壁纸 |
| `/api/upload` | `POST` | 请求头带 `X-Pairing-Code`、`X-Wallpaper-Title`（URL 编码）、`X-Replace-Existing`，请求体为 ZIP 字节流 |
| `/` | `GET` | 内置单页网页直传门户（支持文件夹拖入离线打包） |

---

## 目录结构

```text
loomwall/
├─ android/      # LoomWall 安卓端源码（Kotlin + Jetpack Compose + Material 3）
├─ pc-sender/    # LoomWall Sender 电脑端源码（C# + WPF / .NET Framework 4.8）
├─ LICENSE       # MIT 开源协议
└─ README.md
```

## 从源码构建

### Android 端 (`android/`)
- 环境要求：JDK 17+、Android SDK（`compileSdk 35` / `minSdk 26`）、Gradle 8.11+
- 在 `android/` 目录下配置好 `ANDROID_HOME`（或 `local.properties`）与 `GRADLE_BIN` 后运行：
  - 日常快编（Debug）：`build.bat`
  - 正式精简包（Release R8）：`build.bat release`

### Windows 端 (`pc-sender/`)
- Win10/11 无需额外安装工具，直接运行 `pc-sender\build.bat`（调用系统自带 `csc.exe`）即可生成单文件 `dist\LoomWallSender.exe`。

---

## 隐私与说明

- **隐私承诺**：所有传输仅发生在你的局域网内点对点直传，不经过任何云端服务器，不包含广告、统计 SDK 或账号系统。
- **独立原创**：本项目为完全独立编写的网页壁纸接收与播放工具，不包含、不分发任何第三方壁纸软件或闭源资源；仓库内不含任何游戏素材或用户壁纸。
- **开源组件致谢**：Jetpack Compose、Material 3、Kotlin Coroutines、ZXing Core。
- **许可协议**：[MIT License](LICENSE)
