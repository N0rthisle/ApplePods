<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="android/app/src/main/res/drawable-xxxhdpi/applepods_dark.png" />
  <source media="(prefers-color-scheme: light)" srcset="android/app/src/main/res/drawable-xxxhdpi/applepods_light.png" />
  <img src="android/app/src/main/res/drawable-xxxhdpi/applepods_light.png" width="108" alt="ApplePods 图标" />
</picture>

# ApplePods

**让 AirPods 更好地融入澎湃系统**

[![Release](https://img.shields.io/github/v/release/N0rthisle/ApplePods?include_prereleases&label=release)](https://github.com/N0rthisle/ApplePods/releases)
[![Stars](https://img.shields.io/github/stars/N0rthisle/ApplePods?style=flat&color=007EC6)](https://github.com/N0rthisle/ApplePods/stargazers)
[![Issues](https://img.shields.io/github/issues/N0rthisle/ApplePods)](https://github.com/N0rthisle/ApplePods/issues)
[![Android](https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&logoColor=white)](https://github.com/N0rthisle/ApplePods/releases)
[![Xposed](https://img.shields.io/badge/Xposed-API%20101-5C6BC0)](https://github.com/N0rthisle/ApplePods/releases)
[![License](https://img.shields.io/github/license/N0rthisle/ApplePods?color=orange)](LICENSE)

</div>

> [!IMPORTANT]
> **ApplePods 完全开源免费**，所有功能无需付费、订阅或激活码，请勿向第三方购买。

---

## 界面预览

| 耳机主页 | 控制中心联动 |
| :---: | :---: |
| <img src="assets/screenshots/home.jpg" height="480" alt="耳机主页" /> | <img src="assets/screenshots/control-center.jpg" height="480" alt="控制中心联动" /> |
| 实时电量、聆听模式与空间音频控制 | 设备互联电量、噪声控制与空间音频双向同步 |

---

## 功能简介

ApplePods 是一款面向小米 / 澎湃 OS 打造的开源 AirPods 伴侣应用，采用澎湃风格界面（支持跟随系统 / 浅色 / 深色主题），在 Android 设备上提供完整的 AirPods 电量查看、聆听模式、空间音频、智能佩戴控制，以及与澎湃系统深度融合的连接提示与控制中心联动体验。

| 功能 | 非 Root | Root |
| --- | :---: | :---: |
| 实时电量与设备信息（电量查看、重命名、固件信息） | ✅ | ✅ |
| 聆听模式（主动降噪 / 通透 / 自适应及强度 / 关闭 / 单耳降噪） | ✅ | ✅ |
| 智能音频与佩戴（入耳检测、对话感知、个性化音量、睡眠检测、优化充电） | ✅ | ✅ |
| 操控与手势（左右耳长按、通话控制、麦克风选择、音量滑动、头部手势） | ✅ | ✅ |
| 自定义均衡器与锁屏通知播报 | ✅ | ✅ |
| AirPods Pro 3 心率监测 | ✅ | ✅ |
| 原生连接提示（顶部实况窗、底部电量弹窗、通知栏与锁屏连接卡片） | ❌ | ✅ |
| 控制中心联动（设备互联电量、降噪与空间音频双向同步） | ❌ | ✅ |
| 空间音频（关闭 / 固定 / 头部追踪） | ❌ | ✅ |
| 多设备自动切回 & 未佩戴断开音频 | ❌ | ✅ |
| 模拟 Apple 设备（多设备切换、助听、通透自定义、听力保护） | ❌ | ✅ |
| Keep 心率同步（AirPods Pro 3，支持自动拉起心率监测） | ❌ | ✅ |
| 系统级配套（系统蓝牙电量与名称同步、均衡器实时频谱、应用内重启作用域） | ❌ | ✅ |

> [!NOTE]
> - **非 Root 使用前提**：依赖系统已修复 Android 蓝牙底层 Bug，原生需要 **Android 17**（以及部分已提前合入该修复的 Android 16 系统，如部分 Pixel、OPPO / 一加 / 真我机型）。
> - **澎湃 OS 特别说明**：澎湃 OS 官方自带 AirPods 兼容服务，在非 Root 环境下（即便后续升级至 Android 17）仍可能与本应用抢占耳机连接控制权，导致连接不稳定或控制异常；澎湃 OS 设备建议在 **Root 环境（含 LSPosed）** 下使用，由模块统一接管以避免冲突。

---

## 支持机型

- **AirPods**：AirPods 1 / 2 / 3 / 4 / 5
- **AirPods Pro**：AirPods Pro 1 / 2 / 3
- **AirPods Max（实验性）**：AirPods Max（Lightning / USB-C） / AirPods Max 2

---

## 安装与使用

- **系统要求**：Android 13 及以上，面向小米 / 澎湃 OS 优化
- **运行条件**：完整体验需要 **Root 权限** 与 **LSPosed**（能力区别见上方[功能简介](#功能简介)）

### 快速上手
1. 前往 [Releases](https://github.com/N0rthisle/ApplePods/releases) 下载并安装最新 APK。
2. 打开应用并跟随首次引导授予蓝牙、电话权限，同时开启**电池无限制**与**自启动**。
3. 授予 **Root 权限**，并在 **LSPosed** 中启用 ApplePods，勾选以下作用域：
   - 蓝牙（`com.android.bluetooth` / `com.google.android.bluetooth`）
   - 蓝牙扩展（`com.xiaomi.bluetooth`）
   - 设备互联（`com.milink.service`）
   - 设置（`com.android.settings` / `com.google.android.settings`）
   - Keep（`com.gotokeep.keep`）
4. 在应用「设置 → 重启作用域」中重启已勾选的作用域（或重启手机），即可连接耳机使用。

---

## 反馈

使用中遇到问题，可在应用「设置 → 故障排查」导出日志后前往 [Issues](https://github.com/N0rthisle/ApplePods/issues) 反馈。

---

## 致谢

ApplePods 的诞生离不开以下项目的支持

- [LibrePods](https://github.com/librepods-org/librepods) - 上游项目
- [HyperPods](https://github.com/Art-Chen/HyperPods)
- LibrePods Xiaomi Fix - CkYtxwz
- [AirPodsDesktop](https://github.com/SpriteOvO/AirPodsDesktop)
- [Miuix](https://github.com/compose-miuix-ui/miuix)
- [HyperLight](https://github.com/KiminonawaResa/HyperLight) - 提供了引导页思路

---

### 赞赏支持

如果 ApplePods 对你有帮助，欢迎点一个 **Star** 支持，也可以通过下方赞赏码或在应用「关于」页向作者 [@N0rthisle](https://github.com/N0rthisle) 赞赏：

| 微信赞赏 | 支付宝捐赠 |
| :---: | :---: |
| <img src="android/app/src/main/res/drawable-nodpi/donation_wechat.jpg" height="220" alt="微信赞赏" /> | <img src="android/app/src/main/res/drawable-nodpi/donation_alipay.jpg" height="220" alt="支付宝捐赠" /> |

---

- 本项目采用 **[GNU General Public License v3.0](LICENSE)** 协议开源。
- **免责声明**：本项目为独立的开源社区项目，与 Apple Inc. 及小米集团无官方关联。
