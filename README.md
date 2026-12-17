<div align="center">

<img src="store-assets/lexispace_icon_1024.jpg" alt="LexiSpace Icon" width="140" />

# 《词境 · LexiSpace》

**语声萦绕现实空间 · 让每个英语词在眼前落地生根**  
**Echoes in Real Space · Spatial English Memory Engine for PICO OS 6**

[![PICO Spatial SDK](https://img.shields.io/badge/PICO%20Spatial%20SDK-6.2.8-00A8E8?style=flat-square)](#)
[![Target OS](https://img.shields.io/badge/Target-PICO%20OS%206%20(Swan%20%2F%20PICO__OS__6__2)-38BDF8?style=flat-square)](#)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.1.20-7F52FF?style=flat-square)](#)
[![License](https://img.shields.io/badge/License-Apache%202.0-22C55E?style=flat-square)](LICENSE)
[![Vocabulary](https://img.shields.io/badge/Built--in%20Lexicon-13%2C649%20English%20Words%20(CET4%2FCET6%2FKaoyan)%20%2B%20COCO--80-C88A28?style=flat-square)](#内置词库与生成工具链--built-in-vocabulary--tooling)

[项目愿景 · Vision](#项目愿景--project-vision) · [核心架构 · Architecture](#核心空间架构亮点--core-architectural-highlights) · [多模块复用 · Modules](#多模块开源架构--multi-module-open-source-architecture) · [词库与工具链 · WordPacks](#内置词库与生成工具链--built-in-vocabulary--tooling) · [构建与运行 · Build & Run](#构建测试与运行指南--build-test--run)

</div>

---

## 项目愿景 / Project Vision

**《词境 · LexiSpace》** 是面向 **PICO Space Program 2026（Spatial SDK `6.2.8` Track）** 打造的混合现实（MR）英语空间记忆应用，聚焦 **大学英语四级（CET-4 · 4,550词）、大学英语六级（CET-6 · 4,035词）、考研核心 5500（5,064词）** 三大核心英文词库，目标运行平台为 **PICO OS 6（Swan 真机与 `PICO_OS_6_2` 模拟器）**，遵循 **Apache License 2.0** 开源协议（详见 [`LICENSE`](LICENSE)）。

它摒弃传统“在空间里悬浮一张二维背单词卡片”的旧范式，将 **裸眼 3D 立体挤压文字**、**物理曲面翻页 3D 精装词书**、**FSRS-5 记忆动力学引擎**、**端侧实时神经网络 3D 空间人声（Kokoro-82M Int8 · 声随词动）**、**无重力漂浮词晶场**、**实景房间记忆宫殿** 以及 **Camera2 + TFLite GPU YOLOv10n 见物识词** 深度融为一体，并采用统一的 **浅色冰雾磨砂玻璃美学（Light Frosted Ice-Mist Glass）**（`EchoColors`），在透视现实环境上呈现通透、无遮挡、无黑底卡片压迫感的空间学习体验。

**EchoLoci** is an Apache 2.0 open-source Mixed-Reality bilingual vocabulary & spaced-repetition application built for the **PICO Space Program 2026 (Spatial SDK `6.2.8` Track)**, targeting **PICO OS 6 (Swan headsets & `PICO_OS_6_2` emulator)**.

Rather than floating flat 2D flashcard clones in 3D, EchoLoci unifies **extruded naked-eye 3D typography**, **curved geodesic 3D hardcover page-turning books**, an **FSRS-5 memory dynamics scheduler**, **on-device Kokoro-82M Int8 neural 3D word-anchored speech audio**, a **Zero-G drifting word crystal field**, an **MR room Memory Palace**, and **direct Camera2 + TFLite GPU YOLOv10n real-object vision**. All spatial panels adopt a unified **light frosted ice-mist glass palette** (`EchoColors`) calibrated for crisp readability over MR passthrough without dark opaque cards.

---

## 核心空间架构亮点 / Core Architectural Highlights

```mermaid
flowchart TB
    Main["mainApp (Main.kt) · SpatialAppScope"] --> Stage["DefaultStage: EchoLociStage (StageStyle.Mixed)"]
    Main --> WinCtx["Form.Planar: echo_context_window (ContextSubwindow)"]
    Main --> WinList["Form.Planar: echo_wordlist_window (WordList2DSubwindow)"]
    Main --> WinQuiz["Form.Planar: echo_quiz_window (QuizSubwindow)"]
    Main --> WinStats["Form.Planar: echo_stats_window (StatsSettingsSubwindow)"]

    Stage --> Scene["SpatialSceneController (3D Books, Curved Page Turn, 4 Text Styles, Slide Transition, Mind Absorb)"]
    Stage --> Env["SpatialEnvironmentController (5 Immersive Rooms + MR Passthrough)"]
    Stage --> Handles["SpatialPanelHandleController (Pure Capsule Bottom Grabbers · No Close/Min Chrome)"]
    Stage --> Danmaku["HomeSkyDanmakuController (Overhead 3D Danmaku · Eye/Ray Gaze · Pinch Fly-In)"]
    Stage --> ZeroG["ZeroGWordFieldController (60Hz Drift, Plane Bounce, Ripples)"]
    Stage --> Palace["MemoryPalaceController (4 Rooms/Book · Isolated Anchors · FSRS Glow · Graduation Ritual)"]
    Stage --> Vision["ObjectVisionController (Camera2 + TFLite GPU YOLOv10n)"]

    Store["EchoLociStore (EchoLociAppRuntime Singleton)"] <--> Stage
    Store <--> WinCtx
    Store <--> WinList
    Store <--> WinQuiz
    Store <--> WinStats
    Store --> FSRS[":core-fsrs (FsrsScheduler + StudyQueueBuilder)"]
    Store --> Audio["EchoAudioEngine + SherpaOnnxTtsEngine (Kokoro-82M Int8 + SpatialAudioMode.OBJECT)"]
    Scene --> Text3D[":spatial-text3d (Earcut + Extruded 3D Mesh)"]
```

### 1. Scheme B 全沉浸 MR 舞台 + 纯净底部空间抓手 + 多窗口空间协同  
**Scheme B Full-Immersion MR Stage + Pure Bottom Grabber Handles + Multi-Window Collaboration**

- **主舞台（Full-Space MR Stage）与纯底部胶囊抓手**：`Main.kt` 中的 `mainApp(scope: SpatialAppScope)` 注册 `DefaultStage`（`EchoLociStage`），在 [`AndroidManifest.xml`](app/src/main/AndroidManifest.xml) 中配置 `pico.spatial.stage.id="EchoLociStage"` 与 `pico.spatial.stage.style="1"`（即 `StageStyle.Mixed`）。针对系统 2D `WindowContainer` `CaptionBarType` 仅提供 `Default` / `AutomaticHide`（无法隐藏两侧关闭/最小化按钮）的 SDK 限制，`EchoLociStage` 内全量 `AttachmentPanel` 不挂载系统栏，并由 `SpatialPanelHandleController` 在主控面板、字幕条、词义面板与 3D 词书底部统一绘制 **无关闭/无最小化按钮的纯底部 3D 胶囊抓手**，支持三维拖拽 `(X, Y, Z)` 与双击复位。  
  *`Main.kt` registers `DefaultStage` (`EchoLociStage`) configured with `StageStyle.Mixed`. Because PICO Spatial SDK `6.2.8` `CaptionBarType` only supports `Default` / `AutomaticHide` without hiding OS close/minimize buttons on `WindowContainer`, `EchoLociStage` renders zero-chrome `AttachmentPanel`s paired with `SpatialPanelHandleController` pure 3D capsule grabber bars (3D drag + double-tap reset).*
- **首页天空 3D 弹幕词流（`HomeSkyDanmakuController`）**：在 `HOME` 待机时，当前词本词汇以 `Text3DStyle` 立体字形式沿 3 条高层天际轨道自右向左平滑飘过；支持空间悬停、眼动追踪（`EyeTrackingProvider`）与抬头射线检测——注视目标词即触发 `1.24×` 放大并在三维位置播报“外语 + 中文释义”，捏合手指（Pinch）直接将其牵引飞至眼前并呼出复用的 `WordDetailPanelContent` 详查与贴纸收藏。  
  *On `HOME`, active-book 3D words drift right-to-left across three sky lanes. Eye/ray gaze enlarges the focused word (`1.24×`) and speaks its pronunciation + meaning in 3D space; pinching flies it in front of the user alongside `WordDetailPanelContent`.*
- **四枚按需呼出的平面协同副窗（4 On-Demand `Form.Planar` `WindowContainer`s）**：
  - `echo_context_window`（`EchoWindows.CONTEXT` → `ContextSubwindow`，复用 `WordDetailPanelContent`）：深度语境窗，与主页弹幕详情、记忆宫殿便签详情及见物识图只读详卡共享同一套高复用词义/音调/词源 UI 组件。  
    *Deep-context window powered by the reusable `WordDetailPanelContent` shared with Home Danmaku, Memory Palace notes, and read-only Object Vision inspect cards.*
  - `echo_wordlist_window`（`EchoWindows.WORD_LIST_2D` → `WordList2DSubwindow`）：2D 词库全览检索窗，内置 `SearchField` 实时搜索、状态筛选与单元/`A–Z`/五十音分组（选中词条支持立即收藏锚定）。  
    *2D dictionary index with live `SearchField`, FSRS status filters, and immediate spatial pinning triggers.*
  - `echo_quiz_window`（`EchoWindows.QUIZ` → `QuizSubwindow`）：三模式巩固抽测窗，实时更新 FSRS 调度状态。  
    *3-mode quiz window (`MEANING_CHOICE`, `LISTENING_CHOICE`, `SPELLING_CLOZE`) wired directly to live FSRS scheduling.*
  - `echo_stats_window`（`EchoWindows.STATS` → `StatsSettingsSubwindow`）：统计与空间偏好设置窗，统一控制 **空间音频开关**（同步作用于跟读、天空弹幕与记忆宫殿固定点声源）、7 日复习预测、主页弹幕开关及全沉浸学习/宫殿空间偏好。  
    *Stats & preferences window centralizing the 3D spatial-audio toggle (driving shadowing, Home danmaku, and Memory Palace pin-anchored speech), 7-day FSRS forecast, danmaku toggle, and virtual room preferences.*
- **全局单实例状态总线**：Stage 与 4 个副窗共享 `EchoLociAppRuntime.getOrCreate(context)` 提供的 `EchoLociStore`，学习记录与分书/分室锚点由 `LocalStateStore` 原子化持久化至 `echoloci_state.json`。  
  *All windows share a single reactive `EchoLociStore` singleton persisted atomically to `echoloci_state.json` via `LocalStateStore`.*

### 2. 多模态 3D 词字样式、1 秒听前缓冲、滑动切词与 5 款全沉浸自习空间  
**4-Style 3D Shadowing Typography, 1.0s Pre-Speech Lead, Horizontal Slide & 5 Immersive Environments**

- **4 种跟读字效模式切换（`ShadowingTextDisplayMode`）**：底部控制栏支持一键循环切换 `🧊 立体字（EXTRUDED_3D）`、`🪟 立体底板（EXTRUDED_3D_BACKDROP）`、`📄 平面字（FLAT_CARD）` 与 `📚 三层立体（LAYERED_3_PLANE）`，日语汉字单词同步悬浮 3D `Furigana` 并由 `ShadowingCaptionPill` 中的 `TokyoPitchAccentView` 绘制逐拍高低（H/L）音调曲线。  
  *Bottom-dock toggle cycles `EXTRUDED_3D`, `EXTRUDED_3D_BACKDROP`, `FLAT_CARD`, and `LAYERED_3_PLANE`, paired with 3D Furigana and `TokyoPitchAccentView` pitch contours.*
- **符合直觉的切词、1 秒静候缓冲与循环自动切词控键**：
  - 点击 `✓ 记住了` 仅累加今日掌握并触发 `✨ 词入脑海` 动效，**不再意外自动跳转下一词**；
  - 单词出现后先停留 `1.0s` 视觉静候期（`ShadowingPhase.PREPARING`）同时在后台预合成 `Kokoro` PCM 音频，再开始六拍跟读循环；
  - 前后切换采用平滑水平滑动进出动效（支持按钮与两指捏合左右滑切词，并支持“眼盯 + 捏合”推进）；`下一词 ▶` 右侧独立配备四段循环开关 `IMMEDIATE_1S`（⏭ `1秒`）→ `DELAY_5S`（⏱ `5秒`）→ `DELAY_10S`（⏱ `10秒`）→ `MANUAL`（✋），切词瞬间立即截断上一词残余语音。  
  *Non-interrupting `"✓ 记住了"`, `1.0s` `PREPARING` visual lead + background PCM prefetch, horizontal slide transitions, pinch-swipe left/right + gaze-pinch advance, and a 4-state cyclic auto-advance toggle (`IMMEDIATE_1S` / `DELAY_5S` / `DELAY_10S` / `MANUAL`) beside `下一词 ▶`.*
- **5 款全沉浸学习室内空间（`SpatialEnvironmentController` + `StudyEnvironment`）**：跟读模式下可直接切换 `🪞 实景透视（MR_PASSTHROUGH）`、`📚 晨光书房（SUNLIT_STUDY）`、`🍵 京都和室（KYOTO_ZEN）`、`🌌 星空阁楼（STARLIGHT_LOFT）` 与 `☕ 暖光咖啡馆（MORNING_CAFE）`。  
  *Switches seamlessly between MR passthrough and four procedural indoor study environments (`SUNLIT_STUDY`, `KYOTO_ZEN`, `STARLIGHT_LOFT`, `MORNING_CAFE`).*

### 3. 端侧实时神经网络 3D 空间人声（Kokoro-82M · 声随词动）  
**On-Device Neural 3D Word-Anchored Speech Audio (`Kokoro-82M Int8 · 声随词动`)**

- **端侧离线实时合成（`SherpaOnnxTtsEngine` + `JapaneseKanaPhonemizer`）**：应用内置 `sherpa-onnx`（`2.0.2`）与 `Kokoro-82M Int8 Multi-Lang` 模型权重（`assets/tts/kokoro/`），通过单实例 `OfflineTts` 统一驱动英/中（lexicon）与日语假名→Kokoro IPA 音素化（`GenerationConfig.phonemeCodepoints`）三语实时合成 `24 kHz` 单声道 16-bit PCM 人声，并配备 160 条 LRU 波形缓存与 Android `TextToSpeech` 超时兜底。  
  *Runs a unified on-device `sherpa-onnx` (`2.0.2`) + `Kokoro-82M Int8` session (`assets/tts/kokoro/`) for real-time offline EN, ZH, and JP (`JapaneseKanaPhonemizer`) PCM16 synthesis with a 160-entry LRU cache and timeout-guarded `TextToSpeech` fallback.*
- **全局设置统一驱动的 3D 空间声场**：通过 `SpatialAudioTrackExtension`（`SpatialAudioMode.OBJECT`，`isAmbisonic = false`）将声音实时绑定至活跃 3D `Entity`——开启 **设置 → 3D 空间音频** 时，不仅跟读词汇与主页天空弹幕词在自身 3D 坐标发声，记忆宫殿中的每枚便签锚点（`focusAndSpeakPinnedWord` / `speakWordFromEntity`）也会在其空间固定位置发出人声与礼成音效。  
  *Centralized in Settings (`enableSpatialSpeech`): attaches `SpatialAudioTrackExtension (SpatialAudioMode.OBJECT)` onto active shadowing words, Home sky danmaku slots, AND pinned 3D sticky notes in Memory Palace.*

### 4. 定制亚麻精装 3D 词书与曲面动态翻页  
**Bespoke 3D Hardcover Books & Curved Geodesic Page Turning**

- **六本独立高质感精装封面与连续展卷**：`Book3DEntityFactory` 为 `CET-4`（石板蓝几何多面体）、`CET-6`（象牙米轨道环）、`考研核心`（温砂罗马柱廊）、`JLPT N3`（青灰松影新月）、`JLPT N2`（绯粉樱花环）、`JLPT N1`（绛紫鸟居）逐一绘制专属亚麻纹理+烫金徽章硬壳封面（`512×720`）；点击 `翻开学习 →` 直接触发合拢词书飞入并掀起左封面（`174° → 6°`）的连续展卷动画进入学习态。  
  *Distinct linen-and-foil covers (`512×720`) per exam book, with a seamless closed-to-open fly-in and `174° → 6°` cover-swing reveal directly into `OPEN_BOOK`.*
- **双面贴词等弧长曲面翻页与零裁切共面排版**：`CurvedPageMeshBuilder` 按 `ds = paperWidth / cols` 等弧长积分构建双面曲面网格，`BookPageTextureRenderer` 将实际词条页面光栅化为高 DPI 纹理贴合翻页正背面；静态翻页界面由锚定于同一 `openBookAnchor` 坐标系的 5 枚独立 `AttachmentPanel` 组成，并配有右侧智能书签（`Unit`、`A–Z / 五十音`、`⭐ 重点`、`🏛️ 宫殿`）支持高达 `412` 个 Unit 的极速切换与平滑翻页。  
  *Geodesic arc-length-preserving double-sided 3D page curls textured on both faces via `BookPageTextureRenderer`, paired with 5 co-planar `AttachmentPanel`s bound to `openBookAnchor` for zero-clip rendering across up to 412 units.*

### 5. 无重力词晶场（`🪐 无重力词场`）  
**Zero-G Word Crystal Field**

- **60Hz 漂浮物理与手势抓抛**：`ZeroGWordFieldController` 在半圆柱舒适视域内生成至多 `12` 个（`MAX_ZERO_G_WORDS = 12`）可交互 3D 词晶，以约 60Hz（`16ms` 步长）计算漂浮阻尼与词间分离力，支持手部射线轻点朗读（`handleEntityTap`）与 3D 拖拽抛掷（`handleEntityDrag`）。  
  *60Hz physics drift for up to 12 interactable 3D word crystals supporting hand-ray tap-to-speak and 3D drag-fling gestures.*
- **平面追踪碰撞 + 青色涟漪 + 水晶马林巴 + 0.65m 安全球**：授权 `SPATIAL_DATA` 时通过 `PlaneTrackingManager` 感知真实墙桌收紧活动边界（无权限时平滑回退至虚拟 `RoomBounds`）；碰撞边界生成渐扩青色光环涟漪（`spawnCyanRipple`）与 3D 水晶马林巴清音（`playZeroGBounceChime`），并在头部 `(0, 1.55, 0)` 周围强制保持 `0.65m`（`HEAD_SAFE_RADIUS_M = 0.65f`）安全排斥球。  
  *Tightens room bounds via `PlaneTrackingManager` (with virtual bounds fallback), emits cyan ripples & crystal marimba chimes on bounce, and enforces a `0.65m` head-safe repulsion sphere.*

### 6. 分书分室隔离的多空间记忆宫殿、即时便签与礼成消散演出（`🏛️ 空间记忆宫殿`）  
**Per-Book & Multi-Room Isolated Memory Palace, Sticky-Note Pinning & Graduation Ritual**

- **严格分书分室隔离与均衡容量上限**：每一本词书的记忆宫殿完全互不相通；单本词书内又按空间划分为 **4 间独立房间**——真实家居 MR 空间 **`🏠 我的现实家（HOME_MR` · 上限 `20` 词）**，以及 3 间虚拟扩展房间 **`📚 静谧书房（STUDY_HALL` · `25` 词）**、**`🍵 和风茶室（ZEN_TEAROOM` · `25` 词）**、**`🏛️ 穹顶艺廊（GALLERY_ATRIUM` · `25` 词）**（单本总计最多 `95` 词，避免实景居室密密麻麻；当现实家放满 `20` 词时自动提示并顺延切换至空闲虚拟房间）。  
  *Every vocabulary book maintains its own isolated palace split across 4 rooms: `HOME_MR` (capped at 20 words to avoid real-room clutter) plus three 25-word virtual rooms (`STUDY_HALL`, `ZEN_TEAROOM`, `GALLERY_ATRIUM`; `95` max per book).*
- **即时 3D 便签贴纸固定流与策略 A 常驻控制**：在跟读、主页弹幕、2D 词库或翻书任意可收藏场景下点选收藏，立刻在空间中浮现待贴 3D 便签条预览，支持 **自由拖拽定位**、**5 处房内预设位置** 或 **直接原地固定**。遵循 **方案 A**：平时主界面默认保持透视整洁，实景便签主要在进入记忆宫殿时显现（可在设置中按需开启 `showPalaceNotesAlways`）。轻点便签可在固定点空间播报并呼出复用的 `WordDetailPanelContent`。  
  *Starring any eligible word immediately enters the interactive 3D sticky-note pinning flow (drag, 5 room presets, or direct-in-space pin). Follows Option A (clean passthrough by default unless `showPalaceNotesAlways` is enabled), with tap-to-speak and reusable detail panel inspection.*
- **礼成消散仪式感动画（`triggerRememberedGraduationRitual`）**：在记忆宫殿中点击 `✨ 记住并取消收藏` 时，播放礼成空间和弦（`playPalaceGraduationChord`），同时召唤双扩展光环、升腾金色微粒与立体字缓步上浮渐隐，赋予“真正记住了”的仪式感告别。  
  *Tapping `✨ 记住并取消收藏` launches dual expanding halos, rising crystal motes, word ascension, and `playPalaceGraduationChord` before removing the pin.*
- **FSRS 提取率色彩隐喻**：通过 `FsrsScheduler.currentRetrievability(card, nowMs)` 实时评估记忆稳定度：保留率低于 `LOW_RETENTION_THRESHOLD = 0.70` 的词锚转为 **冰蓝遗忘迷雾**，稳固单词呈现暖金或樱绯光晕。  
  *Drives sticky-note glow directly from live FSRS retrievability (`< 0.70` transitions to ice-blue decay mist).*

### 7. Camera2 + TFLite GPU YOLOv10n 见物识词（`📷 见物识词`）  
**Camera2 + TFLite GPU YOLOv10n Object Vision**

- **免 SecureMR 直采推理、单语联动与不可收藏边界**：`Camera2YoloDetector` 通过 Android `Camera2` 直采 `YUV_420_888` 并运行 TFLite `GpuDelegate + yolov10n.tflite`（4 线程 XNNPACK CPU 自动回退），生成严格匹配当前词本语种的单语 3D 标签与复用详情面板。通过 **`isObjectVisionWord`（`coco_*`）严格禁止见物识图词汇被加入收藏或写入任何记忆宫殿**，确保实景识图仅作即时语音与扩展学习用途。  
  *Direct `Camera2 + TFLite GPU YOLOv10n` inference emitting single-language 3D beacons and reusable read-only detail panels; `coco_*` detections are strictly blocked from favorites and Memory Palaces (`isObjectVisionWord`).*

### 8. 全局“词入脑海”吸收动效（`✨ 词入脑海`）  
**Global Mind Absorb**

- 在任意学习或测试模式中触发记住操作时，`SpatialSceneController.triggerMindAbsorb(word)` 都会生成发光 3D 词体，沿二次贝塞尔曲线弧线飞向眉心 `(0, 1.58, -0.55)`，严格在到达 `EYE_SAFETY_Z_LIMIT = -0.55f` 眼部安全平面前收敛消散，并播放五声音阶空间竖琴钟声和弦（`C5–E5–G5–C6`，`EchoAudioEngine.playMindAbsorbChord`）。  
  *Any mastery event across all modes launches a glowing 3D word along a Bézier arc toward the forehead, dissolving cleanly before the `0.55m` eye-safety plane with a pentatonic spatial chord.*

### 9. 三模式巩固测试与 FSRS-5 未来 7 日预测  
**3-Mode Quiz (`⚡ 巩固测试`) & FSRS-5 7-Day Forecast**

- **三模式抽测**：`QuizSubwindow` 支持 **词义速选（`MEANING_CHOICE`）**、**听音辨词（`LISTENING_CHOICE`）** 与 **词形拼写补全（`SPELLING_CLOZE`）**，由 `EchoLociStore.startQuiz` 优先抽取到期、重点与错题词（每轮至多 10 题），实时更新 FSRS 卡片状态并对连续错题自动标星重点。  
  *Generates up to 10 FSRS-prioritized questions across Meaning Choice, Listening Choice, and Spelling Cloze, feeding answers directly back to FSRS-5.*
- **7 日预测看板**：`StatsSettingsSubwindow` 调用 `FsrsScheduler.forecast7Days` 绘制今天至未来 6 天（`dayOffset = 0..6`）的待复习柱状图与 6 本词书全库进度条。  
  *Visualizes the 7-day FSRS due forecast alongside per-book mastery bars and study preferences.*

---

## 多模块开源架构 / Multi-Module Open-Source Architecture

[`settings.gradle.kts`](settings.gradle.kts) 将项目划分为三个高度解耦的 Gradle 模块与配套工具目录，开发者可在 Apache 2.0 协议下独立复用核心库：  
*`settings.gradle.kts` structures EchoLoci into three decoupled Gradle modules plus Python tooling so external developers can reuse `:core-fsrs` and `:spatial-text3d` independently under Apache 2.0.*

| 模块 / 目录 | 核心职责与主要公开 API | 依赖与可独立复用说明 |
| :--- | :--- | :--- |
| **`:core-fsrs`** | 纯 Kotlin JVM **FSRS-5 间隔重复核心库**。<br>• `FsrsScheduler`（`retrievability`, `currentRetrievability`, `nextInterval`, `schedule`, `forecast7Days`）<br>• `FsrsParameters`（19 项 FSRS-5 默认权重）、`FsrsCardState`、`CardState`、`Rating`<br>• `StudyQueueBuilder`（`buildSessionQueue`, `getUnitSpread`, `groupByAlphaOrGojuon`） | **零 Android / PICO SDK 依赖**（`kotlin-jvm`, JVM 11），可直接嵌入任意 Kotlin/JVM 或 Android 记忆应用。 |
| **`:spatial-text3d`** | 面向 PICO Spatial SDK 的 **3D 文字轮廓提取、带孔耳切剖分与挤压网格库**。<br>• `GlyphOutlineExtractor.extractPolygons`（`Paint.getTextPath` + `PathMeasure` 提取含内孔轮廓）<br>• `EarcutTriangulator.triangulate`（支持凹多边形与 `O/A/B/日/回` 等多孔文字桥接剖分）<br>• `ExtrudedMeshBuilder.buildExtrudedGeometry`（生成右手系 Y-up 米制正背面与外法线侧壁）<br>• `SpatialText3DMeshFactory`（线程安全 LRU `MeshResource` 缓存 + 可交互 PBR `Entity` 构建） | 仅依赖 `androidx.core:core-ktx` 与 PICO Spatial SDK（`com.pico.spatial.core:core`、`foundation`），无需手工预烘焙 3D 单词模型。 |
| **`:app`** | EchoLoci 完整 MR 空间主程序。<br>• `Main.kt`、`LaunchActivity`、`SpatialApplication`<br>• `scene/`（`SpatialSceneController`、`SpatialEnvironmentController`、`SpatialPanelHandleController`、`HomeSkyDanmakuController`、`Book3DEntityFactory`、`CurvedPageMeshBuilder`、`BookPageTextureRenderer`、`ZeroGWordFieldController`、`MemoryPalaceController`、`ObjectVisionController`、`StickyNote3DBuilder`、`ShadowingWordPlaneRenderer`）<br>• `vision/`（`Camera2YoloDetector`）<br>• `audio/`（`SherpaOnnxTtsEngine`、`JapaneseKanaPhonemizer`、`EchoAudioEngine`、`ShadowingEngine`）<br>• `state/` & `data/`（`EchoLociStore`、`VocabRepository`、`LocalStateStore`）<br>• `ui/`（`EchoLociStage`、`WordDetailPanel`、`OpenBookSpreadOverlay`、`HomeAndStudyOverlays`、`EchoLociTheme` 及 4 个 `windows/`） | 集成 PICO Spatial SDK `6.2.8`（`bom`、`core`、`foundation`、`ui.*`、`sense`、`tracking`）、`sherpa-onnx 2.0.2` 与 `tensorflow-lite (+gpu) 2.17.0`。 |
| **`tools/`** | 离线完整考纲词库构建与语音工具链。<br>• [`tools/build_full_vocab_packs.py`](tools/build_full_vocab_packs.py)（导出 28,922 词 + `manifest.json`）<br>• [`tools/generate_vocab_packs.py`](tools/generate_vocab_packs.py) + `tools/vocab_data/`<br>• [`tools/generate_neural_audio.py`](tools/generate_neural_audio.py) | Python 3.11+；第三方开源语料与模型授权详见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。 |
| **`store-assets/`** | 应用商店与展示视觉资产（[`store-assets/echoloci_icon_1024.jpg`](store-assets/echoloci_icon_1024.jpg)）。 | 静态发布素材。 |

### 在其他项目中独立复用核心模块 / Reusing `:core-fsrs` & `:spatial-text3d`

1. **复用 `:core-fsrs`（纯 Kotlin JVM FSRS-5 引擎）**：
   ```kotlin
   // build.gradle.kts
   implementation(project(":core-fsrs"))

   // Kotlin 示例 / Usage
   val scheduler = FsrsScheduler(FsrsParameters(desiredRetention = 0.90))
   val nextCard = scheduler.schedule(
       card = FsrsCardState(wordId = "en_cet6_001"),
       rating = Rating.GOOD,
       nowMs = System.currentTimeMillis()
   )
   val forecast = scheduler.forecast7Days(listOf(nextCard), System.currentTimeMillis())
   ```

2. **复用 `:spatial-text3d`（PICO Spatial SDK 实时 3D 立体字渲染）**：
   ```kotlin
   // build.gradle.kts (Android module with PICO Spatial SDK 6.2.8)
   implementation(project(":spatial-text3d"))

   // Main-thread 示例 / Usage
   val textFactory = SpatialText3DMeshFactory(maxCacheEntries = 48)
   val (entity, builtMetrics) = textFactory.createWordEntity(
       text = "ephemeral",
       style = Text3DStyle(depthMeters = 0.036f, scaleMeters = 0.0014f),
       interactable = true
   ) ?: return
   spatialViewContent.addEntity(entity)
   ```

---

## 内置词库与生成工具链 / Built-in Vocabulary & Tooling

### 1. 内置考纲词书与 COCO-80 双语表 / Built-in Curriculum & COCO-80 Dataset

应用通过 [`manifest.json`](app/src/main/assets/wordpacks/manifest.json) 与按需懒加载机制内置 **6 本完整开源考纲词书 · 共 28,922 词**（每 `20` 词为一个 Unit，零空释义、日语词条 100% 含假名读音），外加 **80 条 MS-COCO 双语识物映射**（位于 `app/src/main/assets/wordpacks/`，语料来源及署名详见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)）：

| 文件 / `bookId` | 语种 / Lang | 书名 / Title | 副标题 / Subtitle | 单元 × 词数 | 主题色 |
| :--- | :---: | :--- | :--- | :---: | :---: |
| [`en_cet4.json`](app/src/main/assets/wordpacks/en_cet4.json) | `EN` | 大学英语四级 · CET-4 | 完整大纲词汇与考频精释 | 228 单元 (**4,550**) | `#657B92` |
| [`en_cet6.json`](app/src/main/assets/wordpacks/en_cet6.json) | `EN` | 大学英语六级 · CET-6 | 高阶学术与真题高频完整词汇 | 202 单元 (**4,035**) | `#C2923E` |
| [`en_kaoyan.json`](app/src/main/assets/wordpacks/en_kaoyan.json) | `EN` | 考研英语 · 核心5500完整版 | 长难句与熟词僻义完整词库 | 254 单元 (**5,064**) | `#8A7152` |
| [`jp_n3.json`](app/src/main/assets/wordpacks/jp_n3.json) | `JP` | JLPT N3 · 完整词库 | 中级日常会话与复合表达 | 151 单元 (**3,013**) | `#6D857D` |
| [`jp_n2.json`](app/src/main/assets/wordpacks/jp_n2.json) | `JP` | JLPT N2 · 完整词库 | 东京音调与高频汉字精讲 | 202 单元 (**4,027**) | `#C55573` |
| [`jp_n1.json`](app/src/main/assets/wordpacks/jp_n1.json) | `JP` | JLPT N1 · 完整词库 | 高阶文学雅语与抽象词汇 | 412 单元 (**8,233**) | `#825D6D` |
| [`coco80_bilingual.json`](app/src/main/assets/wordpacks/coco80_bilingual.json) | `EN+JP` | MS-COCO 80 类双语实景词表 | `classId` `0..79` 标准物体 + 考纲拓展 | **80** 类 | — |

### 2. 开放词包 JSON Schema / Open WordPack JSON Schema

<details>
<summary><b>展开查看词书与 COCO-80 完整 JSON Schema 示例 / Expand WordPack & COCO-80 JSON Schema</b></summary>

**词书 JSON（Book Schema，`jp_n2.json` / `en_cet6.json`）**：
```json
{
  "bookId": "jp_n2",
  "language": "JP",
  "title": "JLPT N2 · 核心語彙",
  "subtitle": "东京音调曲线与高频汉字精讲",
  "accentHex": "#D94862",
  "totalUnits": 202,
  "wordsPerUnit": 20,
  "words": [
    {
      "id": "jp_n2_001",
      "bookId": "jp_n2",
      "language": "JP",
      "unit": 1,
      "orderInUnit": 1,
      "word": "余韻",
      "reading": "よいん",
      "romajiOrSyllables": "yoin",
      "pitchPattern": [0, 1, 1],
      "pitchType": "平板型",
      "pos": "n.",
      "meaningZh": "余韵；回味；余响",
      "exampleForeign": "演奏が終わったあとも、ホールには静かな余韻が残っていた。",
      "exampleZh": "演奏结束后，音乐厅里依然留存着静谧的余韵。",
      "etymology": "余(剩余) + 韻(声韵) → 声止而韵犹存",
      "memoryCue": "钢琴盖缓缓合上后，空中久久不散的一圈淡金声波涟漪",
      "confusables": ["余波", "余情", "名残"],
      "initialKeyWord": true
    }
  ]
}
```
> 英语条目中 `reading` 存储带斜杠的 IPA 音标（如 `"/ɪˈfemərəl/"`），`romajiOrSyllables` 存储音节切分（如 `"e·phem·er·al"`），`pitchPattern` 为 `[]`，`pitchType` 为 `""`。

**COCO-80 双语对象 JSON（COCO-80 Schema，`coco80_bilingual.json`）**：
```json
[
  {
    "classId": 0,
    "cocoLabel": "person",
    "meaningZh": "人；行人",
    "enWord": "person",
    "enIpa": "/ˈpɜːsn/",
    "enExtensions": ["pedestrian 行人", "protagonist 主角", "individual 个体"],
    "jpWord": "人",
    "jpReading": "ひと",
    "jpPitchPattern": [0, 1],
    "jpExtensions": ["人物 (じんぶつ) 人物", "人間性 (にんげんせい) 人性", "佇まい (たたずまい) 气质风貌"],
    "exampleEn": "Every person perceives the same sunlit room through unique memories.",
    "exampleJp": "人はそれぞれ独自の記憶を通して同じ陽だまりの部屋を見つめている。"
  }
]
```

</details>

### 3. Python 词库与神经语音 CLI / CLI Tooling

#### 完整词库构建与结构校验 (`tools/build_full_vocab_packs.py` & `tools/generate_vocab_packs.py`)

```bash
# 从 tools/cache/ 开源考纲源重建 28,922 词完整词包与 manifest.json
python tools/build_full_vocab_packs.py

# 仅执行精选 720 词样本结构与完整性校验（不覆盖磁盘 JSON）
python tools/generate_vocab_packs.py --validate-only
```

#### 运行时实时神经语音与可选预打包脚本

应用已默认集成 **`sherpa-onnx 2.0.2` + `Kokoro-82M Int8`（`app/src/main/assets/tts/kokoro/`）**，可在头盔与模拟器上离线实时合成英/日/中三语自然人声。如需额外预打包静态音频切片，仍可使用 `tools/generate_neural_audio.py`：

```bash
# 安装依赖（若需 --format ogg，请确保系统 PATH 中已安装 ffmpeg）
pip install edge-tts

# 干跑检查合成计划（不请求网络，不写入磁盘）
python tools/generate_neural_audio.py --dry-run

# 为全部 6 本词书按重点词优先各生成前 12 词的 mp3（默认 --limit 12）
python tools/generate_neural_audio.py

# 全量合成词书 + 例句 + 中文释义 + COCO-80 双语音频（ogg libopus，建议搭配 --limit 分批生成）
python tools/generate_neural_audio.py --limit 0 --format ogg --include-examples --include-zh --include-coco --concurrency 4
```

---

## 构建、测试与运行指南 / Build, Test & Run

### 环境与版本矩阵 / Build Environment

| 组件 / Component | 配置与版本 / Configured Specification |
| :--- | :--- |
| **JDK (`JAVA_HOME`)** | JDK 21（`D:\PICODev\android-studio\jbr`，编译目标 `JVM_11`） |
| **Android SDK (`ANDROID_HOME`)** | Android SDK Platform 35（`compileSdk = 35`, `minSdk = 35`, `targetSdk = 35`, `arm64-v8a` / `x86_64`） |
| **Gradle & Kotlin** | Gradle `8.13` Wrapper / AGP `8.13.2` / Kotlin `2.1.20` |
| **PICO Spatial SDK** | BOM `6.2.8`（仓库在 `settings.gradle.kts` 配置自 `https://artifact.bytedance.com/repository/Volcengine`） |
| **目标平台 / Target** | PICO OS 6（Swan 真机 / `PICO_OS_6_2` 模拟器） |

### 1. 设置环境变量（Windows PowerShell） / Set Environment Variables

```powershell
$env:JAVA_HOME = "D:\PICODev\android-studio\jbr"
$env:ANDROID_HOME = "D:\android\sdk"
```

### 2. 运行单元测试并打包 Debug APK / Run Unit Tests & Assemble Debug APK

```powershell
.\gradlew.bat :core-fsrs:test :spatial-text3d:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug
```

> **说明 / Note**：命令将执行 `:core-fsrs`（`FsrsSchedulerTest` 12 项）、`:spatial-text3d`（`EarcutAndExtrusionTest` 6 项）、`:app`（`ShadowingAndPalaceModelTest` 6 项、`JapaneseKanaPhonemizerTest` 3 项、`CurvedPageMeshBuilderTest` 2 项、`ExampleUnitTest` 1 项，合计 **30 项单元测试**）并生成双架构（`arm64-v8a` / `x86_64` 7+7 对等 `.so`）Debug APK。

### 3. 安装至 PICO OS 6 设备或模拟器并启动 / Install & Launch via ADB

```powershell
# 覆盖安装 Debug APK
adb install -r app/build/outputs/apk/debug/app-debug.apk

# 启动 EchoLoci 空间主入口
adb shell am start -n com.echoloci.spatial/.platform.LaunchActivity
```

### 4. 权限与模拟器优雅降级说明 / Permissions & Emulator Fallbacks

[`app/src/main/AndroidManifest.xml`](app/src/main/AndroidManifest.xml) 声明了 `com.picovr.permission.SPATIAL_DATA`、`android.permission.CAMERA`（`required="false"`）与 `android.permission.RECORD_AUDIO`。在 **PICO_OS_6_2 模拟器**或未授权环境中：
- `ZeroGWordFieldController` 与 `MemoryPalaceController` 自动捕获权限或追踪异常，回退至虚拟房间边界与 5 个预设虚拟底座；
- `ObjectVisionController` 通过 `Camera2YoloDetector` 自动切换“实时相机 YOLO”或“模拟桌面模式”（当相机权限缺失或模拟器无实物桌面场景时，提供预设桌面热点与全 80 类 COCO 选择器，仅显示与当前词本语种对应的单语 3D 标签）；
- `EchoAudioEngine` 默认通过 `SherpaOnnxTtsEngine` 在设备端离线实时合成 `Kokoro-82M Int8` 人声，并为系统 `TextToSpeech` 回退保留超时保护，保证学习节律不卡顿。

---

## 开源协议与第三方署名 / License & Third-Party Notices

本项目依据 **Apache License, Version 2.0** 开源，完整授权文本见 [`LICENSE`](LICENSE)；词库、模型与原生推理库（`sherpa-onnx`、`Kokoro-82M`、`YOLOv10n` 等）的第三方开源许可及署名详见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。

```text
Copyright 2026 EchoLoci Contributors
Licensed under the Apache License, Version 2.0
```
