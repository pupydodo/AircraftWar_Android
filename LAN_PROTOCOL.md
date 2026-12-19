# 局域网房间协议 v1

房主手机只在“开放房间”到退出或结算之间监听 TCP。游戏每局独立，端口由系统分配。房间在本地网络公开，采用明文传输，不提供身份验证或录像。仅在可信网络开房。

## 发现与连接

- [LanDiscovery](app/src/main/java/edu/hitsz/network/lan/LanDiscovery.java) 使用 Android NSD 注册 `_aircraftwar._tcp.`。实例名形如 `AW1-HARD-夜航小队`，TXT 属性为 `v=1` 和 `difficulty=HARD`。列表可直接展示名称与难度，点“加入”时再解析端口和局域网 IPv4 地址。重名时以系统返回的名称为准。
- [LanAddresses](app/src/main/java/edu/hitsz/network/lan/LanAddresses.java) 识别 Wi-Fi、以太网及常见热点接口。手动连接接收 `IPv4:端口`，无需 DNS。自动发现与手动连接共用后续握手。
- [LanServer](app/src/main/java/edu/hitsz/network/lan/LanServer.java) 每间房最多接受 12 条并发连接，含握手中的连接。房主不占连接名额。连接成功后应在 5 秒内发送 `JOIN`。
- [LanConnection](app/src/main/java/edu/hitsz/network/lan/LanConnection.java) 以 UTF-8 编码，一行一个 JSON 对象，行末为 LF，单条最多 64 KiB。约 5 秒没有出站消息时自动发送 `PING`，收到后自动回复 `PONG`。连续 15 秒没有收到完整消息或无法写出时会断开。业务层无需处理心跳。

## 观战

观众发送第一行，角色在本次连接中固定。

```json
{"type":"JOIN","version":1,"role":"SPECTATOR"}
```

房主回复握手结果。状态可以是 `WAITING`、`LIVE`、`PAUSED`。若有画面，房主会紧接着发送最新完整快照，暂停时新加入的观众也能看到暂停前的画面。

```json
{"type":"JOINED","version":1,"role":"SPECTATOR","name":"夜航小队","difficulty":"HARD","status":"LIVE"}
{"type":"FRAME","seq":15,"backgroundOffset":29,"score":10,"hp":270,"objects":[["BULLET_HERO",256,448],["MOB",120,170],["HERO",256,685]]}
```

| 房主消息 | 含义 |
| --- | --- |
| `FRAME` | 正整数 `seq` 在一局内递增，允许跳号。观众忽略过时帧。 |
| `PAUSE`、`RESUME` | 房主切到后台、回到前台。暂停时保留最后画面。 |
| `END` | 附带 `score`。房主阵亡后先送达最后一帧和最终得分，再关闭连接。 |
| `CLOSED` | 房主提前退出。观众不生成成绩。 |
| `ERROR` | 附带 `code`，拒绝请求并关闭该连接。 |

[BaseGame](app/src/main/java/edu/hitsz/application/BaseGame.java) 在游戏线程复制首帧、此后每两帧及阵亡帧，正常间隔约 80 ms。[HostRoom](app/src/main/java/edu/hitsz/application/HostRoom.java) 在后台编码。每个物体表示为 `[Sprite 枚举名, 中心 x, 中心 y]`，按实际绘制顺序排列，坐标系为 512 × 768，最多 1024 个物体且恰有一架英雄机。背景偏移范围为 0–767。每条连接可以合并待发送的连续快照，控制消息保持顺序。

[SpectateClient](app/src/main/java/edu/hitsz/network/SpectateClient.java) 解析消息并把回调投递到 Android 主线程。[SpectateView](app/src/main/java/edu/hitsz/application/SpectateView.java) 只用本机已有的贴图绘制，不能控制游戏或上传成绩。观众退出时关闭 TCP，房主更新人数。意外断线可重新加入仍在开放的房间。

## 接入第二名玩家

[LanRoom](app/src/main/java/edu/hitsz/network/lan/LanRoom.java) 已预留一个 `PLAYER` 席位。当前观战界面创建房间时传入 `null` 作为 `BattleHandler`，因此只接受观众。双人对战的计时、计分、胜负和页面仍由后续功能实现。

1. 对战页创建 `LanRoom` 时传入 `BattleHandler` 实现，复用房间发现与端口，无需另开监听器。
2. 第二名玩家使用 `LanConnection.connect(...)`，在 `onOpen` 中执行 `peer.send(LanRoom.join(LanRoom.Role.PLAYER))`。等到 `JOINED` 再发送对战消息。
3. 房主在 `onPlayerJoined(player)` 获取连接，在 `onPlayerMessage(player, message)` 接收以 `BATTLE_` 开头的消息，通过 `player.send(...)` 回传。回调只负责投递给对应线程，避免在连接线程阻塞或直接操作游戏对象。
4. `onPlayerLeft()` 通知玩家离开并释放席位。对战处理器决定中途退出的判定规则。观战快照仍只发给观众。

观众发送业务消息或玩家尝试发送房间控制消息会收到 `FORBIDDEN`。其他错误码有 `SPECTATE_ONLY`、`PLAYER_SLOT_TAKEN`、`INVALID_ROLE`、`INVALID_MESSAGE`、`VERSION_MISMATCH`。可运行 [LanRoomTest](app/src/test/java/edu/hitsz/network/lan/LanRoomTest.java) 查看握手、角色隔离与玩家离开后重新加入的完整示例。
