# 飞机大战通信协议

Android 客户端与独立 Java 服务端使用 UTF-8 JSON。以下仅连接检查已实现，排行榜和竞技消息为后续开发约定。

## 连接检查（Step 1）

模拟器请求 `GET http://10.0.2.2:18085/api/health`。电脑本机使用 `127.0.0.1`。成功响应为 HTTP 200。

```json
{"service":"aircraftwar","status":"ok"}
```

只有服务名和状态都匹配才显示成功。请求超时、无法连接、非成功响应或响应格式错误时提示重试。检查由用户手动发起，单机模式不依赖服务端。

## 在线排行榜（计划 Step 2–3）

| 请求 | 用途 |
| --- | --- |
| `POST /api/ranks` | 上传成绩，返回含服务端生成的 `id` 和 `createdAt` 的记录 |
| `GET /api/ranks?difficulty=EASY` | 按难度查询，按得分降序返回记录数组，无记录时返回 `[]` |

上传示例

```json
{"playerName":"小明","difficulty":"EASY","score":980,"duration":72}
```

难度沿用 Android 的 `EASY`、`NORMAL`、`HARD`。昵称不能为空，得分和时长为非负整数。`duration` 表示实际游戏秒数，和本地榜的结束时间戳分开记录。`createdAt` 为服务端接收成绩时的 Unix 毫秒时间戳。

## 双人限时竞技（计划 Step 4–9）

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
