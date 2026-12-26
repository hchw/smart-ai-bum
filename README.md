# 知图相册（SmartAlbum）

一款**完全在手机本地离线运行**的 Android 智能相册：对系统相册建立一次索引，之后可以按 OCR 文字、常见画面内容和匿名相似人脸找图，并提供查看大图、左右滑动换图、分享、基础编辑和经系统确认的删除。

- **包名**：`io.dsh.smartalbum`
- **当前版本**：`1.2.2`（versionCode `7`）
- **平台**：Android 10+（minSdk 29 / targetSdk 35），当前构建仅 `arm64-v8a`
- **安装包**：[dist/SmartAlbum-1.2.2.apk](dist/SmartAlbum-1.2.2.apk)（约 56.1 MiB，个人侧载 release 构建，debug 证书签名）

> 仅支持 Android。**HarmonyOS 5.x / NEXT（纯血鸿蒙）不兼容 Android APK，无法直接安装此包。** 本应用不复制、不上传原图：OCR 文本、画面标签、人脸特征向量和极小的对齐脸缩略图保存在应用私有目录，原图仍由系统 MediaStore 管理。

## 功能

- **搜图里的文字**：设备端中文/英文 OCR；支持空格分隔的多关键词 AND 查询，结果卡片展示命中片段、文件名、日期和识别标签。
- **搜画面内容**：设备端图像通用标签离线映射为中文近义词，例如美食/食物、猫、狗、汽车、天空、宝宝、花、蔬菜。
- **相似人脸聚合**：只做匿名分组，不猜测或要求真实姓名；同一张脸跨多张照片自动形成「人物 01、人物 02…」，点进可看该组全部照片。
- **全屏查看**：双指缩放、拖动、双击放大/还原；在未放大状态左右滑动切换相邻照片，标题、日期、尺寸、序号同步更新，到头会回弹。
- **分享**：调起 Android 系统分享面板；只有用户选中接收应用后，才通过临时 URI 授权把当前这一张图交给目标应用。
- **编辑（非破坏性）**：左/右转 90°、水平镜像、拖动裁剪、重置裁剪；保存为新的 JPEG 副本到 `Pictures/ZhituAlbum`，不覆盖原图。
- **删除**：通过 Android 系统确认对话框；允许后照片移入系统回收站/最近删除，应用同步移除自己的索引记录和孤立人脸缩略图，必要时重算人物分组。
- **全离线**：最终 APK 经 `aapt dump permissions` 验证不含 `INTERNET` / `ACCESS_NETWORK_STATE`，模型随包内置，无需联网下载。

### 权限

只申请：`READ_MEDIA_IMAGES`、`READ_EXTERNAL_STORAGE`（仅 Android ≤12）、`POST_NOTIFICATIONS`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_DATA_SYNC`、`WAKE_LOCK`。

部分 ML Kit 依赖原本会合并网络权限，Manifest 用 `tools:node="remove"` 明确剥离。分享是用户主动的系统交接；接收应用自身的联网行为不由本应用控制。

## 使用

1. 安装 APK，打开「知图相册」，允许照片/媒体和通知权限。
2. 首次启动在后台本地识别；通知栏显示进度。完成后首页显示三列按时间从新到旧的照片网格，可随时切到「人物」。
3. 点搜索框输入关键词，或点快捷词：发票、微信、美食、猫、身份证、汽车、宝宝、截图；例如 `微信 发票` 会同时匹配两个词。
4. 点缩略图/搜索结果进入全屏：左右滑动换图，底部「分享 / 编辑 / 删除」，放大后拖动看图。
5. 人物标签只展示出现在两张及以上不同照片中的匿名簇；出现一次的人脸簇不展示。

### 增量索引

- 识别进度、OCR、标签、人脸特征和聚类都持久化在私有 SQLite；退出或强停后重开从断点继续。
- 每次启动只做轻量 MediaStore 元数据扫描；已完成且文件大小未变的照片不重新跑模型。
- 新增照片（包括编辑器保存的副本）只识别新增项；照片文件被替换时只重置该项，随后质量优先重聚类。
- 删除确认后立即移除索引行。卸载或清除应用数据会丢失索引，重装后需重新识别。

## 技术结构

纯 Java + 原生 View/RecyclerView，无 Kotlin/Flutter 运行时。Gradle 8.9、Android Gradle Plugin 8.7.3、JDK 17、compileSdk 35。

| 文件 | 作用 |
| --- | --- |
| `MainActivity` | 首页网格、搜索卡片、人物页、权限与状态轮询 |
| `AlbumDb` | SQLite 索引：photos / faces / clusters / meta；归一化搜索、增量同步、删除索引 |
| `IndexService` | 前台 dataSync 服务、多 worker 并行本地识别、断点续跑 |
| `LabelDictionary` | ML Kit 英文标签→中文检索词/展示词映射、相册文件夹别名 |
| `FaceEmbedder` | MobileFaceNet TFLite 本机推理；用双眼关键点对齐裁成 112×112 |
| `FaceClusterer` | 质量过滤、按质量排序的确定性余弦聚类 |
| `ViewerActivity` / `ZoomImageView` | 全屏查看、缩放拖动、左右滑动换图（放大时拖动改为平移） |
| `EditorActivity` / `CropImageView` / `EditGeometry` | 旋转、镜像、裁剪、另存 JPEG 副本 |
| `ReaderActivity` / `PeopleAdapter` | 匿名人物组列表与组内照片 |
| `ThumbnailLoader` / `PhotoAdapter` / `SearchAdapter` | 有界内存缓存缩略图和列表展示 |

### 本地模型与处理

| 能力 | 实现 |
| --- | --- |
| 中文/英文 OCR | Google ML Kit Text Recognition v2 Chinese，bundled 设备端模型 |
| 画面标签 | Google ML Kit Image Labeling，bundled 设备端通用标签；本地离线中文映射 |
| 人脸检测与双眼关键点 | Google ML Kit Face Detection，accurate 模式 |
| 人脸嵌入 | 随包 `assets/mobilefacenet.tflite`，192 维单位化向量，TensorFlow Lite 本机 CPU |
| 检索 | 归一化去空白后的 SQLite `LIKE` 子串匹配，多 token AND |

模型约 400 个通用标签的细粒度有限，不是大语言模型或开放词表 CLIP；具体查询词是否有结果取决于图片里的真实文字和已识别标签。

### 人脸分组取舍

采用**高精度优先**：保留工作位图中宽度 ≥150px 的高质量脸；全量聚类按检测质量从高到低建簇，新脸必须同时满足与簇质心、与簇内至少一张真实成员脸的余弦相似度 ≥ `0.86`。同一人的不同年龄、表情、角度、滤镜可能被拆成多个匿名组；这是为了避免把不同人误合为一组。匿名聚类不是身份认证。

### 编辑与系统手势

裁剪框横向距屏幕边缘足够远，四角手柄不会落入系统返回手势区域；编辑结果上限 3072px（最长边）并仅保存为 JPEG 副本，不保留原图 EXIF 隐私信息，也不修改原文件。

## 构建与测试

```bash
# 需要 JDK 17 和 Android SDK 35
./gradlew assembleRelease
./gradlew testDebugUnitTest

# Windows:
gradlew.bat assembleRelease
gradlew.bat testDebugUnitTest
```

Release 输出在 `app/build/outputs/apk/release/app-release.apk`。仓库的 `build.gradle` 为个人侧载使用 debug 签名证书；正式分发请换成自己的 release keystore，并检查第三方模型许可。

13 个 JVM 单元测试全部通过：

- `LabelDictionaryTest`：中文映射、未知标签保留、归一化、文件夹别名；
- `FaceClustererTest`：embedding blob 编解码、单位化、余弦相似度、严格阈值；
- `EditGeometryTest`：裁剪角约束、平移边界、像素取整和最小 1px 保护。

## 已知限制

- OCR 受字体、反光、遮挡、分辨率和视频压缩影响；只索引 `MediaStore.Images` 的静态图片，不索引视频、不编辑视频。
- 人脸分组是匿名相似度统计，不保证身份判断；阈值偏保守，优先避免误合并。
- 删除由系统管理，通常进入最近删除/回收站，并非安全擦除；回收站保留策略由系统决定。Android 10 没有系统删除确认 API，可能需要在系统相册里操作。
- 分享不内置任何云端通道；若用户选择网盘/聊天软件，对方应用如何处理文件由其自身隐私政策决定。
- 仅 arm64-v8a；模拟器/其他 ABI 需调整 `abiFilters` 并自备对应原生依赖。部分厂商 ROM 需要允许自启动、后台运行或关闭电池优化。
- 这是一个本地相册与设备端小模型应用，不是云端图库；不支持多设备同步、人物命名、批量选择、收藏、涂鸦/滤镜或视频剪辑。

## 第三方

详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。重点：MobileFaceNet TFLite 模型来源 `MCarlomagno/FaceRecognitionAuth`（BSD-3-Clause）；ML Kit 与 TensorFlow Lite 遵循各自许可。仓库不包含任何私人的测试照片、人脸缩略图、数据库或 QA 截图。
