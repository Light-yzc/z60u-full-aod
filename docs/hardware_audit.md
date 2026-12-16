# 努比亚 Z60 Ultra（NX721J）全屏低功耗 AOD 改造：Phase 1 & 2 审计与可行性报告

> [!IMPORTANT]
> **核心结论速览**：**高度可行（Go）**。
> Z60 Ultra 搭载京东方 6.8 寸屏下前摄 OLED + **Raydium RM692H0** DDIC，工作在 **MIPI DSI Command Mode + DSC**（具备 DDIC 内置 GRAM 自刷新与 ULPS），**SDM 未启用 Partial Update（`PartialUpdate:false`）**，且原厂 `aod` 窗口（`com.android.systemui`）本身已是 **`1116×2480` 无裁剪全屏 Surface**。原厂 AOD 仅局部显示**完全源于 SystemUI Java 层视图布局约束**，而非面板、内核或 HWC 硬件限制。通过 LSPosed Hook 原厂 `AodViewController` 在 `AodWindow` 内部渲染全屏稀疏静态图层，可 100% 复用原厂 `STATE_DOZE` + `LP1 (0x39)` 低功耗链路、SoC Deep Sleep、屏下指纹、距离传感器及防烧屏调度。

---

## 1. 设备显示硬件与驱动分析报告

### 1.1 基础平台与系统环境

| 项目 | 实测值 | 数据来源 |
|---|---|---|
| 机型 / 代号 | `NX721J` / `PQ83A01`（努比亚 Z60 Ultra） | `getprop` |
| SoC 平台 | Qualcomm SM8650（`pineapple`） | `ro.board.platform` |
| 系统版本 | **NebulaAIOS 2.0.15**（`GEN_ZTE_PQ83A01V4.0.0B15`）/ **Android 16（API 36）** | `getprop` |
| 内核版本 | `Linux 6.1.145-android14-11-g11c274d0441f`（aarch64，KernelSU root 可用） | `uname -a` |
| 显示子系统 | Qualcomm SDE/DPU（`ae00000.qcom,mdss_mdp`）+ `msm_drm.ko` + HWC3 v2 (`vendor.qti.hardware.display.composer-service`) + SDM (`libsdmcore.so` / `libsdmextension.so` / `libsdedrm.so`) | `/sys/class/drm`, `dumpsys SurfaceFlinger` |

### 1.2 屏幕面板与 DDIC 硬件参数（Device Tree 实测解析）

内核命令行确认当前加载面板节点为：
`qcom,mdss_dsi_bf068_rm692h0_6p8_plus_dsc_cmd`（节点路径：`/sys/firmware/devicetree/base/soc/qcom,mdss_mdp@ae00000/qcom,mdss_dsi_bf068_rm692h0_6p8_plus_dsc_cmd`）。

| 参数 | 实测值 | 工程意义 |
|---|---|---|
| 面板 / DDIC | `BF068_RM692H0_Full_Screen_PLUS_DSC_FHD_6P8Inch`（京东方 6.8" UDC OLED + **Raydium RM692H0**） | 非 LTPO，屏下摄像头区域 `Rect(518, 0 - 598, 90)` |
| 分辨率 / 物理尺寸 | `1116 × 2480`（`71mm × 157mm`，480dpi，399.2×401.2 physical DPI） | 双 LM 拆分：`Left Split=558, Right Split=558` |
| 驱动接口模式 | **`dsi_cmd_mode`（Command Mode）** + **DSC**（10bpc/10bpp，slice `558×20`，topology `2:2:1`） | **DDIC 内置 GRAM 帧缓存**，静态帧无需 SoC 持续刷图 |
| 支持的 DRM 模式 | `1116x2480x60cmd`、`1116x2480x90cmd`、`1116x2480x120cmd`（无独立 1Hz/10Hz/30Hz DRM 模式） | AOD 复用 60Hz timing，但实际刷新受 DDIC Idle Mode 接管 |
| 链路低功耗 | `qcom,ulps-enabled = true`、`qcom,mdss-dsi-bllp-power-mode = true` | 帧间 DSI 物理链路自动进入 ULPS 超低功耗 |
| Partial Update / ROI | **未启用**（SDM 报告 `PartialUpdate:false`；DT 中无 `qcom,mdss-dsi-partial-update-enabled` 及 `roi-alignment`） | **局部更新与局部扫描均未开启**；每次更新均为全屏 GRAM 写入，面板按全屏自刷新 |
| 常规背光范围 | `qcom,mdss-brightness-max-level = 2047`（映射 DBV `15..3515`，HDR 峰值 `4095`，峰值亮度 `668 nits`，常规满格 `549.2 nits`） | `bl_ctrl_dcs`（MIPI DCS `0x51`） |
| 硬件 ACL / 老化补偿 | `zte,acl_enabled = true`（`0x55` 寄存器 4 档：`10` 关 / `11` 低 / `12` 中 / `13` 高）；`vendor.qti.hardware.display.demura-service` + SDM `HandleDemuraTnInAod` | 保留原厂 ACL 与 Demura 补偿 |
| ZTE 内核 procfs 控制面 | `/proc/driver/lcd_id`、`lcd_state`、`lcd_aod_bl`、`lcd_fps`、`lcd_hbm`、`lcd_acl`、`lcd_bl_limit`、`lcd_hdr`、`lcd_color_gamut` | 只读审计确认；**严禁未经验证直接写 `/sys/reg_debug/*`** |

### 1.3 RM692H0 原厂 AOD DSI 指令解码（Device Tree）

从 `timing@0/1/2` 解析出的 MIPI DSI 指令完全一致：

| DT 属性 | 原始字节（Hex） | MIPI DCS 解码 | 说明 |
|---|---|---|---|
| `qcom,mdss-dsi-lp1-command` | `15 01 00 00 00 00 02 fe 00` <br> `05 01 00 00 14 00 01 39` | `FE 00`（Page 0）<br>`39`（**Enter Idle Mode**，延时 20ms） | 进入硬件低功耗 AOD；**无 `0x12`/`0x30` 局部扫描指令** |
| `qcom,mdss-dsi-nolp-command` | `15 ... fe 00` / `39 ... 51 00 00` / `05 ... 38` | `FE 00` → `51 00 00`（DBV=0）→ `38`（**Exit Idle Mode**） | 退出 AOD，先清零 DBV 防闪烁 |
| `zte,mdss-dsi-aod-low-commands` | `FE 00`, `51 00 05` | DBV = **5**（`/proc/driver/lcd_aod_bl = 0`） | 暗光档（< 50 lux） |
| `zte,mdss-dsi-aod-mid-commands` | `FE 00`, `51 06 dd` | DBV = **1757**（`/proc/driver/lcd_aod_bl = 1`） | 中光档（50 ~ 999 lux） |
| `zte,mdss-dsi-aod-high-commands` | `FE 00`, `51 0f fe` | DBV = **4094**（`/proc/driver/lcd_aod_bl = 2`） | 强光档（≥ 1000 lux） |
| `zte,mdss-dsi-aod-off-hbm-on-commands` | `FE 00`, `38`, `51 0f ff` | 退出 Idle Mode + 开启指纹 HBM（DBV=4095） | 息屏指纹解锁过渡 |
| `zte,mdss-dsi-hbm-off-aod-on-commands` | `FE 00`, `51 00 00`, `39`, `51 01 20` | 清 DBV → 进 Idle Mode → DBV=288 | 指纹识别失败退回 AOD |

> [!NOTE]
> `msm_drm.ko` 内核日志实测证实：面板处于 AOD（LP1）期间，常规背光回调会被驱动主动拦截（`MSM_LCD backlight do not set when panel in aod!`），亮度仅由 `/proc/driver/lcd_aod_bl` 的三档指令控制；且驱动通过 `sde_plane_is_aod_layer` / `sde_crtc_get_aodlayer_active` 检测 `plane_zte_aod_layer`（`libsdedrm.so`）的首帧提交（`AOD_DATA_APPEAR`）后再发送 AOD 亮度指令（`handle aod_enter`），以消除切入 AOD 瞬间的闪屏。

### 1.4 三种显示状态实测对比（ON / 原生 AOD / 完全息屏）

在不修改任何持久化设置的前提下，采集了同一设备的三态实时快照：

| 指标 | 正常亮屏（ON） | 原生 AOD（DOZE） | 完全息屏（OFF） |
|---|---|---|---|
| `PowerManager.mWakefulness` | `Awake` | `Dozing` | `Dozing` |
| `mHoldingDisplaySuspendBlocker` | `true` | **`false`** | `false` |
| `PowerManagerService.Display` ref count | `> 0` | **`0`**（不阻塞 SoC 休眠） | `0` |
| `mScreenState` / `committedState` | `ON` / `ON` | **`DOZE` / `DOZE`**（值 `3`） | `OFF` / `OFF`（值 `1`） |
| SurfaceFlinger `powerMode` / SDM `state` | `On` / `state: 1` | **`Doze` / `state: 2`** | `Off` / `state: 0` |
| 内核 `/proc/driver/lcd_state` | `0`（ON） | **`1`（LP1 / Idle Mode）** | `5`（OFF） |
| DRM `dpms` / `PartialUpdate` | `On` / `false` | **`On` / `false`** | `Off` / `false` |
| `/proc/driver/lcd_fps` | `60` | `60`（逻辑 mode 0） | `60` |
| `sde-crtc-0/measured_fps`（SoC→DDIC 帧率） | `59.8 fps`（61帧/s） | `4.3 fps`（6帧/s，因当前主题含 GIF 动画；静图稳定后为 **0.0 fps**） | `0.0 fps`（0帧/s） |
| AOD 窗口尺寸与裁剪（SF HWC Layers） | 无 `aod` 层 | **`aod#39853`**：Z=27, Type=2017, **DispFrame `[0,0,1116,2480]`**, **SourceCrop `[0,0,1116,2480]`** | 窗口隐藏/电源关 |
| 活跃 WakeLocks | `GCM_CONN_ALARM` (DISABLED) | `DOZE_WAKE_LOCK 'dream:doze'`（不阻塞深睡）；刚进入 AOD 时短时持有 `PARTIAL_WAKE_LOCK 'fingerprint-lcd wakelock'`（指纹图标隐藏后释放） | 仅 `dream:doze`；`WakeLocks` SuspendBlocker ref count = `0` |
| 电源/深睡统计节点可用性 | — | `/sys/class/power_supply/battery/{current_now(µA,负=放电), voltage_now(µV), charge_counter(µAh)}`、`/sys/power/suspend_stats/success`、`/sys/module/pm_debug/parameters/sleep_zswaod_state` 均可读 | 均正常 |

> [!TIP]
> **为什么是 `STATE_DOZE`（3）而非 `STATE_DOZE_SUSPEND`（4）？**
> 反编译 `com.zte.feature.doze.DozeEnableController#isDozeSuspendEnable()`（`DozeEnableController.java`）证实：ZTE 明确仅在 MTK/展锐平台启用 `DOZE_SUSPEND`；在高通 SM8650 Command Mode 平台上，使用 `STATE_DOZE` 即可使 `PowerManagerService.Display` 引用计数归零、DSI 进入 ULPS、DDIC 进入 `0x39` LP1 自刷新，**SoC 在无 WakeLock 时照常进入 Deep Sleep**。

---

## 2. 原厂 AOD 的完整调用链

通过对 `SystemUI_MFV.apk`（`com.android.systemui`，274MB，实际渲染宿主）、`NubiaDiyaod.apk`（仅 DIY 编辑器 UI，向 `/data/theme/diyaod/` 写素材并更新 `AOD_CLOCK_STYLE`）以及 `msm_drm.ko` / `libsdedrm.so` 的逆向分析，完整调用链如下：

```mermaid
flowchart TD
    PM["PowerManagerService / DreamManagerService<br/>(mWakefulness=Dozing)"] --> DS["DozeService (com.android.systemui)<br/>setWindowless(true) / startDozing()"]
    DS --> DSA["DozeServiceAdapt.onDreamingStarted()"]
    DSA --> AVC["AodViewController.createAndAodWindow()"]
    AVC --> AW["AodWindow (extends PhoneWindow)<br/>title='aod', type=2017, 1116x2480<br/>bg=ColorDrawable(0xFF000000)"]
    AW --> DL["doze_layout (mRootView)<br/>├─ mAodView / AodContentView<br/>├─ mAodInoutAlphaView (淡入淡出遮罩)<br/>└─ OneShot / NotificationAnim / FailMsg"]

    DS --> DM["DozeMachine (状态机)"]
    DM --> DSS["DozeScreenState<br/>setDozeScreenState(STATE_DOZE=3)"]
    DM --> DSB["DozeScreenBrightness +<br/>DozeScreenBrightnessAdapt"]
    DM --> DUI["DozeUi (AlarmTimeout 'doze_time_tick'<br/>每分钟整点唤醒)"]
    DM --> DTR["DozeTriggers + DozeTriggersAdapt<br/>(距离传感器 / 运动传感器 / 5~10s息屏计时)"]

    DSB -->|"computeBrightnessForThreeLevel()<br/>hanldeLcdBrightValue(0/1/2/9)"| WMLP["WindowManager.LayoutParams<br/>.setLcdAODBacklight(String)"]
    DUI -->|"每分钟触发"| DSH["DozeServiceHostAdapt.dozeTimeTick()"]
    DSH --> DF["DozeFeature.dozeTimeTick()"]
    DF -->|"handleBrightLightSensor(true)<br/>startPositionChangeAnimation()"| AVC

    AW --> SF["SurfaceFlinger<br/>Layer: VRI[aod] (1116x2480)"]
    SF --> HWC["HWC3 / SDM / libsdedrm.so<br/>设置 plane_zte_aod_layer"]
    DSS -->|"powerMode=Doze"| HWC
    HWC --> DRM["msm_drm.ko<br/>1. DPMS 1->3: 发送 LP1 (FE 00, 39)<br/>2. 检测 AOD_DATA_APPEAR<br/>3. 发送 lcd_aod_bl (51 00 05/06 DD/0F FE)<br/>4. 帧提交完毕后 DSI 进入 ULPS"]
    WMLP --> DRM
```

### 关键生命周期与休眠机制
1. **无独立 AOD 进程**：AOD 窗口与服务均运行在 `com.android.systemui`（PID `14701`）内。
2. **息屏触发**：`DozeService.onDreamingStarted()` 调用 `DozeServiceAdapt.onDreamingStarted()` → `AodViewController.createAndAodWindow()` 创建 `AodWindow` 并通过 `WindowManager.addView()` 挂载全屏 `DecorView`，随后 `DozeFeature.onContentViewAdded()` 按 `Settings` 中的 `AOD_CLOCK_STYLE` JSON 加载样式视图到 `AodContentView`。
3. **息屏显示模式控制**（`DozeFeature`）：
   - `mfv_close_display_ctl`（0 关 / 1 开）联动 `doze_always_on`。
   - `mfv_close_display_mode`：`0` = 定时显示，`1` = 全天显示，`2` = 轻触/智能显示（`initShowTimer(10000)`，超时后由 `onShowTimeOut()` 隐藏并切 `Display OFF`）。
4. **分钟级刷新与深睡**：
   - 静态画面渲染完成、`SystemUI:AOD_ANIM`（1000ms）与 `lightsensor wakelock`（1000ms）及指纹图标 `fingerprint-lcd wakelock` 释放后，CPU 无任何持有 WakeLock，SoC 进入 Deep Sleep，DDIC 依靠 GRAM 维持 LP1 画面。
   - 每整分钟 `DozeUi.mTimeTicker` 通过 `AlarmManager` 唤醒一次 → `DozeServiceHostAdapt.dozeTimeTick()` → 采样 1s 光感调档 + 刷新时钟并执行像素位移 → 帧提交后立即重新进入 Deep Sleep。

---

## 3. 局部显示限制的具体来源

逐层排查 5 个层级后的精确归因：

| 层级 | 是否存在局部显示限制 | 实测证据 |
|---|---|---|
| **5. 面板硬件 / DDIC (`RM692H0`)** | **无** | DT `lp1-command` 仅发送 `0x39`（Enter Idle Mode），不含 `0x12`/`0x30` Partial Area 指令；内置全屏 GRAM |
| **4. 内核驱动 (`msm_drm.ko`)** | **无** | 未启用 Partial Update；`hactive=1116, vactive=2480` 全帧传输；仅要求存在 `zte_aod_layer` 触发 `AOD_DATA_APPEAR` |
| **3. Display HAL / HWC3 / SDM** | **无** | `dumpsys SurfaceFlinger` 实测 `PartialUpdate:false`、`Display WxH: 1116x2480`、`MixerWxH: 1116x2480` |
| **2. SurfaceFlinger / WindowManager** | **无** | `Window{aod}` 请求与实际帧均为 `[0,0][1116,2480]`，`Source Crop [0,0,1116,2480]`，无任何裁剪 |
| **1. SystemUI Java 绘制与布局逻辑** | **唯一限制来源** | 1) `AodWindow.initBaseFeature()` 默认将全屏窗口背景涂黑（`0xFF000000`）；<br>2) `AodContentView.adjustLayoutParams()` 将内容宽度固定为 `R.dimen.aod_clock_background_area_width`，高度随样式限定；<br>3) `AodViewController.getMaxContentHeight()` 与 `NubiaAodContentView.getContentHeight()` 主动扣除底部约 600px 区域以避让屏下光学指纹区（`y=1732..1984`）。 |

> [!NOTE]
> 更有力的佐证：原厂 `AodViewController` 自身在 **OneShot 息屏过渡动画**（`mAodOneShotAnimationView`、`one_shot_image1`，第 989~1266 行）、**SuperWallpaper 息屏**（`mIsSuperwallpaperStyle`）及 `AodClockFullVideo` 中，**就已经在同一个 `AodWindow` 内绘制全屏图像**。

---

## 4. 全屏低功耗渲染的可行性判断

- **总体判定：高度可行（无需修改内核、无需修改 Display HAL、无需重写独立 AOD 服务）**。
- **核心优势**：
  1. **零额外扫描开销**：由于面板本就未启用 Partial Scan/Partial Update，原厂局部 AOD 在硬件层面已经在扫描全屏 GRAM；在全屏 `AodWindow` 中点亮约 5% 面积的稀疏线稿，**面板驱动电路的基础扫描功耗与原厂 AOD 基本持平**，增量功耗主要来自点亮像素本身的 OLED 发光电流（极低亮度 + ~5% OPR 时非常可控）。
  2. **SoC 深度休眠完全保留**：只需渲染静态预生成 Bitmap，不运行持续渲染循环（避免 GIF/Video 动画导致的持续 4~60fps 合成），每分钟仅随原厂 `dozeTimeTick` 唤醒一次做微幅像素偏移/版本切换。
  3. **原厂安全与交互机制 100% 保留**：复用 `AodWindow`（`title="aod"`）可无损保留 `plane_zte_aod_layer` 识别、屏下光学指纹（Z=28 位于 `aod` Z=27 之上）、通知图标、距离传感器兜内灭屏与低电量保护。
- **架构落地路径**：优先采用 **优先级 1（LSPosed Hook `com.android.systemui`）** 注入渲染层 + 离线/壁纸变更时预生成稀疏线稿 Bitmap 缓存，无需触碰 KernelSU overlay 或 Display HAL。

---

## 5. 可 Hook 的类、方法及对应代码位置

以下所有类均位于 `/system_ext/priv-app/SystemUI_MFV/SystemUI_MFV.apk`（包名 `com.android.systemui`）：

| 优先级 / 角色 | 类名 | 目标方法与签名 | 反编译代码位置 | 用途说明 |
|---|---|---|---|---|
| **P0 核心视图注入** | `com.android.systemui.doze.AodViewController` | `initAodView(android.view.View)` | `AodViewController.java` | 在 `mRootView`（全屏 `FrameLayout`）**index 0** 插入自定义全屏静态线稿 `ImageView`/`View`，位于原厂 `mAodView`（时钟/通知）与 `mAodInoutAlphaView`（淡入淡出黑幕）下方，天然继承原厂淡入淡出动画与指纹层叠顺序 |
| **P0 每分钟防烧屏回调** | `com.android.systemui.doze.AodViewController` | `dozeTimeTick()` | `AodViewController.java` | 复用原厂 `DozeUi.mTimeTicker` 每分钟整点唤醒，触发全屏线稿微幅 Pixel Shift、Temporal Variant 切换与老化代理图更新（单帧直接重绘，不跑 1s 逐帧动画） |
| **P0 显隐与资源释放** | `com.android.systemui.doze.AodViewController` | `changeAodContentVisibility(boolean)` / `hideAodViewInner()` / `onDreamingStopped()` / `onDestroy()` | `AodViewController.java` | 同步控制全屏线稿可见性；在息屏/退出 AOD 时及时隐藏并清理引用，防止锁屏解锁闪现或内存泄漏 |
| **P1 亮度档位感知与压暗** | `com.zte.adapt.mifavor.keyguard.DozeScreenBrightnessAdapt` | `setLightValueToLcd(int)` | `DozeScreenBrightnessAdapt.java` | 监听原厂三档硬件 DBV 变化（`0=5`、`1=1757`、`2=4094`），按档位动态缩放全屏线稿层的软件亮度上限（如中/高档时压低线稿灰度或限制档位，防止强光下线稿过亮） |
| **P1 指纹显隐协同** | `com.android.systemui.doze.AodViewController` | `showFingprintIcon(boolean)` | `AodViewController.java` | 必要时在光学指纹激活瞬间压暗/挖空指纹周边区域，避免任何杂散光干扰光学传感器 |
| **P2 窗口背景参考** | `com.android.systemui.doze.AodWindow` | `initBaseFeature()` / `initLayoutParams(IBinder)` | `AodWindow.java` | 保持 `setTitle("aod")` 与 `0xFF000000` 纯黑底色不变，确保 `plane_zte_aod_layer` 标记不受破坏 |
| **P2 状态机与保护联动** | `com.zte.feature.doze.DozeFeature` | `onDozeStateChanged(State, State)` / `refreshDozeShouldDisplay()` / `onShowTimeOut()` | `DozeFeature.java` | 读取 `mDozeInDisplayTime`、`mIsLowBattery`、`mDisplayMode` 等原厂状态；用于长时间无人使用降级回原厂局部 AOD |

---

## 6. 原厂防烧屏与环境安全机制复用评估

| 机制 | 原厂实现情况 | 复用策略 |
|---|---|---|
| **分钟级定时唤醒调度** | `DozeUi.mTimeTicker`（`AlarmTimeout` 精准对齐整分钟）→ `DozeServiceHostAdapt.dozeTimeTick()` → `DozeFeature.dozeTimeTick()` → `AodViewController.dozeTimeTick()` | **直接 100% 复用**，不新建独立后台定时器/WakeLock |
| **时钟/通知像素位移** | `AodViewController.startPositionChangeAnimation()` 每分钟（`CHANGE_POSITION_MIN_INTERVAL = 60000ms`）调用 `calculateClockVerPosition()` 与 `calculateHorizenMovePosition()`（±4 步水平往返 + 纵向大范围往返），通过 `AodInOutAnimator` 播放 1000ms 平移动画（需持 `SystemUI:AOD_ANIM` 1.2s）。注意：AOSP `BurnInHelperKt` 虽在 APK 中但**未被 ZTE 调用** | **原厂时钟块保留原逻辑；全屏线稿层不可直接复用大范围纵向平移**，应独立实现：① 微幅 Pixel Shift（如每分钟整数像素偏移 ±4~12px，无 1000ms 动画直接单帧切换以省电）；② Temporal Variants（多版线稿轮换）；③ 低分辨率 Aging Proxy Map 动态压暗高负荷区 |
| **口袋/遮挡自动关闭** | `DozeSensors` 注册 `stk_stk3a7x Proximity Sensor Wakeup`，且 `DozeFeature.initDarkCount()` 具备暗光 5 分钟超时关闭（`300000ms`） | **直接 100% 复用** |
| **低电量 / 超级省电关闭** | `DozeFeature.refreshDozeShouldDisplay()` 检查 `SuperPowerSaveFeature.isBatterySaveOn()` 与 `mDisplayLowBatteryCtl && mIsLowBattery` | **直接 100% 复用**，并可在此基础上增加自定义低电量/高温/夜间降级策略 |
| **三档环境光自适应亮度** | `DozeScreenBrightnessAdapt` 每分钟亮光采样 1s 后写 `/proc/driver/lcd_aod_bl`（`0`/`1`/`2`） | **复用硬件档位控制，但必须叠加软件亮度预算钳制**（见第 8 节风险 4） |
| **UDC 屏下前摄 & 指纹保护区** | 原厂仅在底部留空避让指纹；UDC 区域 `Rect(518,0,598,90)` 在亮屏下有特殊像素排布 | **必须新增纯黑 Mask**：强制将 UDC 区域 `Rect(500, 0, 616, 110)` 与光学指纹区域 `Circle(558, 1858, r=120)` 涂为 `RGB(0,0,0)` |

---

## 7. 最小可行性验证实验方案（Phase 3 MVP）

在进入 Phase 4 图像处理前，先构建一个**极简 LSPosed 验证模块**（仅作用域 `com.android.systemui`），耗时约 10 分钟即可给出全部硬件硬指标的确定答案：

### 7.1 MVP 绘制内容（低亮度、短时测试）
Hook `AodViewController.initAodView(View rootView)`，在 `mRootView` 的 index 0 插入一个全屏 `1116×2480` 静态自定义 `View`（纯透明底，不启用任何 Animator/Handler 循环）：
1. **五点区域验证**：在以下 5 个位置各绘制一个 `40×40px` 低亮度十字/空心方框（`RGB(48,48,48)`，避开 UDC 与指纹区）：
   - 左上 `(80, 140)`
   - 右上 `(996, 140)`
   - 屏幕中央 `(538, 1220)`
   - 左下 `(80, 2320)`
   - 右下 `(996, 2320)`
2. **RM692H0 `0x39` 色深/灰阶探针**（关键附加验证）：在屏幕中下部左侧绘制一条 `200×24px` 的低灰阶渐变条（`RGB(8,8,8)` → `RGB(64,64,64)`）和三个纯色小块（低亮红/绿/蓝），用于肉眼确认 DDIC 在 `0x39` Idle Mode 下是否保持连续灰阶（而非 8 色 1-bit 量化）。
3. 临时将息屏显示设为“全天显示”（或在“轻触显示”下轻触验证，测试完立即还原）。

### 7.2 验收指标与采样命令
1. **视觉验收**：五点是否同时点亮、无裁剪/错位/闪烁/色阶断层/残影；亮屏切换与息屏光学指纹解锁是否完全正常；遮挡顶部距离传感器后是否正常灭屏。
2. **系统状态验证**（锁屏进入 AOD 并等待指纹图标自动熄灭 10 秒后采集）：
   ```bash
   # 验证处于原厂 DOZE + LP1 + 零刷新（静态帧）
   adb shell dumpsys display | grep -E 'mScreenState=|committedState'
   adb shell dumpsys SurfaceFlinger | grep -E 'powerMode=|PartialUpdate:|aod#'
   adb shell "su -c 'cat /proc/driver/lcd_state /proc/driver/lcd_aod_bl /sys/class/drm/sde-crtc-0/measured_fps'"
   # 预期：mScreenState=DOZE, powerMode=Doze, lcd_state=1, measured_fps=0.0 (frame_count:0)
   ```
3. **SoC Deep Sleep 验证**（拔掉 USB、关闭屏幕进入 MVP 全屏 AOD 静置 3 分钟，对比前后 `suspend_stats`）：
   ```bash
   adb shell "su -c 'cat /sys/power/suspend_stats/success'"
   # 静置 3 分钟（期间不发 ADB 命令），再次读取：
   # 预期：success 计数明显递增，dumpsys power 中 PowerManagerService.Display=0 且无残留 WakeLock
   ```

---

## 8. 尚未确认的硬件限制与风险

| 编号 | 风险 / 未确认项 | 影响 | 验证与规避措施 |
|---|---|---|---|
| **R1** | **RM692H0 `0x39` Idle Mode 的色深与低灰阶线性度** | 部分 OLED DDIC 在 `0x39` 下会降 bit（如 8-color 或 6-bit）导致低灰阶断层、偏色或 PWM 频闪 | Phase 3 MVP 灰阶探针实测；若低灰阶存在断层，在 Phase 4 线稿重建中通过抖动（Floyd-Steinberg / Bayer dithering）或调整最低灰阶阈值规避 |
| **R2** | **LP1 下的面板实际物理刷新率未知** | `measured_fps` 仅统计 SoC→DDIC 帧传输，无法直接读取 DDIC→面板内部自刷新率（RM692H0 在 `0x39` 下可能为 30Hz 或 60Hz，非 LTPO） | Phase 6 通过电池功耗对比（纯黑全屏 60Hz 亮屏 vs 原厂 AOD vs 全屏线稿 AOD）间接量化面板驱动基线功耗 |
| **R3** | **三档 AOD DBV 跨度极大（`0x0005` / `0x06DD` / `0x0FFE`）** | 中光档（DBV=1757）与强光档（DBV=4094）下，若全屏线稿使用固定像素值，可能导致局部亮度过高、功耗骤增和烧屏加速 | Hook `DozeScreenBrightnessAdapt.setLightValueToLcd(int)`，按档位动态压低线稿层 alpha/亮度上限（或可配置强制锁定低/中档） |
| **R4** | **光学屏下指纹（UDFPS）与 UDC 区域的光学/老化风险** | 指纹识别瞬间会切入 `aod-off-hbm-on`（DBV=4095），若自定义层未及时避让可能干扰识别或产生高亮度闪屏；UDC 区域像素密度低更易不均匀老化 | 在渲染管线中硬编码纯黑 Mask 永久避开 UDC（`Rect(500,0,616,110)`）与指纹区（`Circle(558,1858,r=120)`）；确保 `AodWindow` 保持 `"aod"` 标题以兼容 `zte_aod_layer` |
| **R5** | **当前用户主题（GIF 动画）与动画 WakeLock 的功耗干扰** | 实测用户当前 DIY GIF 主题导致 AOD 下 `measured_fps=4.3`，会显著拖累深睡率与功耗；此外原厂 `AodInOutAnimator` 每分钟位移会播放 1000ms 动画并持锁 1.2s | 全屏线稿模式应禁用 GIF/Video 动态主题，且全屏线稿层的 Pixel Shift 采用**无动画单帧瞬时更新** |
| **R6** | **屏幕全幅面点亮与面板 OPR / ACL 联动** | 虽然全屏扫描本身已由原厂支付，但分散在全屏的 5% 像素是否会触发 DDIC 内部 ACL（`0x55`）或电源轨电流变化需实测 | Phase 6 电池电量计（`charge_counter` 长时间差值 + `current_now`）实测五组功耗对照组 |

---

## 下一步建议

如认可本报告的结论与实验方案，我可以立即推进 **Phase 3：最小可行性验证（MVP）**——编写最小 LSPosed 测试模块（仅 5 点低亮度标记 + 灰阶探针），部署后与你一起验证视觉效果、LP1 状态、Deep Sleep 计数及指纹/距离传感器兼容性，确认无硬件隐患后再进入 Phase 4（稀疏线稿管线）与 Phase 5（多层防烧屏系统）。
