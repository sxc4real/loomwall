# 织影传图 · LoomWall Sender

轻量级 Windows 电脑端伴侣工具，基于 **C# + WPF（.NET Framework 4.8）** 编写，零第三方依赖、无需安装运行库，编译后为 ~130 KB 单文件 `.exe`。

## 功能
- 自动读取 Steam 注册表与 `libraryfolders.vdf`，扫描本地及创意工坊的 Wallpaper Engine `web` 网页壁纸
- 自动通过 UDP `38471` 发现局域网内的 LoomWall 手机端，输入一次 6 位配对码自动记住
- 支持搜索、来源筛选（全部 / 本地 / 工坊）、排序（最新 / 名称 / 大小）
- 支持单击选择、`Ctrl` 多选批量发送、双击直接发送，以及拖入任意外部文件夹或 ZIP
- 四套主题（曜石 / 素白 / 暖岩 / 绯点）与手机端保持一致
- 发送时使用 UTF-8 `STORE` 模式打包临时 ZIP，完成后自动清理

## 构建
Win10/11 直接双击运行 `build.bat`（调用系统自带 `C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe`），产物输出到 `dist\LoomWallSender.exe`。
