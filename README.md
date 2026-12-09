# NetworkDoctor · 网络测试工具箱（Android）

对标桌面版「网络测试工具箱 V9.2」的 42 个模块，在 Android 上重实现；优先使用 root 能力，
无 root 时所有 Root 功能明确降级。构建全部在 GitHub Actions 上完成，本地不需要安装 SDK。

## 构建

```
# 在 GitHub Actions 中自动构建（推荐）
Actions → Android CI → 下载 artifact：NetworkDoctor-debug / NetworkDoctor-release
```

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
