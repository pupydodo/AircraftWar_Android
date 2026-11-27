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

## 移植说明

- `Game` 每 40 ms 更新一次独立的游戏实例。保留敌机工厂、射击策略、道具观察者和难度模板。
- `BaseGame` 使用独立绘制线程，将 512 × 768 的游戏坐标等比例缩放到可用区域，把触摸位置映射回游戏坐标。应用进入后台时暂停当前对局，回到前台继续。
- `MainActivity` 负责菜单，用显式 `Intent` 将难度和声音设置传给 `GameActivity`。`GameActivity` 负责游戏和结算，两处排行榜共用应用私有 SQLite 数据库。
- `GameAudio` 使用 `MediaPlayer` 播放普通和 Boss 背景音乐，使用 `SoundPool` 播放命中、拾取道具和游戏结束等短音效。
