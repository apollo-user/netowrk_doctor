# NetworkDoctor · 网络测试工具箱（Android）

对标桌面版「网络测试工具箱 V9.2」的 42 个模块，在 Android 上重实现；优先使用 root 能力，
无 root 时所有 Root 功能明确降级。构建全部在 GitHub Actions 上完成，本地不需要安装 SDK。

## 更新日志

### v1.0.4（2026-12-09）
- **修复闪退**：网络健康「开始检测」时崩溃 `IndexOutOfBoundsException: Index 1 out of bounds for length 1`。
  根因：`RadarChart` 里 `min(labels.size, values.size).coerceAtLeast(3)` 把维度数强行抬到 3，
  而检测是逐项追加结果，第 1、2 项时列表长度不足 → `values[i]` 越界。现改为维度 <3 时渲染占位文案。
- **新增崩溃日志落盘**：全局 `UncaughtExceptionHandler` 把堆栈写到 `cache/crash/crash_<时间>.txt`，
  release 包也能拿到完整堆栈；「系统设置 → 崩溃日志」可直接分享最近一次，无需再开 logcat。

### v1.0.3（2026-12-09）
- **修复**：顶栏与 Android 状态栏重叠。`targetSdk 35` 在 Android 15+ 强制 edge-to-edge，原实现未处理 insets；
  现在窗口底色铺满全屏（状态栏/导航栏区域仍是深色底），内容统一用 `WindowInsets.safeDrawing` 避让，
  并在 `MainActivity` 显式 `setDecorFitsSystemWindows(false)` + 状态栏浅色图标。

### v1.0.2（2026-12-09）
- **高刷新率适配**：`MainActivity` 在 `setContent` 前主动设置 `preferredDisplayModeId` 为屏幕支持的最高刷新率模式。国产 ROM（小米/OPPO/vivo）默认把非游戏类应用钉在 60Hz，不显式申请就拿不到 120Hz。
- **新增帧率探针**：系统设置 → 「显示与性能」，可看屏幕刷新率与实测平均/最低 fps，用来区分「高刷没生效」和「单帧太重」。
- 显式声明 `android:hardwareAccelerated="true"`。

### v1.0.1（2026-12-09）
- **修复**：手机竖屏下侧边栏只能点按钮打开 → 改用 Material3 `ModalNavigationDrawer`，支持**从屏幕左缘右滑拉出**、右滑关闭、返回键关闭。
- **修复**：滚动与切页卡顿 —— 去掉 `LogPanel`/`TableView` 内部与外层 `ToolScreen` 的**同向嵌套滚动容器**（嵌套 scroll 会显著抬高每帧测量成本并干扰手势分发），改为只渲染有限行并提示"导出查看全部"。
- **提示**：debug 包（10 MB，带调试符号、可调试）在 Compose 下明显比 release 慢，日常请装 **release** 包。

## 构建

CI 状态：**已通过**（run `48334371458`，commit `f30da80`），产物 `NetworkDoctor-debug-1.0.0.apk`（10 MB）
与 `NetworkDoctor-release-1.0.0.apk`（7.2 MB）。

```
# 在 GitHub Actions 中自动构建（推荐）
Actions → Android CI → 下载 artifact：NetworkDoctor-debug / NetworkDoctor-release
```

构建链路要点（踩过的坑，勿改回去）：

| 坑 | 现象 | 处理 |
|---|---|---|
| 仓库是 SHA-256 对象格式 | `actions/checkout` 报 `couldn't find remote ref <sha256>` | 改用按分支 `git clone --depth 1` |
| `android-actions/setup-android@v3` | `Failed to find package 'tools'`（cmdline-tools 16 已移除该包） | 直接用 runner 预装 SDK 的 sdkmanager |
| token 缺 `workflow` scope | workflow 文件推不上去（403） | token 需 Workflows: Read and write |

本地构建（可选，需要自备 JDK 21 + Android SDK 35）：

```
gradle :app:assembleDebug
```

## 设计要点

- Kotlin + Jetpack Compose (Material 3)，`minSdk 26 / targetSdk 35`
- 响应式双形态：平板/横屏保留「左侧分组侧栏 + 多面板」，手机竖屏退化为抽屉 + 单列
- 图表全部 Compose Canvas 自绘（RTT / 吞吐 / 雷达 / 柱状 / 仪表）
- 数据只存本机（SharedPreferences + cache/exports），无遥测、无后台上报
- root 通道：直接对接 `su`，所有调用带超时，失败即降级

## 模块清单

见 [docs/MODULES.md](docs/MODULES.md)。

## 合规声明

- 摄像头模块仅做厂商指纹识别与「已知凭据」RTSP 预览，**不包含**批量改密/固件升级/授权爆破。
- 配置生成器只生成 CLI 文本，不连接设备、不下发配置。
- 防火墙模块对写操作二次确认，仅操作用户自己的设备。

## 许可

仅内部测试使用。
