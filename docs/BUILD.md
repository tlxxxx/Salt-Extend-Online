# 构建与验证

## 依赖

- Python 3、PowerShell、JDK 25；
- 合法安装的 Salt Player for Windows 1.19.3；
- Kotlin / Compose 编译器由 `scripts/setup-native-ui.ps1` 按 `scripts/kotlin-ui-toolchain.json` 下载并校验。

## 无宿主校验

```powershell
python scripts/verify-project.py
```

检查插件元数据、设置 JSON、契约测试清单和离线源文件；不需要 Salt。

## 完整构建

```powershell
./scripts/setup-native-ui.ps1
./scripts/build-local.ps1 -SaltHome 'D:\path\to\Salt Player for Windows' -JdkHome 'C:\path\to\jdk25' -Experimental
```

输出：`plugin/build/libs/plugin-*.spmod`。省略 `-Experimental` 得到宿主检查包。

## 当前契约测试

`scripts/contract-tests.json` 登记以下契约测试。

- `QqMusicContractTest` 检查歌曲、歌单、音质、完整音轨、vkey、封面和队列音质持久化。
- `QqMusicLyricsContractTest` 检查 QRC、LRC、翻译和边界情况。
- `QqMusicQrContractTest` 检查 QQ 扫码、OAuth、Cookie 和会话。
- `MediaDownloadContractTest` 检查分段写入、同名文件保留、错误响应和取消清理。

全部使用合成 HTTP fixture，不访问真实账号或平台媒体。
