# 局域网房间协议（观战 v1，对战 v3）

房主手机只在开放观战或创建对战后监听 TCP，退出或结算时停止。游戏每局独立，端口由系统分配。房间在本地网络公开，采用明文传输，不提供身份验证或录像。仅在可信网络开房。

## 发现与连接

- [LanDiscovery](app/src/main/java/edu/hitsz/network/lan/LanDiscovery.java) 使用 Android NSD 注册 `_aircraftwar._tcp.`。观战实例名形如 `AW1-HARD-夜航小队`，TXT 属性为 `v=1` 和 `difficulty=HARD`。列表可直接展示名称与难度，点“加入”时再解析端口和局域网 IPv4 地址。重名时以系统返回的名称为准。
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

## 双人对战

[BattleActivity](app/src/main/java/edu/hitsz/application/BattleActivity.java) 复用 `HostRoom`、`RoomBrowser` 和局域网 TCP 传输。房主调用 [LanRoom.forBattle](app/src/main/java/edu/hitsz/network/lan/LanRoom.java)，传入实现 `LanRoom.BattleHandler` 的 [BattleSession](app/src/main/java/edu/hitsz/network/lan/BattleSession.java)。客机的 `BattleSession` 使用 `LanConnection.connect`。连接线程把消息按顺序送到主线程，两个游戏线程分别在本机执行 `Game.tick()` 和绘制。

两种房间采用同一个 DNS-SD 服务类型和难度属性。对战的 TXT 属性为 `v=3`，实例名以 `AW3B-` 开头，例如 `AW3B-HARD-星河对决`。旧版对战房不出现在列表中，直连时双方检查 JOIN 和 JOINED 的版本，不兼容时以 `VERSION_MISMATCH` 拒绝。列表按前缀筛选，手动直连同样检查角色。对战房只接受一名对手。收到开始信号后，房主停止发布房间。

### 从加入到结算

下表按典型的一局列出消息。每行独立编码，两个方向的状态更新可以交错。房主难度来自 `JOINED`，双方各自倒数 3 秒。消息中的 `host` 和 `guest` 始终指房主和加入者。

| 方向 | 消息示例 | 处理方式 |
| --- | --- | --- |
| 客机 → 房主 | `{"type":"JOIN","version":3,"role":"PLAYER"}` | 请求唯一的对手席位。 |
| 房主 → 客机 | `{"type":"JOINED","version":3,"role":"PLAYER","name":"星河对决","difficulty":"HARD","status":"WAITING"}` | 客机采用房主难度，保留自己的声音设置。 |
| 客机 → 房主 | `{"type":"BATTLE_READY"}` | 房主可以点击“开始对战”。 |
| 房主 → 客机 | `{"type":"BATTLE_START","duration":120}` | 房主选 60、120 或 180 秒。预备倒数 3 秒后开局。 |
| 房主 → 客机 | `{"type":"BATTLE_CLOCK","remaining":119}` | 剩余整秒向上取整，房主按单调时钟计算并广播。 |
| 任一方 → 对手 | `{"type":"BATTLE_STATE","score":120,"hp":260,"status":"ALIVE"}` | 更新对方比分栏，允许只扣血或回血。 |
| 房主 → 客机 | `{"type":"BATTLE_STATE","score":140,"hp":0,"status":"DEAD"}` | 房主先阵亡，锁定 140 分并继续接收客机状态。 |
| 客机 → 房主 | `{"type":"BATTLE_STATE","score":180,"hp":0,"status":"DEAD"}` | 客机也阵亡，锁定 180 分。双方顺序可以互换。 |
| 房主 → 客机 | `{"type":"BATTLE_RESULT","reason":"BOTH_DEAD","host":140,"guest":180}` | 客机核对两项锁定成绩。双方按本机视角显示胜负或平局，关闭连接。 |

得分为非负的 32 位整数，必须单调不减，可以为零。HP 必须为整数，存活（`ALIVE`）时为 1–300，阵亡（`DEAD`）时为 0。首帧及得分或 HP 变化时立即上报，存活期间每秒补发最近状态，暂停期间保持原值。重复的存活状态不触发界面刷新。阵亡帧一次性发送最终得分和零血量，随后停止上报，继续接收对手状态。阵亡后再发状态或 HP 与状态不符会中断对战。

### 到时结算

房主从开局信号起计算截止时刻，包含 3 秒预备倒数和所选时长。双方阵亡时立即按上表结算。否则由房主触发以下流程，即使房主先阵亡也继续计时。切入后台仅暂停本机游戏，比赛时钟继续走。

1. 房主到时显示 00:00，停止游戏线程并读取最后一帧。若状态变化，先发 `BATTLE_STATE`，再发 `{"type":"BATTLE_STOP"}`。
2. 客机收到停止消息后同样停机并补发最终变化，再发 `{"type":"BATTLE_STOPPED"}`。已阵亡者不再发状态。两端停机时刻可能相差一次单向网络延迟。
3. 房主在收到确认前继续处理客机在途状态。TCP 保证同方向消息有序，确认到达后房主发送 `{"type":"BATTLE_RESULT","reason":"TIME_UP","host":140,"guest":180}`。客机核对结束原因与双方最终分数。双方保留各自实际 HP，只按得分判定胜负，同分平局。

不传坐标、操作或画面。房主不代算客机得分，请在可信局域网使用。对手提前离开时，开局前可换人，开局后中断对战。分数回退、已阵亡后继续改分或结算数据矛盾会中断本局。握手、客机等待房主时钟、停止确认和结算等待各限 10 秒。超时或断线不判胜负。

### 角色与错误

- 观战房拒绝玩家时返回 `SPECTATE_ONLY`，对战房拒绝观众时返回 `BATTLE_ONLY`。已有对手时拒绝第三人并返回 `PLAYER_SLOT_TAKEN`。
- 观众发送业务消息或玩家伪造房间控制消息会收到 `FORBIDDEN`。其他握手错误有 `INVALID_ROLE`、`INVALID_MESSAGE` 和 `VERSION_MISMATCH`。
- [LanRoomTest](app/src/test/java/edu/hitsz/network/lan/LanRoomTest.java) 验证握手与角色隔离。[BattleSessionTest](app/src/test/java/edu/hitsz/network/lan/BattleSessionTest.java) 通过真实 TCP 回环检查状态消息、周期补发、回血、旧版拒绝、双方结束顺序、平局、断线和重新入座。
