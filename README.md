<div align="center">

<img src="assets/icon.png" width="108" alt="Z60U Full AOD Icon" />

# Z60 Ultra 全屏低功耗神经线稿息屏
### Full-Screen Neural Line-Art Always-On Display for Nubia Z60 Ultra (`NX721J`)

[![Device](https://img.shields.io/badge/Device-Nubia%20Z60%20Ultra%20(NX721J)-1f6feb?style=flat-square)](#)
[![Panel](https://img.shields.io/badge/Panel-BOE%20RM692H0%20Non--LTPO%20OLED-0969da?style=flat-square)](docs/hardware_audit.md)
[![OS](https://img.shields.io/badge/OS-Android%2016%20%2F%20NebulaAIOS%202.0-2da44e?style=flat-square)](#)
[![Root](https://img.shields.io/badge/Persistence-KernelSU-8250df?style=flat-square)](#)
[![Engine](https://img.shields.io/badge/Neural%20Engine-ONNX%20Runtime%20(ControlNet%20Lineart)-d29922?style=flat-square)](#)
[![License](https://img.shields.io/badge/License-MIT-brightgreen?style=flat-square)](LICENSE)

在**非 LTPO 屏下前摄 OLED**（京东方 6.8" UDC + Raydium `RM692H0`）上，**100% 复用原厂 `STATE_DOZE + LP1 (0x39)` 硬件自刷新与 SoC 深度休眠链路**，通过端侧神经网络将任意动态/静态壁纸 `1:1` 转化为 **~95% 纯黑背景、~5% 发光面积** 的全屏艺术线稿息屏。

</div>

---

![Hero Showcase](assets/hero_banner.png)

## ✨ 核心特性

- **🔋 原厂 `LP1 (0x39)` 硬件低功耗零损复用**
  - 深入逆向 `msm_drm.ko`、Device Tree 与 `SystemUI_MFV.apk` 证实：Z60 Ultra 未启用 Partial Scan / Partial Update，原厂 `AodWindow` 本身即为 `1116×2480` 全屏无裁剪 Surface，局部显示仅源于 Java 层视图约束。
  - 直接挂载于原厂 `AodWindow` 内部，稳态合成帧率 **`0.0 fps`**（DDIC 内置 GRAM 自刷新 + MIPI DSI ULPS 超低功耗态），`mHoldingDisplaySuspendBlocker = false`，**零常驻 WakeLock**，完整保留屏下光学指纹、距离传感器兜内灭屏、原厂通知小图标与省电策略。
- **🧠 端侧双神经网络 `1:1` 像素级提线（`0.0 px` 零位移）**
  - 应用内置 `onnxruntime-android` 与 **Informative Drawings / ControlNet v1.1 Lineart** 双模型（`lineart.onnx` 精细模型 + `lineart_coarse.onnx` 粗犷结构模型）。
  - **动态壁纸优先截取**：通过 `IWindowManager.screenshotWallpaper()` 直接捕获 Wallpaper Engine 等实时动态壁纸帧，无动态壁纸时自动回退静态壁纸文件；全屏非黑像素比例（OPR）自适应钳制在 **`~5%`** 左右，其余 **~95% 严格为 `RGB(0,0,0)` 零电流像素**。
- **🎨 稀疏笔画缓存解耦架构（`< 4ms` 瞬时无损换色）**
  - `SparseStrokeCache` 将神经网络推理出的稀疏笔画坐标与强度持久缓存，**更换配色或调整变体无需重新运行 ONNX 模型**。
  - 内置 **7 款精选色彩风格（含纯无色 `水墨无色` 银白素描）** + **支持 0%~92% 全域饱和度的自由单色 / 双色渐变调色台**，毫秒级实时预览并后台同步至息屏缓存。
- **🌊 全链路 120Hz 丝滑过渡动画（无色线稿 → 水墨黑白 → 全彩锁屏）**
  - **疾速息屏入场 (`240ms`)**：旁路原厂 `mAodInoutAlphaView` 双重黑幕遮挡与主线程解码开销，`SystemUI:AOD_ANIM` 唤醒锁持有时间从 `1030ms` 降至 **`270ms`**。
  - **息屏无色 → 锁屏全彩两段式饱和度绽放 (`120Hz Hardware Layer`)**：针对 `RM692H0` 退出 `LP1` 时的 `~75ms` 硬件 `nolp` 电压切换窗口精准对齐起播（`+68ms`），开启 GPU `withLayer()` 离屏纹理加速并延后 `SystemUI` 唤醒瞬间的同步全屏高斯模糊抢占；第一阶段由银白线稿显影为 `1:1` 水墨黑白原图，第二阶段在 HWC 硬件合成层将饱和度从 **`0%`（无色黑白）连续晕染至 `100%`（鲜艳全彩锁屏壁纸）**。
  - **息屏光学指纹零黑屏极速解锁**：逆向独立进程 `com.fingerprint.sensorservice`（`FingerprintSensorUi_ZTE.apk`）定位到原厂按压指纹时黑屏校验的真凶——`FloatWindowBlackMaskView`（`Window #12` 全屏纯黑遮罩）与 `SystemUI` 的 `setSensorUIMaskView` / `mLightRevealMaskView` 三重黑幕。现通过双进程协同注入拦截全部三重黑幕（完整保留顶层 `0x100000` 光学 HBM 亮斑与指纹波纹动效），在息屏按压指纹瞬间直接点亮过渡并完成极速解锁；同时对 `frida-java-bridge` 底层 ART `CModule` 引入**无锁 64-bit Bloom + 地址区间快速过滤 (`fast_filter[6]`)**，消除 `SystemUI` 日常下拉通知栏时的 `GMutex` 锁竞争。
  - **原生系统息屏定时/轻触策略无缝集成**：直接读取原厂 `DozeFeature.getDozeInDisplayTime()` 状态，**100% 同步系统设置（`设置 → 个性化 → 息屏显示`）中的「定时开启」「全天开启」「轻触显示」与「低电量自动关闭」策略**。
  - **双向光学补偿平滑自动亮度 (`420~460ms`)**：针对原厂 `/proc/driver/lcd_aod_bl` 仅支持 3 档离散硬件 DBV（`5 / 1757 / 4094`）引发的突兀亮度跳变，采用「升档预衰减同步爬坡 + 降档软件先暗后切硬件」的双向光学补偿算法，并叠加档内对数精细调光与边界防抖迟滞，全程复用原厂 `1000ms` 光感窗口，**零额外唤醒锁**。
  - **防烧屏微动与变体过渡 (`360ms`)**：每整分钟 `dozeTimeTick` 触发平滑位移、时钟翻页溶解与变体交叉渐变。
- **🛡️ 双尺度 OLED 防烧屏与老化保护系统**
  - **壁纸细线微移 + 时钟/电量/通知大范围二维巡航**：`1.5~3px` 稀疏壁纸细线采用 `±10×12 px` 微移以保持 `1:1` 全屏构图；而笔画粗、面积大的**时钟、日期、电池图标与通知小图标**独立采用基于真实分钟时间戳的 **`88×180 px`（水平 `±44 px`、垂直 `86~266 px`，互质 `37×53 = 1,961` 站点）大范围二维巡航**，彻底消除粗笔画与通知实心图标的中心像素重叠（即使频繁亮屏解锁再锁屏也会连续推进轨迹）。
  - **自动轮换 / 手动指定双模式**：支持每 5 分钟自动轮换 4 档不同拓扑的笔画变体，或关闭自动轮换手动固定偏好笔触（`精细` / `均衡` / `手绘` / `轻描`）。
  - **UDC 屏下前摄保护与累计老化代理图**：顶部屏下前摄区域 `Rect(510, 0, 606, 94)` 强制纯黑；维护 `28×62` 低分辨率 RGB 累计发光负荷图（蓝光通道 `2.2×` 老化权重 + 电池温度 Arrhenius 加权），长期高负荷区域自动温和压暗；支持高温（`38°C`）、低电量（`20%`）、夜间睡眠时段自动休眠保护。

---

## 📸 视觉效果展示

### 1. 息屏 → 亮屏 `580ms` 晨光晕染过渡 & 无黑屏指纹直达解锁

![Sunlight Bloom Transition](assets/bloom_transition.png)

### 2. `SparseStrokeCache` 解耦调色台 · `< 4ms` 瞬时重着色

![Decoupled Palette Showcase](assets/palette_showcase.png)

### 3. 类 Google Pixel 原生风格 UI 与 `1:1` 沉浸全屏预览

<table>
  <tr>
    <td width="42%" align="center">
      <img src="assets/fullscreen_preview.jpg" width="320" alt="1:1 Full-Screen Preview" />
      <br />
      <sub><b>1:1 沉浸全屏预览</b> · 支持 <code>[ 息屏 | 原图 ]</code> 实时切换、8 色快捷圆点与单击纯净看图</sub>
    </td>
    <td width="58%" valign="top">
      <h4>📱 伴侣应用交互亮点 (<code>cn.nubia.z60u.fullaod</code>)</h4>
      <ul>
        <li><b>Material Design 3 极简界面</b>：参考 Google Pixel「壁纸与样式」设计语言，去除冗余提示文本，运行正常时自动折叠底层守护状态卡片。</li>
        <li><b>1:1 窄边框舞台 & 全屏沉浸预览</b>：主界面微缩卡片与全屏预览均使用与真实息屏完全一致的排版比例、字体渲染及屏下环境光晕模拟。</li>
        <li><b>变体自动轮换 / 手动固定一键切换</b>：开启「变体自动轮换」时每 5 分钟平滑切换 4 组不同笔画拓扑分散像素负荷；关闭后可直接手动锁定 <code>精细</code> / <code>均衡</code> / <code>手绘</code> / <code>轻描</code> 任一变体。</li>
        <li><b>免重跑模型即时换色</b>：内置 7 套低饱和高质感 OLED 护眼预设与自定义单色/双色渐变拾色器。</li>
      </ul>
    </td>
  </tr>
</table>

### 4. 端侧线稿提取神经网络选型实测对比

为什么不使用传统 Canny / XDoG 边缘检测或通用边缘网络（PiDiNet / TEED）？下图为同一张动态壁纸在 4 种模型下的原始输出实测对比：

![2x2 Neural Model Benchmark](assets/nn_benchmark_2x2.png)

- **ControlNet v1.1 Lineart (`Fine` + `Coarse`，本项目采用)**：基于 *Informative Drawings* 架构训练，能够精准区分「主体结构轮廓」与「背景光斑/阴影噪点」，发丝、五官与衣褶线条干净利落，背景天然纯净全黑。
- **PiDiNet / TEED / 传统算子**：容易将背景树影光斑与衣服格纹阴影误检为粗重白边，不仅视觉杂乱，还会大幅推高 OLED 发光像素占比（OPR）。

---

## 🏗️ 系统架构与硬件链路

```mermaid
flowchart LR
    subgraph App["伴侣应用 (cn.nubia.z60u.fullaod)"]
        WC["动态/静态壁纸捕获<br/>screenshotWallpaper()"] --> ONNX["ONNX Runtime 端侧推理<br/>lineart + lineart_coarse"]
        ONNX --> SSC["SparseStrokeCache<br/>稀疏笔画坐标缓存"]
        SSC -->|"< 4ms 瞬时重着色"| PNG["4 组稀疏线稿变体<br/>variant_0..3.png + palette.json"]
    end

    subgraph KSU["KernelSU 持久化模块 (/data/adb/modules/z60u_full_aod)"]
        WD["零唤醒 watchdog.sh<br/>(CLOCK_MONOTONIC)"] --> RBS["RootBridgeServer<br/>(UID 鉴权 LocalSocket)"]
        WD --> FI["frida-inject --eternalize<br/>注入 com.android.systemui"]
    end

    subgraph SysUI["SystemUI 原厂 Doze / 硬件链路"]
        AVC["AodViewController<br/>AodWindow (1116x2480)"] --> ANIM["240ms 入场 / 360ms 防烧屏微动<br/>450ms 光学补偿调光 / 580ms 亮屏晕染"]
        FP["光学指纹预唤醒拦截<br/>无黑屏 · 不闪锁屏直达桌面"] --> AVC
        AVC --> DRM["msm_drm.ko -> RM692H0 DDIC<br/>LP1 (0x39) GRAM 自刷新 · 0.0 fps"]
    end

    PNG -->|"LocalSocket @z60u_full_aod_bridge"| RBS
    RBS -->|"/data/theme/diyaod/z60u_full_aod"| AVC
    FI --> AVC
```

### Z60 Ultra (`NX721J`) 显示硬件实测关键指标

| 维度 | 正常亮屏 (`ON`) | 本项目全屏线稿息屏 (`DOZE`) | 完全灭屏 (`OFF`) |
|---|---|---|---|
| `PowerManager` / `ScreenState` | `Awake` / `ON` | **`Dozing` / `STATE_DOZE (3)`** | `Dozing` / `OFF (1)` |
| `mHoldingDisplaySuspendBlocker` | `true` | **`false`（不阻塞 SoC 深度休眠）** | `false` |
| 内核 `/proc/driver/lcd_state` | `0` (Normal) | **`1` (MIPI DCS `0x39` Idle / LP1)** | `5` (Power Off) |
| SoC → DDIC 稳态传输帧率 | `60 / 120 fps` | **`0.0 fps`（DDIC GRAM 自刷新 + ULPS）** | `0.0 fps` |
| 全屏发光像素占比 (OPR) | `~100%` | **`~4.8% – 5.2%`（~95% 纯黑零电流）** | `0%` |
| `SystemUI:AOD_ANIM` 入场锁耗时 | — | **`270 ms`（原厂默认 `1030 ms`）** | — |

> 完整的面板 Device Tree MIPI DSI 指令解码、SurfaceFlinger 图层审计与 `SystemUI` 逆向分析报告见 [`docs/hardware_audit.md`](docs/hardware_audit.md)。

---

## 📂 仓库目录结构

```text
z60u-full-aod/
├── app/                        # Material Design 3 伴侣应用源码 (cn.nubia.z60u.fullaod)
│   ├── AndroidManifest.xml
│   ├── res/                    # 自适应图标、M3 深色主题资源
│   └── src/cn/nubia/z60u/fullaod/
│       ├── MainActivity.java           # M3 主工作台、解耦调色台、1:1 全屏沉浸预览
│       ├── OnnxLineArtEngine.java      # ONNX 双模型推理 + SparseStrokeCache 瞬时换色引擎
│       ├── RootWallpaperCapturer.java  # 动态壁纸优先捕获 + 静态壁纸回退
│       ├── RootBridgeServer.java       # 零唤醒阻塞式 UID 鉴权 LocalServerSocket 守护服务
│       └── RootShell.java              # 客户端 IPC 与 Root 通道封装
├── hook/                       # SystemUI + FingerprintSensorUi 双进程注入源码
│   ├── agent_full_aod.js       # 核心渲染、240ms 入场、450ms 平滑调光、亮屏晨光晕染与防烧屏系统
│   ├── agent_sensorui.js       # 拦截 com.fingerprint.sensorservice 全屏黑幕 (FloatWindowBlackMaskView)
│   ├── compile_agent.py        # 编译生成 agent_bundle.js 与 agent_sensorui_bundle.js
│   └── package.json
├── ksu_module/                 # KernelSU 持久化模块 (/data/adb/modules/z60u_full_aod)
│   ├── module.prop
│   ├── sepolicy.rule           # 最小权限 LocalSocket SELinux 规则
│   ├── config.json             # 亮度映射、动画时长与防烧屏阈值配置
│   ├── service.sh              # 开机初始化与 SELinux 上下文修复
│   ├── watchdog.sh             # CLOCK_MONOTONIC 零唤醒双进程守护服务
│   ├── action.sh               # KernelSU Action 双进程状态诊断
│   ├── agent_bundle.js         # SystemUI 预编译独立注入脚本
│   └── agent_sensorui_bundle.js# FingerprintSensorUi 预编译独立注入脚本
├── tools/                      # 桌面端算法验证与壁纸解包工具
│   ├── nn_lineart_aod.py       # Python 端 ONNX 四变体线稿生成脚本
│   ├── decode_we_mpkg.py       # Wallpaper Engine .mpkg (LZ4 + DXT5) 纯 Python 解包器
│   └── run_nn_lineart_bench.py # 4 种神经网络提线模型对比基准测试
├── scripts/                    # 一键复现构建脚本
│   ├── build_apk.sh            # 自动拉取最小 Android SDK + ONNX Runtime + 模型并编译签名 APK
│   └── package_ksu_zip.sh      # 自动拉取 arm64 frida-inject 并打包可刷入 KernelSU 模块 ZIP
└── docs/
    └── hardware_audit.md       # Z60 Ultra 显示驱动、DDIC 指令与原厂 AOD 逆向审计报告
```

---

## 🚀 安装与构建指南

### 环境要求
- **机型与系统**：努比亚 Z60 Ultra（`NX721J`），NebulaAIOS 2.0 / Android 16（同平台中兴/红魔 `RM692H0` 机型可参考适配）。
- **Root 环境**：已启用 **KernelSU**，并在系统设置中开启「息屏显示」（全天显示或轻触显示均可）。

### 方式一：直接安装 Release 预编译包（推荐）
1. 前往本仓库 [**Releases**](../../releases) 页面下载最新版本的：
   - `z60u-full-aod-ksu-v1.6.0.zip`（KernelSU 模块）
   - `Z60UFullAod-v1.6.0.apk`（伴侣应用）
2. 在 **KernelSU 管理器** 中刷入 `z60u-full-aod-ksu-v1.6.0.zip`（若处于免重启临时 Root 环境，可直接解压至 `/data/adb/modules/z60u_full_aod/` 并执行 `sh /data/adb/modules/z60u_full_aod/service.sh` 即刻热生效，无需重启手机）。
3. 安装 `Z60UFullAod-v1.6.0.apk`，首次运行可在 KernelSU 中授予 Root 权限（模块 `RootBridgeServer` 启动后无需重复弹窗，通过 UID 鉴权毫秒级通信）。
4. 打开 **「全屏息屏」** App，点击 **「提取当前壁纸并应用」**，锁屏即可体验。

### 方式二：从源码一键构建

无需安装庞大的 Android Studio，仅需基础 `JDK 17+`、`Python 3.10+`、`curl`、`unzip` 与 `xz`：

```bash
# 1. 克隆仓库
git clone https://github.com/Light-yzc/z60u-full-aod.git
cd z60u-full-aod

# 2. (可选) 修改 hook/agent_full_aod.js 后重新编译注入 Bundle
pip install frida-tools
python3 hook/compile_agent.py

# 3. 一键自动拉取最小 SDK / ONNX Runtime / ControlNet Lineart 模型并编译签名 APK
./scripts/build_apk.sh
# 输出 -> ./Z60UFullAod.apk

# 4. 一键打包可刷入的 KernelSU 持久化模块 ZIP
./scripts/package_ksu_zip.sh
# 输出 -> ./z60u-full-aod-ksu-v1.6.0.zip
```

---

## ⚠️ 硬件安全声明

- 本项目**不修改任何内核镜像、不直接写入未经验证的 DDIC 寄存器（`/sys/reg_debug/*`）或自定义 MIPI DSI 指令**，所有面板低功耗状态切换均由原厂高通 SDM / `msm_drm.ko` 驱动原生完成。
- 全屏 OLED 息屏虽已通过 ~5% 稀疏线稿、三档环境光预算钳制、Lissajous 像素微移、多变体切换及累计老化代理图大幅降低不均匀老化风险，但仍建议保留配置中的夜间睡眠自动休眠与高温/低电量降级保护。

## 📄 License

本项目基于 [MIT License](LICENSE) 开源。端侧线稿推理模型权重遵循 Informative Drawings / ControlNet v1.1 对应开源许可。
