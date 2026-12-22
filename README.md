<p align="center">
  <img src="icon.png" alt="Farside" width="140">
</p>
<h1  align="center">Farside</h1>

<p  align="center">
  <a href="./README_EN.md">English</a> · <a href="https://github.com/chuan2033/Farside">项目主页</a>
</p>

<p  align="center">
 小米 17 Pro 系列的背屏增强模块，基于 Modern Xposed（LSPosed）。<br>
 背屏小部件、实时歌词、录屏与投屏，并同步 18 Pro Max 的背屏个性化和应用卡。
</p>

<p  align="center">
  <a href="https://github.com/chuan2033/Farside/releases"><img alt="GitHub Release" src="https://img.shields.io/github/v/release/chuan2033/Farside?display_name=release"></a>
 <a href="https://github.com/chuan2033/Farside/stargazers"><img alt="GitHub Repo stars" src="https://img.shields.io/github/stars/chuan2033/Farside?style=flat"></a>
 <a href="https://github.com/chuan2033/Farside/issues"><img alt="GitHub Issues" src="https://img.shields.io/github/issues/chuan2033/Farside"></a>
  <a href="https://developer.android.com/"><img src="https://img.shields.io/badge/Android-16%2B-3DDC84?logo=android&logoColor=white" alt="Android"></a>
 <a href="https://github.com/LSPosed/LSPosed"><img src="https://img.shields.io/badge/Framework-LSPosed%20%2F%20Xposed-5C6BC0" alt="Framework"></a>
</p>

## 功能

**亮屏与息屏**

| 功能 | 默认 | 说明 |
| --- | --- | --- |
| 背屏息屏时间 | 跟随系统 | 一直亮屏或 1 / 3 / 5 / 10 / 30 分钟后息屏，只作用于背屏 |
| 游戏时保持背屏常亮 | 关 | 横屏游戏时系统会关背屏，开启后保持常亮，增加耗电发热 |
| 定时关闭背屏 | 关 | 每天时间窗内黑屏或息屏，不被通知、双击点亮，到点恢复 |
| 按应用禁止双击亮屏 / 熄屏 | 关，名单为空 | 主屏前台是名单里的应用时双击不点亮背屏；背屏当前是名单里的应用时双击不熄屏 |

**背屏壁纸**

| 功能 | 默认 | 说明 |
| --- | --- | --- |
| 禁用背屏长按切换壁纸 | 开 | 长按不进编辑 |
| 定时切换背屏壁纸 | 关 | 每 1 / 5 / 15 分钟或自定义间隔，顺序或随机切换；背屏可见时计时 |
| 移除壁纸数量限制 | 开 | 解除主题壁纸 15 张限制 |
| 修复壁纸应用失败 | 关 | 修复资源访问与应用状态同步 |
| 视频壁纸 | 关 | 亮屏后继续播放；解除限制（不裁到 6 秒、不压到 30 帧 1080p）；保留声音，跟随媒体音量 |

**背屏内容**

| 功能 | 默认 | 说明 |
| --- | --- | --- |
| Farside 音乐卡片 | 开 | 接管背屏自带的音乐卡片：明暗流动的单色背景、逐字歌词与翻译；点封面切到封面模式，长按歌词后上下拖动浏览 |
| 封面取色 | 封面主色 | Farside 音乐卡片背景的取色方式。「封面主色」：整张背景用歌曲封面的主色，从左上到右下由亮到暗，流动时只有明暗变化；「小米取色」：和背屏自带音乐卡片同一套 MiPalette 配色，深色底、主色亮光，右侧带一团邻近色，系统没有这套取色库时用封面主色。黑白封面用深灰，没有封面时用蓝灰色。电量环始终和卡片同色 |
| 显示进度条 | 关 | Farside 音乐卡片显示播放进度条；封面模式同时显示已播放 / 剩余时长，可拖动跳转 |
| 背屏实时歌词 | 关 | 歌词来自 SuperLyric 或词幕（Lyricon）。歌词来源默认「自动」：两家都订阅，按卡片正在播放的 App 取内容更完整的一份；也可以只用 SuperLyric 或只用词幕。可选息屏时也显示歌词。「歌词显示」里可调 Farside 音乐卡片的歌词字号（70%–130%）、对齐方式（左对齐 / 居中）、歌词下方显示翻译或音译、没有歌词时停在封面或显示「暂无歌词」和专辑名；还可以按播放器指定歌词来源和时间偏移（±3 秒，对两种卡片都生效）。背屏中心的自带音乐卡片有「沉浸式歌词」多行歌词页时，SuperLyric 或词幕的整首歌词也交给这个页面，系统名单以外的播放器同样出现歌词按钮；元数据里自带歌词的播放器（QQ 音乐、网易云音乐等）仍用自己的歌词；SuperLyric 或词幕给了同一首歌的逐字歌词时改用逐字歌词。有逐字时间时，歌词页当前句和 Farside 音乐卡片一样逐字点亮：唱过的字提亮并微微上浮，一秒以上的长音唱的时候略微放大并发光；息屏时同样逐字点亮，换句也有滚动动画。由歌词页显示歌词的播放器，卡片歌名行保持歌名，息屏是否显示歌词按系统的「常亮显示歌词」设置 |
| 背屏音乐控件白名单 | 系统内置名单 | 追加可以显示背屏音乐卡片的应用 |
| 背屏小部件 | 无 | 在背屏顶部往下滑显示，避开摄像头区域，最多 6 个 |
| 背屏实时通知 | — | 检查背屏中心是否支持实时通知，并提供两分钟的演示通知 |
| 移除应用卡数量限制 | 开 | 解除背屏应用卡数量上限 |
| 禁用背屏保护提示 | 关 | 拦截「先熄灭正屏」的提示 |
| 修复人脸录入兼容 | 关 | AI 陪伴要求录入人脸时打开 |

**背屏应用**

| 功能 | 默认 | 说明 |
| --- | --- | --- |
| 背屏桌面 | — | 点背屏上的 Farside 应用卡打开快捷面板，点应用在背屏启动，长按置顶（最多 8 个）。「主屏最近使用」列出主屏最近用过的应用（最多 6 个），点一下把主屏上的这个任务移到背屏继续使用。需要先解锁主屏 |
| 应用投放到背屏 | — | 控制中心「投到背屏」磁贴或快捷面板的「投放」卡片，把当前应用在主屏和背屏之间切换 |
| 背屏密度 | 280 dpi | 不调整 / 320 / 280 / 240 / 220 / 200 dpi，越小布局越宽，应用离开背屏后恢复 |
| 投到背屏时也调整密度 | 开 | 投到背屏的应用也按背屏密度显示，拉回主屏后恢复 |
| 投到背屏后关闭主屏 | 关 | 用磁贴或「投放」卡片投到背屏后，主屏自动熄屏并锁屏，应用在背屏继续显示；更新模块后重启一次手机。详见下方说明 |
| 恢复背屏官方密度 | 按钮 | 确认后关闭或移回背屏上打开的应用，清除背屏的自定义密度（包括 `wm density` 设置的值），并重启背屏中心 |
| 背屏应用避开摄像头 | 关 | 全屏视频、游戏等应用不再显示到摄像头下方，可用宽度变窄；系统自带应用、原生适配背屏的应用，以及由它们打开的界面（如背屏相机拍照后点缩略图打开的照片预览）保持原有布局；更新模块后重启一次手机 |
| 背屏录屏 | — | 需要 root，可暂停，视频保存到 `Movies/Farside` |
| 带壳录屏 | 关 | 录好的视频套上手机背面外观，外壳与系统背屏带壳截图相同。可选完整机身或上半部，背壳颜色可选黑色、白色、紫色、绿色（默认本机颜色）。每种颜色的外壳第一次使用时从小米公开资源服务器下载（约 1 MB），之后离线可用；外壳拿不到时保存无壳视频。目前支持 17 Pro 与 17 Pro Max |

背屏按超时息屏后，从背屏桌面打开或投到背屏的应用会保留；背屏再次亮起且手机已解锁时自动回到背屏。

「投到背屏后关闭主屏」的使用方法：

1. 在「背屏应用 → 应用投放到背屏」打开开关，更新模块后第一次使用前重启一次手机。
2. 在主屏打开要投的应用，点控制中心「投到背屏」磁贴，或在背屏快捷面板点「投放」卡片。
3. 应用移到背屏后，主屏自动熄屏并锁屏，背屏不跟着熄灭，按「背屏息屏时间」自己熄屏。视频等会保持亮屏的应用一直显示。
4. 背屏息屏后，应用可能被背屏首页盖住，解锁手机后自动回到背屏。
5. 要回到主屏，再点一次磁贴或「投放」卡片拉回主屏，然后按电源键点亮主屏。

快捷面板「主屏最近使用」把应用移到背屏时不关闭主屏。

**电量与其它**

| 功能 | 默认 | 说明 |
| --- | --- | --- |
| 背屏电量环 | 关 | 沿摄像头轮廓显示电量，每 1% 更新；充电、低电量、普通状态分别配色，数字电量、线条大小与粗细、充电流光、低电量阈值可调 |
| 听歌时跟随封面取色 | 鲜艳色 | 使用 Farside 音乐卡片时，电量环始终和卡片同色（低电量除外），这一项用于背屏自带音乐卡片：播放音乐时电量环改用歌曲封面的颜色，低电量仍用低电量颜色。可选「关」「鲜艳色」（封面里最鲜艳的颜色，亮度拉满）「小米取色」（照用背屏自带音乐卡片的整套 MiPalette 配色：线条从主色渐变到邻近色，底轨用深色，数字电量和充电流光用亮色；黑白封面用灰色系） |
| 充电时也跟随封面 | 关 | 用于背屏自带音乐卡片，「听歌时跟随封面取色」不是关时显示；打开后充电时听歌，电量环和充电流光也改用封面颜色 |
| AOD 显示电量环 | 开 | 背屏息屏显示时继续显示电量环和数字电量；为减少烧屏，线条按「AOD 线条粗细」画（默认 6，亮屏线条更细时取亮屏的值），线条和底轨透明度降到 60%，不画流光，听歌时颜色和亮屏一样跟随封面取色（规则同上两项），位置每 2 分钟在 ±3 像素内移动一次；粗细不超过 6 时没有一直点亮的像素。进出息屏时粗细、亮度和颜色随背屏卡片一起平滑过渡 |
| 开启18pro系列背屏新功能 | 开 | AI 背屏入口、机型与下载适配、应用卡解锁、智能助理应用卡商店适配、AI 索引同步 |
| 模块入口 | 妙享背屏 | 入口放在主题壁纸的妙享背屏设置页，或系统设置首页的顶部 / 中部 / 底部，也可以关闭 |
| 配置备份 / 恢复 | — | 导出全部设置到存储根目录 `Farside-config.json`，可读回 |
| 检查更新 | 开 | 有新版本时弹窗显示更新说明，在 App 内下载，下载完点「安装」交给系统安装器 |

小米 17 Pro Max 从 OS4.0.10.0 内测起系统自带 18 Pro 系列背屏功能。Farside 检测到后，「开启18pro系列背屏新功能」和「修复人脸录入兼容」置灰，相关功能交给系统；旧系统上照常由模块开启。

外观支持系统/浅色/深色、动态取色、普通/悬浮底栏、液态玻璃（后两者默认关）。功能页角标显示已开启数量，四种底栏都以图标角标显示，可在设置里隐藏。

功能页顶部有搜索框，可以按名称、说明或所在页面搜索功能和设置；点结果会打开所在页面，滚动到对应的那一行并短暂高亮。

背屏自带音乐卡片的小米取色由模块修正（始终生效）：五处取色依次进行，背景、歌词和圆圈的颜色出自同一首歌；黑白、灰色、米色这类取不出主色的封面改用灰色系配色（原本是内置的蓝色）；缩图时带过滤取样。

电量环按 popsicle 的 976 × 596 校准，颜色优先读 SystemUI 电池资源；离开背屏桌面释放绘制层。18 Pro 总开关切换会请求重启背屏、主题壁纸和智能助理。

## 安装

- Android 16+（API 36），LSPosed 或兼容 Modern Xposed 的框架。
- Hook 依赖宿主类与方法签名，系统或宿主更新后需重新核验。实测机型：小米 17 Pro Max（popsicle / 2509FPN0BC），HyperOS 4。

启用模块并勾选 5 个作用域，重启手机：

| 作用域 | 用途 |
| --- | --- |
| `system` | 背屏保护提示、双击亮屏 / 熄屏拦截、息屏时间、游戏保持亮、定时关闭、背屏应用的密度与投放、避开摄像头 |
| `com.xiaomi.subscreencenter` | 长按、壁纸轮换、视频壁纸续播与声音、应用卡与快捷面板、小部件、音乐卡片与歌词、电量环 |
| `com.android.thememanager` | 壁纸数量 / 应用修复、妙享背屏设置页入口、视频壁纸导入限制与音轨、AI 与人脸兼容 |
| `com.miui.personalassistant` | 智能助理的背屏应用卡商店适配 |
| `com.android.settings` | 系统设置首页的 Farside 入口；在「模块入口」选择系统设置时 App 会请求这个作用域 |

「重启作用域」会重启背屏中心、主题壁纸、智能助理等宿主；勾选系统会整机重启。亮屏与息屏、背屏壁纸、背屏内容、背屏应用、背屏电量环五个功能页的右上角另有重启菜单，只列出本页设置所在的作用域，点一项直接重启它；点系统框架会先确认再重启手机。主页「已激活」只表示服务已连接，不证明 Hook 成功。

若提示 `vendor.display.builtin_presentation=0`，检查隐藏背屏/防屏幕共享类模块。

## 反馈

复现后立即在「主页 → 日志」生成反馈 ZIP（需 root），经检查后通过 [Issues](https://github.com/chuan2033/Farside/issues) 附上复现步骤与版本。包内含配置、日志、设备信息，以及 `runtime-state.txt` 功能运行状态表（背屏歌词订阅与判定结果、Farside 音乐卡片的挂载与歌词状态、背屏投放与定时关闭等，附正在播放的歌曲包名和歌名），分享前先看一遍。

## 构建

JDK 21、Android SDK 37、Build Tools 37.0.0、Gradle 9.9.1（Wrapper）。配置 `JAVA_HOME` 与 `local.properties` 的 `sdk.dir`：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --offline --console=plain
.\gradlew.bat :app:assembleRelease --offline --console=plain
```

Linux / macOS 用 `./gradlew` 代替 `.\gradlew.bat`，参数相同。

无依赖缓存时去掉 `--offline`。Release 签名从 `local.properties` 或环境变量读 `RELEASE_STORE_FILE` / `RELEASE_STORE_PASSWORD` / `RELEASE_KEY_PASSWORD`（可选 `RELEASE_KEY_ALIAS`，默认 `hyperbackscreen`），未配置则输出未签名包。覆盖安装须同证书。

公告、检查更新与版本历史走 Aegis 后端，参数放在根目录的 `aegis.properties`（不进 git，按 `aegis.properties.example` 填 `baseUrl` 与 `appKey`）。没有这个文件时这三项功能关闭，Release 构建会直接终止。

## 项目结构

```
app/                         LSPosed 模块（App + Hook，同一个 APK）
  src/main/java/hook/HyperBackscreen/
    app/                     Application：绑定 Xposed 服务、启动时对齐偏好
    bridge/                  偏好登记表、桥接与同步（App ↔ 各作用域）、Provider、诊断日志
    common/                  常量与纯逻辑，App 和 Hook 共用
    model/                   偏好取值类型（息屏时间、换壁纸间隔 / 顺序、定时关屏）
    hook/                    Hook 入口 ModuleMain（只做分发）
      system/                system_server：息屏时间、双击唤醒、定时关屏、游戏保持亮、背屏桌面与投放、背屏密度、避开摄像头、转交 SuperLyric 服务
      subscreen/             背屏中心：长按、应用卡上限、快捷面板入口、自动换壁纸、视频壁纸续播 / 声音、小部件、歌词与音乐卡片 Hook 点
      appindex/              appInfo.json 应用卡索引读写与跨进程锁、模块应用卡资源
      theme/                 主题壁纸：下载与设备适配、设置页入口、应用流程资源修复、背屏视频导入限制 / 音轨
      assistant/             智能助理：背屏应用卡商店
      settings/              系统设置：首页 Farside 入口
      target/                DexKit 结构定位（混淆名随宿主版本变化）
      util/                  反射工具与 Hook 安装步骤
    panel/                   注入背屏中心的快捷面板（原生 View）：挂载与触摸、应用区、设置卡片、动画、预览图
    batteryring/             背屏电量环：几何 / 布局 / 配色与注入的 View
    lyric/                   背屏实时歌词：SuperLyric 订阅（3.x / 4.x）、词幕订阅、音乐卡片歌手行写入与沉浸式歌词页送词
    rearmusic/               Farside 音乐卡片：背景、歌词排版与动画、触摸
    tile/                    控制中心磁贴（投到背屏）
    ui/                      模块 App 的 Compose 界面（按页面分包），含启动动画、公告、应用内更新与设置搜索
  src/debug/                 仅 Debug 包含的宿主探针
  src/test/                  单元测试，包结构与 main 对应
libs/aegis-sdk/              Aegis 客户端 SDK（公告、检查更新、版本历史）
ksu-module/                  背屏附加资源模块（KernelSU / Magisk）
  packaging/                 模块脚本与 WebUI
  tools/                     构建、校验与设备诊断脚本
```

## 附加资源模块

`ksu-module/` 是配套的 KernelSU / Magisk 模块，把 18 Pro Max 的背屏个性化与应用卡资源同步到本机。资源从 ROM 里提取、构建时才打包，仓库只保存脚本；`analysis/`、`archive/`、`out/*.zip` 等含小米文件的目录只留在本地，交付包作为 Release 附件发布。构建与校验方法见 [ksu-module/README.md](ksu-module/README.md)。系统已自带 18 Pro 背屏功能（17 Pro Max OS4.0.10.0 内测起）时，这些资源由系统提供，不需要安装附加模块。

附加模块补入的预置应用卡（精选台历、临近日程、隐身模式、米家摄像机、小米汽车、股票行情）在「我的应用卡」里删掉后，开机不再补回；想加回来时在模块状态面板的「背屏中心」一栏点「恢复预置卡」。

## 许可证

[GPL-3.0](LICENSE)。不同固件可能存在兼容问题，请按已验证范围使用。

下表列出主要来源。App 的「开源许可」页按项目分组列出全部运行时依赖和移植的代码，另外还有 Kotlin / kotlinx、JetBrains Compose、Material Color Utilities、Poko、注解库、Guava、libxposed 服务接口、FlatBuffers、libcxx、OkHttp / Okio 与 Bouncy Castle，清单维护在 [LicensePage.kt](app/src/main/java/hook/HyperBackscreen/ui/about/LicensePage.kt)。

| 项目 | 许可证 | 用途 |
| --- | --- | --- |
| [Miuix](https://github.com/compose-miuix-ui/miuix) | Apache-2.0 | Compose UI、导航及模糊 |
| [AndroidX](https://developer.android.com/jetpack/androidx) | Apache-2.0 | Activity、Compose、生命周期 |
| [Modern Xposed](https://central.sonatype.com/artifact/io.github.libxposed/api/102.0.0) | Apache-2.0 | Hook API |
| [AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) | Apache-2.0 | 本地玻璃效果来源 |
| [JetBrains Markdown](https://github.com/JetBrains/markdown) | Apache-2.0 | 更新说明的 Markdown 解析 |
| [DexKit](https://github.com/LuckyPray/DexKit) | LGPL-3.0 | 按结构定位宿主混淆成员 |
| [SuperLyricApi](https://github.com/HChenX/SuperLyricApi) | LGPL-2.1 / LGPL-3.0-or-later | 订阅 SuperLyric 歌词 |
| [Lyricon](https://github.com/tomakino/lyricon) | Apache-2.0 | 订阅词幕歌词 |
| [KernelSU](https://github.com/tiann/KernelSU) | GPL-3.0 | 悬浮底栏实现参考 |
