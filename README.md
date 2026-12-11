# NetworkDoctor · 网络测试工具箱（Android）

对标桌面版「网络测试工具箱 V9.2」的 42 个模块，在 Android 上重实现；优先使用 root 能力，
无 root 时所有 Root 功能明确降级。构建全部在 GitHub Actions 上完成，本地不需要安装 SDK。

## 更新日志

### v1.1.1（2026-12-11）
- **DNS 跑分去掉全部海外节点**（Cloudflare / Google / Quad9）：实测在本网络 DoH/DoT 被重置或超时，留着只会产生 0 分噪声。
- 保留国内 10 个：UDP 5 个（阿里 223.5.5.5 / 阿里备 223.6.6.6 / 腾讯 119.29.29.29 / 百度 180.76.76.76 / 114）、
  DoH 3 个（阿里 / 腾讯 doh.pub / 360）、DoT 2 个（阿里 dns.alidns.com / 腾讯 dot.pub）。
- **新增「运营商 DNS(当前)」条目**：从所选网卡实际下发的 DNS 自动生成，可直接对照「你现在用的」与公共 DNS 谁快。

### v1.1.0（2026-12-11）
- **新增「DNS 跑分」模块**（网络分析组）：对 17 个公共 DNS 实测「UDP 53 / DoH / DoT」三种协议，
  用 10 个常见电商/游戏域名（淘宝、京东、拼多多、支付宝、小米、LOL、DNF、网易游戏、B站、Steam）
  逐个解析，统计成功率、平均/P50/P90 延迟、抖动，并给出 0-100 综合分。
  - 协议实现全部手写，零第三方依赖：UDP 裸报文、DoH（RFC 8484 POST）、DoT（RFC 7858 + 2 字节长度前缀）。
  - 打分口径：`成功率 50% + 平均延迟 35% + 抖动 15%`，延迟按 500ms、抖动按 200ms 封顶。
  - 支持协议筛选（全部/UDP/DoH/DoT）、每域名 1-3 轮、超时配置、开始/停止、排名条形图、明细表与 CSV/JSON/HTML 导出。
  - 本机实测（2026-12-11）：UDP 7 个全部 rcode=0（1~3.5ms）；DoH 阿里 190ms / 360 149ms / 腾讯 2274ms；
    DoT 阿里 180ms / 腾讯 221ms；**Cloudflare 与 Google 的 DoH/DoT 在本网络被重置或超时**，故在名称上标注「(海外)」。

### v1.0.9（2026-12-10）
- **外网测速改为 Speedtest.net 节点（默认）**，不再依赖镜像站当主力。
  - 官方 Ookla SDK 是**商业授权**（需 license key，且不从公开仓库分发，`developer.ookla.com` 在开发机不可达），
    无法编入公开构建；改为按其**公开协议**实现，等价于 speedtest-cli 的做法，不需要 key。
  - 流程：`speedtest.net/api/js/servers` 拉服务器列表 → 按 `distance` 选最近 → TCP 延迟 →
    循环下载 `random4000x4000.jpg` 10 秒 → 反复 POST `upload.php` 10 秒（body 大小按实测速率自适应，避免慢上行被单个大请求卡死）。
  - 本机实测（2026-12-10）：服务器列表 HTTP 200；下载 HTTP 200 返回真实图片流；上传 HTTP 200 成功回显字节数。
  - 界面新增三选一：**Speedtest.net / 国内镜像 / 自定义 URL**；镜像源（腾讯云/中科大/华为云）保留为备用。
- 说明：`fr.bmartel:jspeedtest` 虽在 Maven Central，但它只是通用 HTTP/FTP 吞吐测量，**不含 Speedtest 服务器选择与协议**，因此没有采用。

### v1.0.8（2026-12-10）
- **修复国内测速节点全部不可用**（本机实测定位）：
  - `test.ustc.edu.cn/backend/garbage.php` → **HTTP 500 + `not ustc`**，只对校内 IP 放行；
  - `test.nju.edu.cn/backend/...` → **HTTP 200 但返回反爬 HTML**（"Making sure you're not a bot!"），
    原代码把 3 KB 挑战页当流量，所以下行永远测不出来。
- 节点改为**实测可用**的国内镜像大文件，并用 HTTP `Range` 精确取 N MB（不再白下整包）：
  | 节点 | 地址 | 实测 |
  |---|---|---|
  | 腾讯云镜像（默认） | `mirrors.cloud.tencent.com/ubuntu/ls-lR.gz` | 16.8 MB/s |
  | 中科大镜像 | `mirrors.ustc.edu.cn/ubuntu-releases/22.04/…iso` | 8.4 MB/s |
  | 华为云镜像 | `mirrors.huaweicloud.com/ubuntu/ls-lR.gz` | 4.5 MB/s |
  | Cloudflare（国际） | `speed.cloudflare.com/__down` + `/__up` | 唯一支持上行 |
- 下载端新增**反爬页识别**：首字节是 `<` 判为无效并自动换下一个候选地址。
- 国内镜像站没有上传接口，选国内节点时**只测下行**并在日志里说明；要测上行请切 Cloudflare。

### v1.0.7（2026-12-10）
- **默认网段改为跟随所选网卡**：不再写死 `192.168.1.0/24`。`NetIfaces` 现在从 `LinkProperties` 取 IPv4 的
  `prefixLength`，按真实掩码推导网段（`IfaceStore.cidr`），所以手机热点 `/24`、企业网 `/23`、`/25` 都能算对。
- 受影响入口：主机发现、IP 冲突检测、摄像头扫描（默认扫描网段）、端口扫描（默认目标=网关，其次本机 IP）、
  子网计算（默认填充所选网段）、巡检任务（默认目标=网关+首选 DNS）、会话测试（默认目标=网关，其次本机 IP）。
- 网卡无 IPv4（如纯 IPv6 / 未联网）时字段留空并显示占位提示，不再编造一个假网段。

### v1.0.6（2026-12-09）
- **全局网卡切换**：顶栏/侧栏新增网卡选择器（`IfaceChip`），枚举 `ConnectivityManager` 的可用网络并带出
  类型、接口名、IPv4、网关、DNS、是否计费。默认顺序按需求：**WLAN → 移动数据 → 以太网/其他 → VPN**。
- 所有「本机 IP / 网卡」相关页面统一跟随所选网卡：工作台、本机信息、网络健康、主机发现、端口扫描、
  IP 冲突检测、摄像头扫描、内网测速、IP 信息、协议分析、流量监控、路由表、一键排障、巡检、基线快照、网络服务。
- 默认扫描网段随所选网卡自动推导（主机发现 / IP 冲突 / 摄像头），切换网卡后自动重算。
- 内网测速的服务端支持绑定到所选网卡 IP（不再一律监听 0.0.0.0）。

### v1.0.5（2026-12-09）
- **长任务统一「二次点击取消 + 启动冷冻 1 秒」**：新增 `LongTask` 状态机（`ui/LongTask.kt`），
  已接入主机发现、端口扫描、IP 冲突检测、摄像头扫描、会话测试、巡检任务、网络健康、外网测速。
  主机发现此前只有「开始」没有「停止」，是本次主要修复项；冷冻 1 秒指启动后 1 秒内按钮不可再点，避免手抖连点把自己停掉。
- **测速节点改为国内免费源**：外网测速新增节点选择（中科大 / 南京大学 / Cloudflare / 自定义），
  **默认中科大**（LibreSpeed 后端：`garbage.php` 下载、`empty.php` 上传）；网络健康的速度项也从 Cloudflare 换成中科大。
  Cloudflare 在大陆常被限速甚至不可达，保留为「国际节点」备选。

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
