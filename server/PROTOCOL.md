# 飞机大战通信协议

Android 客户端与独立 Java 服务端使用 UTF-8 JSON。已实现连接检查和在线排行榜。当前[局域网双人对战和观战](../LAN_PROTOCOL.md)由手机直接通信。Step 5–6 由房主手机通过 TCP 同步得分、HP 和存活状态，并统一计时、核对最终成绩，独立 Java 服务端仍只负责 HTTP 接口。

## 局域网部署和地址选择（Step 7）

默认监听 `127.0.0.1:18085`。指定 `--spring.profiles.active=lan` 后监听 `0.0.0.0:18085`。通过 Spring Boot 的 `--server.address` 和 `--server.port` 可覆盖绑定地址与端口。两种模式共用相同的 SQLite 数据库和 HTTP 接口。

Android 主菜单“在线榜服务器设置”按设备保存 `IPv4:端口`。默认使用 `10.0.2.2:18085`，真机填写电脑实际地址。仅接受私有或链路本地 IPv4 和 1–65535 端口，拒绝域名、路径和公网地址。连接检查使用输入框中的候选地址，上传与查询使用已保存地址。

Android 网络安全配置在应用级允许明文 HTTP，动态地址限制由 `ServerAddress` 执行。在线榜客户端不使用代理、不跟随重定向、不自动重试上传。只在可信网络使用。对战和观战 TCP 房间不依赖该配置。

## 连接检查（Step 1）

模拟器请求 `GET http://10.0.2.2:18085/api/health`。电脑本机使用 `127.0.0.1`。成功响应为 HTTP 200。

```json
{"service":"aircraftwar","status":"ok"}
```

只有服务名和状态都匹配才显示成功。请求超时、无法连接、非成功响应或响应格式错误时提示重试。检查由用户手动发起，单机模式不依赖服务端。

## 在线排行榜（Step 2–3）

结算页手动上传成绩。主菜单和结算页都可以切换本地榜与在线榜，在线榜按当前难度查询。只在用户请求上传或查看时联网。

| 请求 | 用途 |
| --- | --- |
| `POST /api/ranks` | 每次提交新增一条记录，返回 HTTP 201 和含服务端生成的 `id`、`createdAt` 的记录 |
| `GET /api/ranks?difficulty=EASY` | 返回 HTTP 200 和指定难度的成绩数组。得分高的在前，同分时按 `id` 升序，无记录时返回 `[]` |

上传时使用 `Content-Type: application/json`，以下四个字段均为必填项。

```json
{"playerName":"小明","difficulty":"EASY","score":980,"duration":72}
```

难度沿用 Android 的 `EASY`、`NORMAL`、`HARD`。昵称是去除首尾空白后非空的字符串，得分和时长为非负的 32 位整数。`duration` 表示实际游戏秒数，和本地榜的结束时间戳分开记录。缺少字段、类型错误、难度无效或查询时未指定难度会返回 HTTP 400。

上传成功后返回如下格式的对象。查询时数组中的每条记录也使用此格式。`createdAt` 是服务器接收成绩时的 Unix 毫秒时间戳。

```json
{"id":1,"playerName":"小明","difficulty":"EASY","score":980,"duration":72,"createdAt":1797412563346}
```

## 原 WebSocket 设计（未启用，供对照）

模拟器连接 `ws://10.0.2.2:18085/ws/battle`。每条 WebSocket 文本消息携带一个 JSON 对象，以 `type` 区分用途。服务端通过连接识别玩家。

| 消息 | 方向 | 主要字段或行为 |
| --- | --- | --- |
| `CREATE_ROOM` | 客户端 → 服务端 | `playerName`、`difficulty` |
| `JOIN_ROOM` | 客户端 → 服务端 | `playerName`、`roomId` |
| `ROOM_UPDATE` | 服务端 → 双方 | 房间号、玩家列表及等待状态 |
| `START` | 服务端 → 双方 | `matchId`、`difficulty`、倒计时秒数 `duration` |
| `STATE` | 客户端 → 服务端 → 对手 | `matchId`、`score`、`hp`、`status` |
| `DEAD` | 客户端 → 服务端 → 对手 | 上报阵亡及最终得分，锁定该玩家成绩 |
| `RESULT` | 服务端 → 双方 | 双方最终得分、胜者或平局、结束原因 |
| `LEAVE` | 客户端 → 服务端 | 离开房间 |
| `ERROR` | 服务端 → 客户端 | 错误码及说明 |

双方独立运行游戏。客户端周期性上报状态，不传输敌机和子弹坐标。拟由服务端统一计时，双方都阵亡时提前结算，否则到时结算。单方阵亡后仍接收对手状态。具体时限和断线判定留到对战阶段确定。
