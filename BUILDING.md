# 构建与签名配置

## 本地签名

1. 将签名文件放入项目根目录的 `key/` 文件夹，文件名可以自行决定
2. 将 `key/keystore.properties.example` 复制为 `key/keystore.properties`
3. 在 `key/keystore.properties` 中填写 `storeFile`、`storePassword`、`keyAlias` 和 `keyPassword`

`storeFile` 用于指定 `key/` 目录中的签名文件名，例如 `storeFile=release.keystore`。更换签名文件时，只需修改该配置，无需修改 Gradle 脚本。

本地 Debug 构建在检测到有效配置时使用该密钥；未配置时使用 Android 默认 Debug 签名。Release 构建必须提供有效的本地签名配置。

## GitHub Actions 签名

在仓库的 Actions Secrets 中配置以下变量：

| Secret | 内容 |
| --- | --- |
| `KEYSTORE_BASE64` | 签名密钥文件的 Base64 内容 |
| `KEYSTORE_PASSWORD` | 密钥库密码 |
| `KEY_ALIAS` | 密钥别名 |
| `KEY_PASSWORD` | 密钥密码 |

CI 工作流会将 `KEYSTORE_BASE64` 解码为项目根目录下的 `xiaohao-app-key.keystore`，并通过 `KEYSTORE_PASSWORD`、`KEY_ALIAS` 和 `KEY_PASSWORD` 环境变量传给 Gradle。CI 使用固定的解码文件名，不受本地 `storeFile` 配置影响。Debug 工作流未配置密钥时会使用默认 Debug 签名；Release 工作流要求上述 Secrets 全部有效。

不要将真实密钥文件或 `key/keystore.properties` 提交到 Git。

## 自动版本号

版本号由 `gradle/versioning.gradle` 统一生成。Git 仓库构建时会读取标签、分支和提交数量；建议使用 `vX.Y.Z` 格式创建正式版本标签，标签后的提交数量会追加到版本名，非主分支和 Pull Request 会追加经过规范化的分支标识。

- Debug `versionCode` 使用 `YYMMDD000`
- Release 等非 Debug 构建使用 `YYMMDD000 + Git 提交数量的后三位`
- 从 ZIP 导入且不包含 `.git` 元数据的源码无法自动识别 Git 标签、分支和提交数量，会使用 `1.0.0-dev` 与当天的基础 `versionCode`，不会影响正常编译
- 需要在非 Git 环境中指定版本时，将 `gradle/version.properties.example` 复制为 `gradle/version.properties` 后填写 `versionName` 或 `versionCode`
- 使用 `./gradlew printVersionInfo` 查看当前版本生成结果

## 构建产物命名

APK 文件名与 EzConvert 保持一致，格式为 `WTM_VP-{ABI}[-debug]-v{versionName}({versionCode}).apk`。当前项目未启用 ABI 拆分，因此 ABI 标识为 `universal`。

## 常见构建问题

如果资源合并提示 `ic_launcher.webp` 与 `ic_launcher.png` 或 `ic_launcher_round.webp` 与 `ic_launcher_round.png` 重复，说明旧版本残留的 WebP 图标仍位于 `app/src/main/res/mipmap-*` 目录。当前项目统一使用从游戏 APK 提取的 PNG 图标。请删除各 `mipmap-*` 目录中的 `ic_launcher.webp` 和 `ic_launcher_round.webp`，保留对应 PNG 文件后重新构建。覆盖解压项目文件不会自动删除旧文件，更新时建议替换整个 `app/src/main/res/mipmap-*` 目录。
