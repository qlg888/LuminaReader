# LuminaReader（Lumina 墨韵）

[![Android](https://img.shields.io/badge/Android-API%2026%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![License: MITNC-1.0](https://img.shields.io/badge/License-MITNC--1.0-crimson.svg)](LICENSE)

一款纯本地、零广告、全格式的 Android 电子书与漫画阅读器，基于 **Kotlin + Jetpack Compose + Material 3 + Room + DataStore** 构建。

---

## 核心特性

### 14 种本地格式原生解析

| 分类 | 支持格式 | 解析能力 |
| :--- | :--- | :--- |
| **电子书** | `EPUB`、`TXT`、`MOBI`、`AZW3`、`FB2` | EPUB 2/3 目录与内嵌插图；TXT 流式字节偏移分章 + UTF-8/UTF-16/GB18030/GBK/Big5 自动识别；PalmDoc / LZ77 线性解压 |
| **文档与网页** | `DOCX`、`HTML`、`HTM`、`MD`、`RTF` | Word 段落/标题提取；HTML 语义块与表格提取；CommonMark AST；RTF 编码页自动识别 |
| **版式与漫画** | `PDF`、`CBZ`、`CBR`、`XPS`、`DJVU` | PDF 原版渲染 + Reflow 文本重排双模式；`libarchive` 原生解包 CBZ/CBR；竖排条漫、双页跨页、自动切边、夜间反色 |

### 出版级排版与防截断分页引擎
- 基于 Compose `TextMeasurer` 的逐行精确分页，杜绝底行文字垂直半行截断，内置 10 章节 LRU 缓存
- CJK 字符级逐行两端分散对齐（带中文标点避拆与溢出复测守卫）、孤立标题防拆、中英混排独立字体
- 盘古之白自动留白、单遍最长词组优先简繁双向互转、全局/单书独立排版配置
- **超级字体管家**：内置精选配置 + SAF 导入 `.ttf / .otf / .ttc` + 系统字体扫描与冷启动自动恢复

### 沉浸阅读体验与工具箱
- **四种翻页动效**：仿真卷页、覆盖平移、上下连续滚动、无动画瞬切
- **单手与交互**：匀速 VSync 自动滚屏、3×3 自定义九宫格热区、单手侧边细轨控制器与防误触保护
- **阅读资产**：零漂移字符偏移书签与备注、多色划线批注、书内全文检索、名句卡片生成、Markdown 笔记导出
- **听书与净化**：Android 离线 TTS 语音朗读（句级高亮、音频焦点/拔耳机自动暂停、定时关闭、前台服务）、支持全局/单书作用域的正则净化规则

### 本地互通与云同步
- **局域网 Wi-Fi 传书**：内建零依赖 HTTP 服务，电脑浏览器扫码/访问即可传书与导出全库备份
- **WebDAV 云同步**：零外部依赖兼容坚果云 / Alist / Nextcloud，凭据经 Android Keystore (`AES-256-GCM`) 加密落盘
- **桌面小组件与统计**：AppWidget 继续阅读卡片、阅读热力图、实时自适应阅读速度与剩余时长估算

---

## 目录结构

```text
LuminaReader/
├── .github/workflows/           # GitHub Actions CI（单元测试 + 构建 + Lint）
├── app/
│   ├── schemas/                 # Room 数据库 Schema JSON
│   ├── src/main/java/com/luminareader/
│   │   ├── core/
│   │   │   ├── backup/          # 全库 JSON 备份与 WebDAV 同步
│   │   │   ├── database/        # Room Entity / DAO / Converters
│   │   │   ├── datastore/       # 全局与单书排版配置持久化
│   │   │   ├── designsystem/    # 主题色板、极简组件与动效修饰符
│   │   │   ├── font/            # FontManager、盘古之白与简繁词组转换器
│   │   │   ├── model/           # 核心领域模型与配置枚举
│   │   │   ├── parser/          # 14 种格式解析引擎与导入管理器
│   │   │   ├── security/        # Android Keystore AES-256-GCM 加密器
│   │   │   ├── transfer/        # 局域网 HTTP Wi-Fi 传书服务
│   │   │   └── tts/             # 离线 TTS 朗读管理器与前台服务
│   │   ├── feature/
│   │   │   ├── home/            # 首页继续阅读与概览
│   │   │   ├── library/         # 书架、自定义分组、封面渲染与全库检索
│   │   │   ├── notes/           # 划线、书签、笔记导出与统计入口
│   │   │   ├── reader/          # 阅读器主界面、分页引擎、翻页容器与面板
│   │   │   ├── sample/          # 多格式示例书生成与解析自检工具
│   │   │   ├── settings/        # 全局设置、存储清理与云同步配置
│   │   │   └── stats/           # 阅读热力图与速度统计
│   │   ├── navigation/          # 底部导航与路由宿主
│   │   └── widget/              # 桌面继续阅读 AppWidget
│   └── src/test/java/           # JVM 单元测试
├── gradle/libs.versions.toml    # Gradle Version Catalog
├── LICENSE                      # MIT + NO CLAUDE License (MITNC-1.0)
└── README.md
```

---

## 构建与运行

### 环境要求
- **JDK**：JDK 21（或 JDK 17+）
- **Android SDK**：`compileSdk 37` / `minSdk 26` / `targetSdk 36`
- **IDE**：Android Studio（支持 AGP 9.x / Kotlin 2.4）

### 克隆并构建
```bash
git clone https://github.com/qlg888/LuminaReader.git
cd LuminaReader

# 运行 JVM 单元测试
./gradlew :app:testDebugUnitTest

# 构建 Debug APK
./gradlew :app:assembleDebug

# 构建 Release APK（未配置正式签名时自动回退调试签名，开箱即可安装测试）
./gradlew :app:assembleRelease
```

### 正式版签名配置（可选）
如需使用自己的正式密钥签名 Release APK，可任选以下一种方式（均已加入 `.gitignore`，不会提交至仓库）：

1. **方式一：本地属性文件** — 在项目根目录创建 `.keystore/keystore.properties`：
   ```properties
   storeFile=.keystore/your-release.jks
   storePassword=your-store-password
   keyAlias=your-key-alias
   keyPassword=your-key-password
   ```
2. **方式二：环境变量（适合 CI/CD）**：
   - `LUMINA_KS_PASS`
   - `LUMINA_KEY_ALIAS`
   - `LUMINA_KEY_PASS`

---

## 开源组件致谢

| 组件 | 用途 | 开源协议 |
| :--- | :--- | :--- |
| [AndroidX & Jetpack Compose](https://developer.android.com/jetpack) | UI 框架、Room、DataStore、Navigation | Apache-2.0 |
| [Coil 3](https://github.com/coil-kt/coil) | 封面、插图与漫画图像加载 | Apache-2.0 |
| [Jsoup](https://jsoup.org/) | EPUB / HTML / FB2 / MOBI 标记解析 | MIT |
| [CommonMark-Java](https://github.com/commonmark/commonmark-java) | Markdown AST 解析 | BSD-2-Clause |
| [juniversalchardet](https://github.com/albfernandez/juniversalchardet) | TXT 多编码自动检测 | MPL-1.1 |
| [Android libarchive](https://github.com/zhanghai/AndroidLibarchive) | CBZ / CBR 原生流式压缩包解包 | Apache-2.0 / BSD-2-Clause |

---

## 授权协议

本项目采用 **[MIT + NO CLAUDE License (MITNC-1.0)](LICENSE)**（`SPDX-License-Identifier: LicenseRef-MITNC-1.0`）发布。
