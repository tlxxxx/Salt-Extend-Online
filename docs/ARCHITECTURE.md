# 架构与生命周期（QQ 音乐单平台）

## 模块地图

| 路径 | 职责 |
| --- | --- |
| `core/` | 曲目身份、歌词选择和发布策略，JDK 17 独立测试 |
| `ExperimentalPlugin.java` | 装配 QQ 登录、页面、设置、播放运行时及停用清理 |
| `auth/` | QQ 扫码／临时 Edge 网页登录／Cookie 导入、账号校验、DPAPI 保存 |
| `qqmusic/` | QQ `musicu.fcg` 连接、歌曲详情、vkey、音质选择、歌词 |
| `library/` | QQ 发现、搜索、歌单、分页缓存、收藏与一次性播放意图 |
| `net/` | 有期限可取消请求、固定目标 HTTPS、受限 JSON、代理 |
| `transport/` | 私有 loopback Range 服务、租约、分段磁盘缓存 |
| `host/` | 宿主指纹、可逆流 Hook、原生队列、封面、歌词与媒体身份 |
| `ui/` 与 `plugin/src/main/kotlin/` | Native Compose 展示、封面加载、用户动作边界 |

## 连接层

`QqMusicHttp` 是唯一的 QQ 网关：

- `ct=24`、`cv=4747474`、`platform=yqq.json`、`g_tk=5381`，与 QMQ 对齐；
- 登录后附加 `uin`、`authst`、`tmeLoginType`，按 `qqmusic_key` 计算 `g_tk`；
- `req_0` 信封用于常规模块；搜索优先使用模块名信封，受限时回退网页搜索；
- 只允许固定 QQ 主机与路径，重定向、压缩编码和任意代理均被拒绝；
- 响应经 `BoundedJson` 解析，错误只暴露固定阶段／数值码。

## 数据流

```text
侧栏 QQ 音乐 -> NativeDesk -> LibraryController -> QqMusicCatalog -> QQ 列表 API
双击曲目 -> OnlinePlaybackController -> QqMusicClient -> vkey + Range 校验
         -> Salt1193DiagnosticRuntime -> 单曲会话 -> Salt 队列
全部播放 -> QqMusicCatalog.loadAll -> LazyPlaylistSession -> Salt 队列
```

## 维护约束

1. 上游 I/O 不持有页面或单曲会话的全局锁；撤销必须取消在途请求。
2. 页面快照不含媒体 URL、Cookie 或二维码文本日志。
3. 单曲、整单、续期和预加载共用同一套权限与完整音轨校验。
4. 临时文件只清理本次拥有的精确路径。
5. 新增带 `main` 的 `*Test.java` 必须进入 `scripts/contract-tests.json`。
