<div align="center">

# LinuxDo EN (unofficial)

**An unofficial English derivative of [xuemk/linuxdo-android](https://github.com/xuemk/linuxdo-android) — the native Android client for [linux.do](https://linux.do), with whole-app English translation, on-device post translation, and offline saved topics.**

[![Version](https://img.shields.io/badge/version-v1.7.0--en.4-blue)](https://github.com/YuuHiroko/linuxdo-android/releases/tag/v1.7.0-en.4)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B%20(API%2026%2B)-3ddc84)](#download--install)
[![License](https://img.shields.io/badge/license-non--commercial%20(custom)-orange)](./LICENSE)
[![Upstream](https://img.shields.io/badge/upstream-xuemk%2Flinuxdo--android-lightgrey)](https://github.com/xuemk/linuxdo-android)
[![Upstream PR](https://img.shields.io/badge/upstream%20PR-%2318%20English%20i18n-purple)](https://github.com/xuemk/linuxdo-android/pull/18)

[Download](#download--install) · [Features](#features) · [Language switching](#language-switching) · [Build](#build-it-yourself) · [License & compliance](#license--compliance) · [中文摘要](#中文摘要)

</div>

> [!IMPORTANT]
> **Unofficial derivative.** This is **not** the official app and is **not affiliated with xuemk or linux.do**. It is made under the upstream custom non-commercial [LICENSE](./LICENSE), which is kept verbatim in this repo. No ads, no commercial use, no tracking injection. All credit for the original client goes to **[xuemk](https://github.com/xuemk)** — please star and support the [upstream repo](https://github.com/xuemk/linuxdo-android).

## Why this fork?

The upstream client is excellent, but its UI is Chinese-only. This derivative adds a complete English layer so non-Chinese readers can use linux.do comfortably, while keeping every upstream feature (multi-account switching, DoH + ECH direct connect, long-lived sessions, themes, bookmarks, and more — see the [original upstream README](#original-upstream-readme) below).

English support is also being contributed back upstream: **[PR #18 — English (values-en) string resources + language switcher (batch 1)](https://github.com/xuemk/linuxdo-android/pull/18)**, following the discussion in [issue #16](https://github.com/xuemk/linuxdo-android/issues/16). If/when upstream merges full English support, prefer the official app.

## Features

Everything from upstream v1.7.0, plus:

- 🌐 **In-app language pill** — a floating `🌐 English` / `🌐 中文` toggle above the tab bar on every main tab (Home / Categories / Discover / Messages / Profile). One tap switches the whole UI instantly, no logout or restart.
- 🇬🇧 **Whole-app English UI** — 3,200+ UI strings translated: home tabs, Me-page grid, settings, dialogs, relative times ("Just now", "5 min ago"), and more. Settings switcher: **System / English / 中文** (English phone locale = English UI by default).
- 🏷️ **Translated server labels** — linux.do category names （开发调优 → Development & Tuning, 积分乐园 → Points Paradise, …), badge names （自传作者 → Autobiographer, 基本用户 → Basic User, …) and tags are display-translated, with machine translation as fallback for unknown labels.
- 📝 **On-device post translation (ML Kit)** — topic titles, excerpts, and post bodies auto-translate to English in English mode, preserving images, links, code blocks, and polls. Per-post `🌐 Translate` ⇄ `🌐 Translated · Show original` toggle. Free, no API key, runs on-device after a one-time ~30 MB model download, then works offline. Toggles in Settings.
- 📥 **Offline saved topics** — save any topic from its menu for offline reading, plus a bounded auto-cache of recently viewed topics. Manage them in **Settings → Offline topics** (list, sizes, delete, read offline).
- 🔖 **Bookmarks** — Discourse-synced bookmark toggle + My Bookmarks list (already implemented upstream in v1.7.0, kept as-is).
- 🆔 **Installs beside the original** — changed `applicationId` (`org.yuuhiroko.linuxdo.en`), differentiated name/icon, upstream in-app update endpoints disabled/repointed to this fork, as the LICENSE requires.

### Screenshots

<!-- TODO: add real screenshots of LinuxDo EN (home in English, language pill, translated post, offline topics). No placeholder/fake images are used. -->
_Screenshots coming soon. In the meantime, the upstream screenshots in the [original README](#original-upstream-readme) below show the base UI this derivative builds on._

## Download & install

- **Latest release:** [v1.7.0-en.4](https://github.com/YuuHiroko/linuxdo-android/releases/tag/v1.7.0-en.4) · [All releases](https://github.com/YuuHiroko/linuxdo-android/releases)
- **APK:** `LinuxDo-EN-unofficial-debug.apk` (121,949,619 bytes)
- **SHA-256:** `8b63477fe64d7416e07bdec86c4887c201a5fd3c247566aa550640abee5512d3`
- **Package:** `org.yuuhiroko.linuxdo.en` · **Version:** 1.7.0-en.4 (versionCode 103) · **Requires:** Android 8.0+ (API 26+)

Install steps:

1. Download the APK from the release page and verify the SHA-256 above.
2. Allow "install unknown apps" for your browser/file manager when Android asks.
3. Install — it sits **beside** the official app, it does not replace it. Newer en.x builds install over older en.x builds.
4. Log in with **your own** linux.do account. First switch to English downloads the ~30 MB ML Kit translation model once (needs internet + Google Play services); after that, post translation works offline.

> [!NOTE]
> This is a debug-signed personal build, not a Play Store release. Only download it from this repo's Releases page.

## Language switching

Three ways, all persisted:

1. **Floating pill** — tap `🌐 English` / `🌐 中文` above the tab bar inside the app.
2. **Settings → Language** — System / English / 中文.
3. **Auto-translation toggles** — Settings → Auto-translate titles / Auto-translate posts (both ON by default in English mode), with translation-model status shown there.

Chinese mode is the original upstream UI, unchanged.

## Build it yourself

Requirements: JDK 17/21, Android SDK 36.

```bash
git clone https://github.com/YuuHiroko/linuxdo-android.git
cd linuxdo-android
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Or build with **GitHub Actions** on your own fork: the fork's GitHub Actions workflow builds `assembleDebug` and uploads the APK as a workflow artifact.

## License & compliance

This derivative follows the upstream **custom non-commercial license** ([LICENSE](./LICENSE), kept verbatim):

- ✅ Free, non-commercial, **no ads**, no paywalled features, no tracking/telemetry injection
- ✅ Attribution kept: original author **xuemk**, original repo https://github.com/xuemk/linuxdo-android, modifications listed in this README
- ✅ Clearly marked **unofficial** derivative, differentiated name (**LinuxDo EN (unofficial)**) and icon
- ✅ `applicationId` changed to `org.yuuhiroko.linuxdo.en` (does not reuse `org.linuxdo.android`)
- ✅ Upstream in-app update endpoints disabled; releases/update checks repointed to this fork
- ❌ Do not sell it, rebrand it commercially, or present it as official

Third-party components (GeckoView / OkHttp / AndroidX / Jsoup / ML Kit, etc.) remain under their own licenses.

## Please use it responsibly

- Use **your own account only** — never lend, buy, or sell linux.do accounts.
- **No automation:** no auto-posting, auto-replying, scraping, or bulk harvesting. Auto-replying is a zero-tolerance red line on linux.do and can get your account permanently banned. This client adds translation and offline reading only — post like a human, manually.
- Respect the [linux.do guidelines](https://linux.do/guidelines). This project is not affiliated with or endorsed by linux.do.

## Credits

- **[xuemk](https://github.com/xuemk)** — author of the original [linuxdo-android](https://github.com/xuemk/linuxdo-android). All core client work is theirs.
- The [LINUX DO](https://linux.do/) community.
- English translation, post-translation, and offline additions in this derivative by [YuuHiroko](https://github.com/YuuHiroko), contributed back upstream in [PR #18](https://github.com/xuemk/linuxdo-android/pull/18).

## 中文摘要

**LinuxDo EN（非官方）** 是 [xuemk/linuxdo-android](https://github.com/xuemk/linuxdo-android) 的非官方英文衍生版，遵循上游自定义非商业 [LICENSE](./LICENSE)（原文保留）：免费、无广告、非商业，保留原作者署名与原仓库链接，显著标注非官方，`applicationId` 已改为 `org.yuuhiroko.linuxdo.en`，应用名称/图标已区分，上游应用内更新地址已关闭并指向本 Fork。

主要改动：应用内悬浮语言切换按钮（English/中文）、全应用英文界面（3200+ 文案）、分类/徽章等服务器标签翻译、ML Kit 设备端帖子/标题翻译（可查看原文）、离线保存话题。英文国际化也已通过 [PR #18](https://github.com/xuemk/linuxdo-android/pull/18) 回馈上游（见 [issue #16](https://github.com/xuemk/linuxdo-android/issues/16)）。

下载见 [Releases](https://github.com/YuuHiroko/linuxdo-android/releases)。请使用自己的账号，禁止自动发帖/自动回复/抓取，遵守 [linux.do 社区准则](https://linux.do/guidelines)。本项目与 xuemk 及 linux.do 无隶属关系。

---

## Original upstream README

_The following is the original README from [xuemk/linuxdo-android](https://github.com/xuemk/linuxdo-android), kept for reference and attribution. Download links and version info below refer to the **official** app, not this derivative._

# LinuxDo Android

专为 L 站（`linux.do`）打造的 Android 原生客户端，兼顾极致流畅度与长效会话稳定性。

> **直连免梯 · 长效不掉盾 · 热门级高颜值 · 多账号秒切 · 极致丝滑**  
> 告别浏览器频繁弹盾与梯子节点断连，享受纯正的原生刷帖体验！

<img width="1024" height="637" alt="linuxdo-v140" src="https://github.com/user-attachments/assets/b0527b2a-be4e-4567-8a0c-16acbed56e27" />


---

## 💡 直击痛点：告别折腾，体验升级

| 常见痛点（Web / 旧体验） | LinuxDo Android v1.7.0 解决方案 |
|:---|:---|
| **界面单调呆板？**<br>论坛排版看久了审美疲劳，缺少现代 APP 的精致质感 | **全局实时毛玻璃 & 大屏左右分栏**<br>Android 12L+ 全局硬件级实时毛玻璃与 6 款多彩轻主题随心切换；平板/折叠屏支持左列表右正文可拖拽分栏；大图/小图/无图三种模式自由搭配 |
| **大号小号来回切？**<br>小号看帖大号发帖，每次切换都要退登重新输账号甚至过盾 | **应用内多账号秒切**<br>多账号热插拔隔离架构，会话、草稿、角标互不串扰，一键无感丝滑切换 |
| **升级/保级进度心里没底？**<br>不知道自己差几个已读、几个赞才能升下一级 | **原生等级积分与升保级进度资产卡**<br>个人中心原生集成展示积分站数据卡片，升级条件、未达标细项与差额一目了然 |
| **卡在 CF 盾？**<br>“请证明你不是机器人...我真的是活人啊！”频繁转圈甚至 403 | **核心架构长效不掉盾**<br>精准解耦会话凭证与设备级 Cloudflare Clearance，遇盾智能熔断，长效保持登录状态 |
| **折腾梯子？**<br>“节点又挂了？！不挂打不开，挂了又卡” | **原生 DoH + ECH TLS 安全直连**<br>内置原生网络层加密 SNI，绕过 LocalDNS 污染与域名阻断，国内网络免梯直连秒开 |
| **回复消息不及时？**<br>别人回帖半天看不到提醒，错过了最佳吹水时机 | **前台秒级轮询 + 后台保活通知**<br>前台未读消息 5～10 秒极速感知，搭配主流 ROM 桌面未读角标与后台多维守护 |
| **发帖/互动功能受限？**<br>发话题需要跳回网页版，回复容易丢失未保存草稿 | **全能创作与所见即所得编辑**<br>完整支持发布新话题、图文混排编辑、本地草稿箱自动秒级保存与多图上传预览 |

---

## 🌟 核心优势与功能特性

### 1. 🎨 UI 全面重构 & 6 种多彩轻主题
- **对标热门主流 APP 的高颜值排版**：全面优化页面间距、卡片倒角与视觉层次，带来更纯粹、通透的原生现代阅读体验。
- **支持大图、小图、无图三种浏览模式**：全方位满足沉浸图文、紧凑高密与纯文本极简省流的多样阅读偏好，大图沉浸、小图精致、无图极简，想怎么看就怎么看。
- **6 款多彩轻主题与实时毛玻璃**：支持浅色 / 深色 / 跟随系统及 6 款定制轻主题，Android 12L+ 全局启用硬件级实时毛玻璃（顶栏、底栏、悬浮胶囊）。
- **平板与折叠屏左右分栏**：横屏或展开窗口 `≥ 680dp` 自动双栏浏览，分隔线可拖拽记忆，折叠屏开合无损保留阅读进度。
- **个性定制与快捷操作**：提供四档可视化透明度/字号微缩预览设置、一体式可拖拽合体悬浮胶囊，以及可自选排序的桌面长按快捷菜单。

### 2. 👥 应用内多账号无感切换
- **一键热插拔切换**：支持存储多账号凭据，在个人中心或侧边栏一键秒切，无需繁琐的退出与重新登录。
- **多维度安全隔离**：不同账号间的会话凭证、独立草稿箱、未读角标与个性化配置严格隔离，彻底告别串号隐患。

### 3. 🏆 原生等级积分与升保级资产卡
- **升级必备神器**：个人中心原生集成 L 站等级积分站卡片，清晰呈现当前等级、升级所需项及各项达标差额，升保级心中有数。

### 4. 🛡️ 原生 DoH + ECH TLS 安全直连（免代理突破阻断）
- **真·加密直连**：基于原生二进制网络层，全面支持 **DoH (RFC 8484)** 与 **ECH (RFC 9460)** 加密 ClientHello，彻底隐藏 SNI 目标域名，国内网络直连访问不阻断。
- **预置多路优选节点**：内置国内三网优选直连节点（如 L 站专属优选节点等），支持多路端到端真实测速与毫秒级延迟展示。
- **高可用容灾与网络自愈**：主节点异常时秒级自动故障转移，并提供一键网络自愈与底层 DNS 兜底保护。
- **智能 VPN / 组网 / 跳广分流感知**：全面适配常规代理、Tailscale 组网、AdGuard 及本地跳广 VPN；开启「代理环境保持 DoH」即可免手工配分流保持物理网络/隧道内 DoH + ECH 直连，显著降低代理 IP 触发安全验证概率。
- **音视频磁盘缓存与动态列表**：接入 Media3 256MB LRU 本地音视频缓存支持二次秒播；支持评论数与查看数三层静默更新、404 死帖自动剔除与列表配图防剧透折叠保护。

### 5. 🔒 核心会话长效稳定不掉盾
- **精准解耦凭据架构**：严格遵循 Cloudflare 验证指纹规范，将论坛账号会话（`_t`）与设备级过盾指纹凭证（`cf_clearance`）精准解耦置换，彻底攻克 `CSRF 403` 与频繁跳盾难题。
- **安全挑战无缝闭环**：偶发人机验证在独立安全弹层内无感闭环，并通过连续静默探测自动重放业务请求，日常刷帖告别 CF 盾死循环与转圈。

### 6. 🔔 本地推送通知与桌面未读角标
- **前台未读消息极速感知**：前台未读角标轮询与后台设置解耦，停留页面时 5～10 秒高敏轮询，时效性拉满。
- **高可靠多维保活**：支持「亮屏抢跑即刻拉取 + 退回桌面即时刷新 + 息屏硬件阶梯闹钟」，强力穿透各品牌国产系统（MIUI/HyperOS、HarmonyOS、MagicOS、ColorOS、OriginOS 等）的后台冻结。

### 7. ✍️ 全能创作发布与互动升级
- **支持发布新话题**：完整支持选择主/子分类、标签（Tags）、标题输入、正文撰写与附件上传。
- **所见即所得图文混排编辑**：评论与发帖支持所见即所得编辑器，支持 Markdown 语法快捷插入、原生图片插入及缩略图快速移除。
- **丰富互动与创作打赏**：帖内他人楼层支持 **LDC 积分打赏**（快捷/自定义金额与留言）、**Mermaid 图表离线高清渲染**与导出 PNG、Markdown 一屏极简导出（主帖/全帖评论），以及表情回应、收藏、待审内容与 Lv3+ 邀请链接管理。

### 8. 📌 个性化定制与版块管理
- **分类自定义排序**：在“分类”页面长按卡片自由拖拽调整顺序，把常用的版块统统置顶在前，本地永久记忆且支持一键恢复默认。
- **关注版块双向同步**：自选关注版块与 L 站 Web 端双向实时同步，多端无缝协同。
- **话题 4 档通知级别**：支持单帖精细化设置「关注 / 跟踪 / 常规 / 免打扰（Muted）」，彻底屏蔽不想关注的话题动态。

### 9. 🚀 应用内流式无感更新
- **安全与流式体验**：原生流式下载进度实时展示，支持 SHA256 哈希完整性自动校验，下载完成一键无缝拉起系统安装器。

### 10. 💎 纯正原生开发与细节打磨
- **Kotlin + Jetpack Compose 全原生构建**：拒绝套壳，包体轻盈；全屏跟手侧滑返回动效，本地分类缓存预热实现冷启动秒开。
- **外观与主题**：完美适配浅色 / 深色 / 跟随系统三档外观，配合多彩轻主题自由搭配。
- **站长专属彩蛋**：定制站长 neo 专属方形头像展示，深度致敬 L 站社区。
- **全能安全登录**：支持账号密码 / 邮箱验证码登录、**2FA 两步验证（TOTP 动态口令与恢复码）**、L 站风控网页授权一键认证，以及**跨设备二维码 / 口令 10 分钟临时密钥快捷登录**。
- **一键诊断导出**：设置页底部直接提供全量脱敏诊断日志导出，方便问题快速定位排查。

---

## 📥 最新版本下载

- **当前版本**：`v1.7.0`
- **APK 下载**：[前往 Releases 下载 `linuxdo-1.7.0-release.apk`](https://github.com/xuemk/linuxdo-android/releases/latest)
- **SHA-256**：`966662DB1AA3C9D568BF511B295F03971C3335DFBEFD841DCFB7F95714BA8D15`

---

## 致谢 / Acknowledgements

- **L 站原贴**：https://linux.do/t/topic/2998703
- 感谢 [LINUX DO](https://linux.do/) 社区佬友们的建议、测试与支持！
- Special thanks to the [LINUX DO](https://linux.do/) community for feedback and support.

---

## 📜 授权协议与衍生版本说明

本项目采用 **非商业授权协议**（详见根目录 [LICENSE](./LICENSE)）：

- **允许**：个人学习、修改源码、公开维护 Fork，以及免费编译并分发非官方衍生 APK。
- **禁止**：**严禁任何商业用途**（包括但不限于收费下载、付费解锁、商业套壳、导流变现等），**严禁植入任何广告、推广弹窗或未告知用户的追踪代码**。
- **衍生版发布要求**：
  1. 保留原作者署名、原仓库链接及 `LICENSE`，并显著标注为**非官方衍生版本**且说明主要改动；
  2. 必须修改 `app/build.gradle.kts` 中的 `applicationId`（勿复用 `org.linuxdo.android`），避免与原版安装冲突；
  3. 必须修改或关闭 `Config.kt` 中指向原仓库的 `version.json` / Releases 应用内更新地址，并区分应用名称/图标；
  4. 仓库内附带文件与组件仅限随本项目或其免费非商业无广告衍生版本一同使用和分发，不得单独拆分用于其他项目或商业用途；
  5. 项目所依赖的第三方开源组件（GeckoView / OkHttp / AndroidX / Jsoup 等）仍需遵守其各自原有协议。
