# Salt Extend Online · QQ 音乐

在 Salt Player 中登录 QQ 音乐，浏览、搜索、收藏歌单并沿用 Salt 原生播放队列、音效与歌词页。

本分支只保留 QQ 音乐接口。Bilibili、网易云、酷狗音乐、Apple Music、视频与自动换源已移除，代码按 QQ 单平台重新收敛。

## 功能

| 功能 | 说明 |
| --- | --- |
| QQ 音乐登录 | QQ 扫码、微信扫码、官方网页登录自动抓取 Cookie、Cookie 导入 |
| 会员状态 | 登录后按 320K / 母带实测权限显示绿钻、超级会员；全音质按账号实际权益使用 |

> 插件只使用当前账号本身已有的 QQ 音乐权益，不绕过会员、付费专辑或版权限制。无完整音轨权限时按 QMQ 回退 30 秒试听。
| 浏览与搜索 | 发现、每日推荐、猜你喜欢、我的歌单、订阅歌单、歌曲搜索 |
| 外部歌单导入 | 粘贴 QQ 音乐歌单链接或 ID，直接打开并沿用完整歌单、全部播放与保存功能 |
| 歌单管理 | 读取、收藏/订阅、添加歌曲到 QQ 音乐歌单 |
| 原生播放 | 双击播放、整单播放、插播与 Salt 歌单保存 |
| 逐字歌词 | QRC / LRC、翻译与逐字时间轴显示在 Salt 原生歌词页 |
| 音质 | 双击采用设置中的默认音质。右键歌曲选择「选择音质播放」可为该队列曲目指定音质，发生降级或试听回退时会提示 |
| 下载歌曲 | 右键歌曲选择「下载歌曲」并指定音质。完整音轨保存到用户目录的 `Downloads\Salt-Extend-Online`，已有同名文件会保留。所选音质没有完整音轨时提示失败 |
| 缓存 | 音频与封面分段缓存，可设置上限并后台清理 |
| 界面 | Salt 原生侧栏、内容页、账号菜单与设置页 |

## 连接方式

QQ 音乐请求统一走 `musicu.fcg` 的 `req_0` 信封，默认参数与 QMQ 对齐：

```text
ct=24, cv=4747474, platform=yqq.json,
uin, authst, g_tk=5381, format=json
```

搜索优先使用 QMQ 的模块名信封；受限时回退公开网页搜索接口。vkey、歌曲详情、歌词和歌单仍由固定白名单目标与可取消请求承载，不暴露 Cookie、音频地址或任意代理。

## 安装

1. 从 Releases 下载 `.spmod` 并导入 Salt 模组管理；
2. 启用模组并授予 `CLASS_TRANSFORM` 权限；
3. 重启 Salt，点击侧栏 QQ 音乐入口，登录后浏览。

点击「自动抓取 Cookie（官方登录）」后，在独立临时 Edge 中完成 QQ 音乐登录；插件会在登录过程中自动读取并验证 Cookie，无需手动复制粘贴，也不会读取日常浏览器资料。透明代理的 fake-IP（198.18.0.0/15）已放行，仍保留固定 QQ 目标和 TLS 主机名校验。

## 构建

需要 Python 3、JDK 25、PowerShell 和合法安装的 Salt：

```powershell
./scripts/setup-native-ui.ps1
./scripts/build-local.ps1 -SaltHome 'D:\path\to\Salt Player for Windows' -JdkHome 'C:\path\to\jdk25' -Experimental
```

输出位于 `plugin/build/libs/`。

## 许可

插件代码沿用原项目与上游参考实现的许可；QQ 音乐接口字段与 QMQ 的实现保持一致。第三方来源与许可见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
