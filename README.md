# AircraftWar2026

飞机大战的 Android 移植版。使用 Java 和原生 `SurfaceView`，在游戏画面中拖动手指控制英雄机，射击自动进行。首次启动默认简单模式，也可以选择普通或困难。三档难度分别保存本地排行榜。

上游游戏规则和素材来自 [AircraftWar-base 的 cbe0482](https://github.com/pupydodo/AircraftWar-base/tree/cbe0482bcb51eee26a0fe37e584b07b4f5a88cec)。

## 构建与运行

用 Android Studio 打开本目录。项目使用 API 37.0 编译和定向，最低支持 Android 11（API 30）。构建需要 JDK 17 或以上、Android SDK Platform 37.0、Build Tools 36.0.0。也可以在 PowerShell 中构建。

```powershell
.\gradlew.bat :app:assembleDebug
```

APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。连接已启用调试的设备或启动模拟器后，可以用 Gradle 安装。

```powershell
.\gradlew.bat :app:installDebug
```

## 实验五 · 测试服务器连接

`server` 是独立的 Spring Boot 工程，复用仓库中的 Gradle Wrapper。在仓库根目录打开 PowerShell，运行以下命令。首次构建需要联网下载依赖。

```powershell
.\gradlew.bat -p server test
.\gradlew.bat -p server run
```

保持服务端运行。在另一个终端执行 `Invoke-RestMethod http://127.0.0.1:18085/api/health`，应返回 `service=aircraftwar` 和 `status=ok`。

启动 Android Studio 模拟器，安装 Debug 版，在主菜单点击“测试服务器连接”。Android 17（API 37）及以上首次测试时，系统会请求本地网络访问权限，弹窗中可能显示为“附近的设备”。拒绝后仍可玩单机，允许后可继续测试。

出现“连接成功”后，在服务端终端按 Ctrl+C 停服，再点击测试应提示“连接失败”。重启服务端后可以直接重试。

服务端仅监听本机。模拟器通过 `10.0.2.2` 访问电脑，两种构建类型都只为该地址放行明文 HTTP。Release 版不显示测试按钮。当前配置用于模拟器联调，尚不支持局域网真机。参见[实验五通信协议](server/PROTOCOL.md)。

## 实验五 · 上传成绩与查看在线榜

1. 按上面的命令启动服务端。在模拟器 A 选择难度，完成一局并输入昵称。
2. “保存到本地”只写本机 SQLite。“上传到在线榜”会发送昵称、难度、得分和游戏时长。可任选一项或分别操作，首次成功后本局昵称锁定。游戏时长按前台游戏画面运行的整秒计算，暂停期间不计时。
3. 上传成功后，结算页自动切换到在线榜。模拟器 B 选择相同难度，进入“得分排行榜”，点“在线榜”或“刷新”即可查看。在线榜只读，本地榜仍可删除记录。
4. 如果连接中断，仍能在结算页保存本地成绩。恢复连接后，先刷新在线榜确认成绩是否已入库，再决定是否重试。每次成功的 POST 都会新增记录，离开结算页不会自动补传。

## 实验五 · 在线排行榜服务端

用上面的 Gradle 命令启动服务端后，SQLite 会在 `server/leaderboard.db` 自动建表。重启后沿用原数据。数据库文件不纳入 Git，自动化测试使用独立的内存数据库。

在另一个 PowerShell 终端运行以下示例。第一条请求会在开发数据库中新增一条成绩，第二条查询简单难度的榜单。

```powershell
$url = 'http://127.0.0.1:18085/api/ranks'
$json = @{ playerName = '小明'; difficulty = 'EASY'; score = 980; duration = 72 } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri $url -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($json))
Invoke-RestMethod -Uri "$($url)?difficulty=EASY"
```

服务器按得分降序返回同一难度的所有记录，同分时先提交的排在前面。

## 移植说明

- `Game` 每 40 ms 更新一次独立的游戏实例。保留敌机工厂、射击策略、道具观察者和难度模板。
- `BaseGame` 使用独立绘制线程，将 512 × 768 的游戏坐标等比例缩放到可用区域，把触摸位置映射回游戏坐标。应用进入后台时暂停当前对局，回到前台继续。
- `MainActivity` 负责菜单，用显式 `Intent` 将难度和声音设置传给 `GameActivity`。`GameActivity` 负责游戏和结算，两处排行榜共用应用私有 SQLite 数据库。
- `GameAudio` 使用 `MediaPlayer` 播放普通和 Boss 背景音乐，使用 `SoundPool` 播放命中、拾取道具和游戏结束等短音效。
