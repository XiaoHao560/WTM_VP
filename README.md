# WTM_VP

[简体中文](README.md) | [English](README_EN.md)

WTM_VP 是一款用于《战争雷霆：移动版》的 Android 语音包管理工具，可通过 Shizuku 将 ZIP 语音包中的 `.bank` 资源文件应用到游戏目录，并在需要时恢复原始文件

## 功能特性

- **导入语音包**：通过 Android 系统文件选择器导入 ZIP 文件，支持一次选择多个压缩包
- **自动筛选资源**：仅提取 ZIP 中的 `.bank` 文件，保留文件的相对目录结构，并自动处理符合条件的统一外层目录
- **语音包管理**：为单个导入的语音包自定义名称，批量导入时使用 ZIP 文件名作为名称，支持选择和删除已导入的语音包
- **应用语音包**：通过 Shizuku 特权服务将所选语音包写入游戏的 `files/sound` 目录
- **原始文件备份**：覆盖游戏文件前先备份对应的原始文件，切换语音包时先恢复原始文件，再应用新语音包
- **恢复默认资源**：删除当前语音包写入的文件，并根据备份清单恢复原始文件
- **自动化操作**：支持启动游戏后延迟应用所选语音包，以及退出游戏后自动恢复默认资源
- **后台监控**：通过独立进程中的前台服务监控游戏状态，并显示当前 Shizuku 连接状态
- **运行日志**：查看应用日志、Logcat 记录和崩溃报告，支持导出日志压缩包
- **外观与语言**：支持简体中文、英语、跟随系统语言，支持浅色、深色、跟随系统和 Material You 动态取色
- **后台辅助选项**：支持从最近任务列表隐藏应用，以及使用可选的透明悬浮窗辅助后台运行

## 运行要求

- Android 7.0（API 24）或更高版本
- 已安装《战争雷霆：移动版》
- 已安装并启动 [Shizuku](https://shizuku.rikka.app/zh-hans/)，且已向 WTM_VP 授予 Shizuku 权限
- 游戏包名为 `com.gaijingames.wtm`
- 需要应用后台监控时，建议允许通知权限
- 使用透明悬浮窗辅助功能时，需要额外授予悬浮窗权限

> WTM_VP 通过 Shizuku 执行游戏进程检测和游戏目录文件操作，不要求应用自身获取 Root 权限，但 Shizuku 必须正常运行并保持授权

## 使用说明

### 步骤 1：准备 Shizuku

安装并启动 Shizuku，然后在 Shizuku 的应用管理界面中向 WTM_VP 授予权限

Shizuku 的安装和启动方式请参考[官方文档](https://shizuku.rikka.app/zh-hans/)

### 步骤 2：导入语音包

1. 打开 WTM_VP，进入首页的语音包管理区域
2. 点击导入按钮，从系统文件选择器中选择一个或多个 ZIP 文件
3. 单个导入时可以修改语音包名称，批量导入时会自动使用各 ZIP 文件名作为语音包名称
4. 导入完成后，从语音包列表中选择需要使用的语音包

导入时只会提取 `.bank` 文件，ZIP 中的其他文件不会被导入，请确保压缩包包含有效的游戏语音资源，并尽量保留原始目录结构

### 步骤 3：应用语音包

1. 确认 Shizuku 正在运行，且 WTM_VP 已获得授权
2. 启动《战争雷霆：移动版》，等待游戏完全进入主界面
3. 返回 WTM_VP，选择需要应用的语音包
4. 点击应用按钮，等待文件操作完成

应用前请确保游戏已经完全进入主界面，不要在游戏启动或资源加载过程中应用语音包，应用过程会将对应的原始文件备份到 WTM_VP 的应用数据目录

### 步骤 4：恢复默认语音资源

建议在退出游戏后，点击恢复默认语音包，恢复操作会移除当前语音包写入的文件，并将备份的原始文件还原到游戏目录

也可以在首页启用自动化选项：

- **退出游戏时自动恢复默认语音包**：检测到游戏退出后，自动恢复原始资源
- **启动游戏时自动应用所选语音包**：检测到游戏启动后，等待设置的时间再应用当前选中的语音包，延迟范围为 1 至 3600 秒

自动化功能依赖 Shizuku 和后台监控服务正常运行，请根据设备的后台管理策略授予必要权限，并设置合适的启动延迟

## 数据与注意事项

- **不要在语音包仍处于应用状态时清除 WTM_VP 的应用数据或卸载应用**，原始文件备份保存在应用数据目录中，清除数据或卸载可能导致备份丢失
- 卸载前请先恢复默认语音资源，并确认恢复操作成功
- 建议在游戏退出后执行手动恢复操作
- 隐藏最近任务和透明悬浮窗仅用于辅助后台运行，不能保证系统永远不会结束应用进程
- 如果 Shizuku 未运行、授权失效或连接中断，游戏检测、应用和恢复等特权操作将无法正常执行
- WTM_VP 只处理 ZIP 中的 `.bank` 文件，不会导入其他类型的资源文件

## 日志与问题反馈

在首页打开运行日志页面，可以切换查看以下内容：

- 应用日志
- Logcat 日志
- 历史崩溃记录
- 最近一次崩溃报告

日志默认保存在应用专属外部文件目录下的 `logs` 文件夹中，通常位于：

```text
/Android/data/<应用包名>/files/logs/
```

遇到导入、应用、恢复或后台监控问题时，可以在日志页面导出 `WTM_VP_logs.zip`，反馈问题时请尽量附上导出的日志

## 从源码构建

### 构建环境

- JDK 17
- Gradle 9.0.0（项目已包含 Gradle Wrapper）
- Android Gradle Plugin 8.13.0
- Android SDK Platform 36
- Android Build Tools 35.0.1

### 常用命令

在项目根目录执行：

```bash
# 构建 Debug APK
./gradlew assembleDebug

# 构建 Release APK
./gradlew assembleRelease

# 查看自动生成的版本信息
./gradlew printVersionInfo

# 检查当前签名配置
./gradlew checkSigningConfig
```

Windows 环境可将 `./gradlew` 替换为 `gradlew.bat`

### APK 输出

APK 文件名格式如下：

```text
WTM_VP-{ABI}[-debug]-v{versionName}({versionCode}).apk
```

当前项目未启用 ABI 拆分，因此 ABI 标识为 `universal`，Debug APK 使用独立的 `.debug` application ID 后缀

### 签名配置

本地构建时，将签名文件放入项目根目录的 `key/` 文件夹，并创建 `key/keystore.properties`：

```properties
storeFile=xiaohao-app-key.keystore
storePassword=你的密钥库密码
keyAlias=你的密钥别名
keyPassword=你的密钥密码
```

`storeFile` 填写 `key/` 目录中的实际签名文件名，配置有效时，本地 Debug 和 Release 构建都会使用该密钥；未配置时 Debug 构建使用 Android 默认 Debug 签名，Release 构建则会因缺少签名配置而失败

GitHub Actions 可通过以下 Secrets 配置 Release 签名：

| Secret | 说明 |
| --- | --- |
| `KEYSTORE_BASE64` | 签名密钥文件的 Base64 内容 |
| `KEYSTORE_PASSWORD` | 密钥库密码 |
| `KEY_ALIAS` | 密钥别名 |
| `KEY_PASSWORD` | 密钥密码 |

CI 工作流会在 Push、针对 `main` 分支的 Pull Request 或手动触发时构建 Debug APK；推送 `v*` 格式的 Tag 或手动触发 Release 工作流时会构建 Release APK，构建产物会作为 GitHub Actions Artifact 上传

更多版本号和签名细节请参阅 [BUILDING.md](BUILDING.md)
