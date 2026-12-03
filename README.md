# 电量桥（BatteryBridge）

把手机电量定时 POST 给本机运行的 AstrBot「电池电量」插件，替代 Termux 里那个容易被系统杀掉的 shell 循环。

## 它做什么

- 前台服务常驻，通知栏显示「电量桥」
- 每 120 秒读一次 `BatteryManager`，取电量、状态、健康、温度、电压、电流、库仑计
- 以 JSON 形式 POST 到 `http://127.0.0.1:8765/battery`（和 `termux-battery-status` 的字段一致）
- 开机自启

## 怎么编译

本机没有 Android SDK，用 GitHub Actions 编：

1. 新建一个 GitHub 仓库（公开私有都行）
2. 把本目录所有文件 push 上去
3. 进仓库 **Actions** 页，等 `build-apk` 跑完
4. 在运行记录的 **Artifacts** 里下载 `battery-bridge-apk`，解压得到 `app-debug.apk`
5. 传到手机安装（debug 签名，安装时允许「未知来源」）

## 装完要做的

1. 打开「电量桥」，点「启动推送」
2. 通知权限给一下（Android 13+）
3. 设置 → 应用 → 电量桥 → 电池 → **不限制**
4. 设置 → 应用 → 电量桥 → 允许自启动（部分厂商有）
5. 确认 AstrBot 插件在监听 `8765`

## 验证

手机上打开 `http://127.0.0.1:8765/battery`，能看到最新 JSON 就说明通了。

## 改参数

- 推送间隔：`BatteryService.java` 里的 `INTERVAL_SECONDS`
- 目标地址：同文件的 `ENDPOINT`
