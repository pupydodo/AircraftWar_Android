# 实验五联调与验收

测试基线为本地提交 `1dba86b`。Step 8 的新增测试在 `androidTest` 内，运行正式游戏无需开启测试选项。

## 现场演示

两台手机安装同一份 Debug APK，连接同一个允许设备互访的 Wi-Fi 或热点。Android 17 首次联网时允许本地网络访问。提前确认双方可以看到对方，或记下房主当次显示的直连地址。

| 顺序 | 操作 | 验收现象 |
| --- | --- | --- |
| 1. 限时对战 | A 选择简单模式并创建对战。B 加入，A 选 60 秒并开始。 | 预备 3 秒后，两端显示 01:00。自己的得分和 HP 应对应另一端的对手栏。分别展示只掉血、回血、加分。 |
| 2. 时间到 | 尽量保证至少一方活到 00:00。 | 两方显示“时间到”，最终分数互相对应，存活者保留真实 HP。只比较得分，同分平局。 |
| 3. 提前结算 | 新开困难模式 180 秒。一方主动碰撞，另一方继续射击。 | 先阵亡者 0 HP，得分锁定，仍能看到对手状态和倒计时。双方阵亡立即结算。 |
| 4. 断线 | 新开一局，在对局中让一方退出。 | 对方提示“对战已中断”，不判胜负。房主能重新开房。 |
| 5. 观战 | A 点“局域网开房”，B 点“局域网观战”。A 开始游戏、切后台再恢复。 | B 能看见画面和暂停提示，不能控制飞机。结束后最终分数与 A 相同。 |
| 6. 榜单 | 启动电脑服务，两台设备保存同一个在线榜地址。A 完成单机局，分别本地保存和上传。B 选择相同难度，打开在线榜刷新。 | B 看到相同昵称、得分和时长，本地榜保持独立。停服后仍可进行单机游戏。 |

对战、观战的端口每次开房动态分配。在线榜使用电脑的固定 HTTP 端口，默认 18085。对战结果不写入榜单。具体启动方式见 [README](README.md)。

## 答辩时需要讲清的设计

- **分工和架构**　两台手机分别运行游戏逻辑。对战由房主手机承担 TCP 服务端职责，独立 Spring Boot 进程提供 HTTP 在线榜和 SQLite 持久化。原设计中的独立 WebSocket 对战服务未启用。若老师要求对战也必须由独立 Java 进程中转，需要单独确认。
- **同步**　`BaseGame.reportBattleState` 在渲染线程复制分数与 HP。主线程串行更新页面和 `BattleSession`，套接字后台收发。对战只发玩家状态，观战才发完整快照。掉血、回血、得分变化立即发送，存活时每秒补发一次。
- **计时与结算**　`BattleSession.tickClock` 依据房主单调时钟计算剩余秒数。到时双方先停机取最终状态，客机确认后房主结算。TCP 同向有序，确认前的最后一帧会被计入。客机实际停机可能晚一个单向网络延迟。双方都阵亡时可提前结算。
- **边界**　双方独立计分，服务端没有逐帧验算。HTTP 和房间 TCP 使用明文，无身份认证，只适合可信局域网。详见[房间协议](LAN_PROTOCOL.md)和[在线榜协议](server/PROTOCOL.md)。

## 联调记录

设备为 Android 17（API 37）Pixel 7 只读模拟器。采用系统开发者选项的模拟辅助显示屏，两套 Activity 同时在前台，各自运行游戏线程。测试通过页面上展示的地址建立真实 TCP 连接。以下分数取自实际对局，随机敌机和道具会让复测数值变化。

| 场景 | 实测记录 |
| --- | --- |
| 简单 60 秒 | 剩余 31 秒，两端一致显示房主 90 分、300 HP，客机 210 分、270 HP。时间到，房主 250 分、300 HP，客机 370 分、100 HP，客机胜。 |
| 困难 180 秒 | 开局约 56 秒后双方阵亡，房主 610 分、客机 420 分，两端均显示 0 HP，房主胜。 |
| 退出与再开房 | 120 秒局中客机退出，房主收到中断提示并成功回到创建对战页面。 |
| 阵亡锁分复测 | 剩余 02:05，房主 380 分、0 HP，客机 930 分、70 HP。最终比分 380 比 990。 |
| 观战 | 观众通过房间地址加入并进入实时画面。困难模式，房主游戏时长 51 秒，双方最终都显示 630 分。 |
| 单机及上传 | 困难模式自然结束，昵称 Lab8Fly，540 分、44 秒。核对本机 SQLite 后从结算页上传，并点击“再玩一局”。Spring Boot 内存数据库中仅有该条困难模式记录。 |
| 跨实例在线榜 | 关闭第一个只读实例，再启动同一 Pixel 7 AVD 的第二个只读实例。确认本地榜没有 Lab8Fly，再从主菜单进入困难模式在线榜，读到 Lab8Fly，540 分、44 秒。两个实例先后通过电脑 WLAN 地址访问同一个临时服务。 |

**测试范围**　Debug APK 与 Android 测试 APK 构建成功。客户端 30 项本地测试、服务端 17 项测试全部通过。[Step 8 测试类](app/src/androidTest/java/edu/hitsz/application/LabAcceptanceTest.java) 中的 6 项分别跑通，包含双屏 4 项、单机上传和独立实例回读。在线榜使用临时内存 SQLite，已停服。模拟器曾出现系统界面无响应提示，且刚启动时要等待 Wi-Fi 获取地址。测试采用界面控件和网络消息断言，没有覆盖真机触摸和 Wi-Fi 跨机传输。游戏中的随机碰撞会影响结束方式和时长。

## 复测方法

在仓库根目录的 PowerShell 中运行。先确保使用项目要求的 JDK 和 Android SDK，`adb` 位于 PATH 中。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
.\gradlew.bat -p server test
```

### 双屏对战和观战

[LabAcceptanceTest](app/src/androidTest/java/edu/hitsz/application/LabAcceptanceTest.java) 只在传入 `lab8=yes` 时运行。请使用一次性模拟器，测试会开房、修改游戏偏好，榜单测试还会写入测试成绩。先让模拟器连接 AndroidWifi，允许本地网络访问。在开发者选项中启用一个模拟辅助显示屏（本次为 600 × 1000、240 dpi），验证两个显示屏都能正常启动页面。

```powershell
$device = 'emulator-5580'  # 用 adb devices 的实际编号
$runner = 'edu.hitsz.aircraftwar.test/androidx.test.runner.AndroidJUnitRunner'
$test = 'edu.hitsz.application.LabAcceptanceTest'
adb -s $device install -r -t app/build/outputs/apk/debug/app-debug.apk
adb -s $device install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s $device shell am instrument -w -e lab8 yes -e class $test $runner
adb -s $device logcat -d -s Lab8:I
```

未传入在线榜参数时，实际执行限时、双方阵亡、退出重开、观战四项，另外两项按条件跳过。可以用 `-e class "$test#fullBattle"` 单独选择时间到用例。游戏按真实时间推进，未改写生命值和得分。若随机对局没有触发预期条件，请核对实际结束原因并复测。双屏测试后关闭辅助显示屏。

### 分开验证在线榜写入与读取

1. 使用临时数据库启动服务，保持进程不退出。在项目根目录执行 `.\gradlew.bat -p server run --args="--spring.profiles.active=lan --spring.datasource.url=jdbc:sqlite::memory:"`。确认防火墙仅向可信网络开放。停止进程后临时数据会消失。
2. 两个干净的测试实例均安装上述 APK 并授予本地网络权限。在另一终端定义和上面相同的 `$runner` 和 `$test`。将下方地址与实例编号替换成自己的。可先关闭 A 再启动 B，期间保持服务运行。
3. 先执行 A 的命令。用 A 日志里的实际分数更新 `$score`，再执行 B 的命令。使用未重复的测试昵称。B 将检查本地没有这个昵称，再切换到困难模式在线榜核对。

```powershell
$server = '192.168.1.20:18085'
$player = 'Lab8Fly'
adb -s emulator-5580 shell am instrument -w -e lab8 yes -e testServer $server -e player $player -e class "$test#playSaveUploadAndReplay" $runner
adb -s emulator-5580 logcat -d -s Lab8:I
$score = 540  # 替换为 A 实际得分
adb -s emulator-5582 shell am instrument -w -e lab8 yes -e testServer $server -e player $player -e score $score -e class "$test#readOtherDeviceScore" $runner
```

## 真机待验

- [ ] 两台真机互换房主，验证自动发现、同名房间筛选与地址直连，检查不同屏幕上的触摸和比分栏。
- [ ] 同一 Wi-Fi 及手机热点各跑一局，测试网络抖动、断网、锁屏再恢复，记录中断提示和回收情况。
- [ ] 两台真机分别上传并刷新同一电脑的在线榜，验证拒绝本地网络权限后的提示及重新授权。
- [ ] 对照课程要求确认独立服务器的适用范围，保留真机双方结算截图。
