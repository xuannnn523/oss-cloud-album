# ☁️ OSS 云相册 (OSS Cloud Album)

[![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B%20(API%2026--35)-34C759?logo=android)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose%20%C2%B7%20macOS%20Glass-0A84FF)](https://developer.android.com/compose)
[![Storage](https://img.shields.io/badge/Backend-Serverless%20%C2%B7%20Aliyun%20OSS-FF6A00)](https://www.aliyun.com/product/oss)

**无需自建后端服务器**，手机直连个人私有**阿里云对象存储（OSS）**的原画级安卓私人云相册客户端。

专为大容量手机相册（100GB+ 原图、实况照片与 4K/8K 视频）打造：采用经典 **macOS Sonoma / Sequoia 毛玻璃（Glassmorphism）** 视觉与全尺寸自适应布局，既保留手机本地目录 1:1 原始结构，又提供媲美手机自带系统相册的浏览、快滑、实况播放、星标收藏与文件夹管理体验。

---

## ✨ 核心特性

### 1. 原画无损直传 & 1:1 目录结构保持
- **零压缩原字节直传**：通过 `ACCESS_MEDIA_LOCATION` 与 `MediaStore.setRequireOriginal` 直接读取原始文件流，100% 保留蔡司 / 徕卡 Ultra HDR 增益层、完整拍摄参数与原始 GPS 经纬度。
- **目录与文件名 1:1 对齐**：严格按照手机相册路径（如 `DCIM/Camera/IMG_20261218_113814.jpg`、`Pictures/WeiXin/...`）同步至 OSS，下载还原回手机时也精准写回原目录。
- **增量防重传 + 512KB 分片断点续传**：本地 Room 数据库 + 远端 OSS `HeadObject` 文件大小双重校验（即使卸载重装也不会重复上传已备份的 100GB 照片）；`≥ 2MB` 大图与视频自动开启分片断点续传，随时暂停、次日接力。
- **后台稳定常驻**：基于 `WorkManager` Android 14/15 `dataSync` 前台通知服务 + `WakeLock` + `WifiLock`，内置 vivo / 小米 / 华为 / 荣耀 / OPPO / 三星等各品牌专属后台省电豁免引导。

### 2. 全品牌「实况照片（Live Photo / 动态照片）」原生支持
同时兼容安卓阵营全部两种实况底层格式：
- **双文件配对实况**（如 **vivo / iQOO OriginOS** 的 `IMG_xxxx.jpg + IMG_xxxx.mp4`、导入的 iPhone `.HEIC + .MOV`）：自动识别合并为单张 `◎` 实况照片，上传、移动、复制、重命名、收藏、下载与删除全程**双文件原子联动**，绝不拆散成散装视频。
- **单文件内嵌动态照片**（如 **小米澎湃 OS、OPPO ColorOS、华为/荣耀、三星 One UI、Google Pixel** 尾部内嵌 `ftyp` MP4 视频轨 + XMP `MicroVideoOffset / MotionPhoto`）：自动解析并提取视频流。
- **交互体验**：云端与本机大图查看器均支持**长按屏幕**或点击顶栏 **`◎ 实况`** 有声播放动态片段，播放完毕丝滑定格回高清静态原图。

### 3. 原生系统相册级浏览与整理体验
- **最新置顶倒序时间轴 + 右侧日期快滑条**：严格按真实拍摄时间（交叉解析 EXIF、`MediaStore` 与多种相机/微信/截屏文件名时间戳）倒序排列；按住右侧毛玻璃滑块（`⇅`）可在数万张照片间极速飞跃，实时弹出**悬浮日期气泡**与跨月微震反馈。
- **长按 / 横向滑动批量连选**：支持长按不松手拖动框选、多选模式下横向一划秒连选（或反选），滑至屏幕上下边缘自动平滑滚屏连选。
- **零流量云端文件夹管理**：支持**新建文件夹**，以及对选中照片进行**批量移动 / 复制**（直接调用阿里云 OSS 服务端 `CopyObject` 内部接口，毫秒级完成，**0 手机上下行流量消耗**）。
- **★ 星标收藏自动同步**：大图预览页点击右上角 `★`（或多选批量收藏），自动将原片（含配对实况视频）零流量同步至 OSS 真实的 **`收藏/`** 文件夹，多设备与电脑端 `oss-browser` 实时互通，且在「全部」视图自动去重不双影。
- **右上角 `ⓘ` 拍摄详情与地图定位**：通过 `512KB` HTTP Range 极速探针秒读相机品牌型号、镜头、焦距、光圈、快门、ISO、分辨率，自动逆地理编码展示**中文详细拍摄地址**并支持一键唤起地图 App 导航。
- **查看器百宝箱**：支持双指捏合缩放、双击定点放大、单手 `[ - | 1.0x | + ]` 缩放胶囊、**即时日期/关键词搜索（`🔍`）**、**系统原生分享（微信 / 朋友圈 / QQ / 互传）**、**顺时针旋转 90°**、**幻灯片自动联播**、**双文件联动重命名**与**一键设为手机壁纸**。

### 4. 多存储桶（Multi-Bucket）秒切 & 私有 OSS 应用内热更新
- **多 Bucket 独立空间**：同一套加密保存的 AccessKey 下可添加或**一键自动扫描导入**账号下全部 Bucket，顶栏胶囊下拉一键秒切，本地数据库按 `(bucketName, objectKey)` 严格隔离。
- **GitHub Release + 私有 OSS 双通道自动更新**：启动时同时自动检测 **GitHub Releases (`xuannnn523/oss-cloud-album`)** 与私有 Bucket 下的 `_app_update/version.json`，发现新版自动弹窗展示更新说明；点「立即更新」显示下载进度（内置国内镜像加速回退）并自动调起系统覆盖安装，点「暂不更新」保持原版本不变。

### 5. macOS 毛玻璃美学 & 全安卓自适应架构
- **macOS Glassmorphism 设计**：极光弥散渐变底色、高光 `1px` 描边半透明毛玻璃卡片、悬浮底部 Dock 与 QuickLook 预览胶囊，支持深色 / 浅色模式自动切换。
- **全机型通用兼容**：覆盖 **Android 8.0（API 26）~ Android 15+（API 35）** 全 CPU 架构；顶底栏实时动态测高防遮挡，自动适配小屏手机、主流旗舰、折叠屏展开态、安卓平板、横屏挖孔屏及系统大字号。

---

## 流量与费用

打开 **设置 → 流量与费用 → 查看详情**。切换 Bucket 后，本地统计和云端监控跟随当前 Bucket，账单和余额属于查询账号。

- **本地实时**按北京时间统计本机 OSS 请求体和成功响应体的字节数，覆盖预览、播放、下载、分片上传和重试。缓存命中、HTTP 头、TLS 开销与标准内网 Endpoint 不计入。数据按 Bucket 汇总，从启用统计起算，卸载或清除应用数据会重置。统计实时更新，磁盘写入合并约 0.5 秒，异常退出可能损失最后一小段记录。
- **云端监控估算**使用 [InternetSend](https://help.aliyun.com/zh/oss/user-guide/access-monitoring-data)，包括其他设备访问同一 Bucket 的公网流出。分钟数据约延迟 1 分钟。两种估算均按 1 GB = 1024³ 字节，仅计算下载，00:00–08:00 每 GB 0.25 元，08:00–24:00 每 GB 0.50 元。地区、套餐、优惠与其他计费项目可能影响实际费用。
- **官方账单实扣**约延迟 1–3 小时。[DescribeInstanceBill](https://help.aliyun.com/zh/user-center/developer-reference/api-bssopenapi-2017-12-14-describeinstancebill) 统计账号全部 OSS 应付、优惠券和资源包抵扣。[QueryBill](https://help.aliyun.com/zh/user-center/developer-reference/api-bssopenapi-2017-12-14-querybill) 汇总本账期 PaymentAmount，今日实扣按付款时间筛选，非零付款缺少日期时显示「—」。可用余额来自 QueryAccountBalance。
- 展开详情触发查询，监控缓存 5 分钟，费用和余额缓存 30 分钟。手动刷新也遵守缓存时间。点击 **提醒与只读密钥** 可设每月下载量和余额下限，0 表示关闭。下载达到阈值时在应用内提醒，余额在查询后提示。

默认使用已保存的 OSS 凭据。建议在同一阿里云账号下创建独立 RAM 用户，在 **RAM 控制台 → 用户 → 添加权限** 中按需授予 `AliyunCloudMonitorReadOnlyAccess` 和 [`AliyunBSSReadOnlyAccess`](https://help.aliyun.com/zh/user-center/developer-reference/api-calling-authorization)。费用只读策略允许查看账号级财务数据。将独立密钥填入应用内的监控表单，密钥使用已有加密存储，清空两项并保存可恢复复用。缺少权限时仍可使用本地统计及原有同步功能。

## 🔐 阿里云 RAM 子账号最小权限配置（推荐）

为了保障云端数据安全，强烈建议在阿里云控制台创建一个**仅限访问相册 Bucket 的 RAM 子账号**，填入 App 的 AccessKey 中（App 本地使用 Android Keystore 硬件级 `AES256-GCM` 加密存储）：

```json
{
  "Version": "1",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": [
        "oss:ListObjects",
        "oss:GetObject",
        "oss:PutObject",
        "oss:DeleteObject",
        "oss:AbortMultipartUpload",
        "oss:ListParts"
      ],
      "Resource": [
        "acs:oss:*:*:你的Bucket名称",
        "acs:oss:*:*:你的Bucket名称/*"
      ]
    },
    {
      "Effect": "Allow",
      "Action": [
        "oss:ListBuckets"
      ],
      "Resource": "*"
    }
  ]
}
```
> 注：第二段 `oss:ListBuckets` 仅用于 App 内「一键自动导入全部 Bucket」功能；若不授予该权限，也可手动输入 Bucket 名称添加。

---

## 🏗️ 项目结构

```text
oss-cloud-album/
├── app/src/main/java/com/xuan/osscloudalbum/
│   ├── MainActivity.kt                 # 根容器、动态高度悬浮 Dock 与全局查看器挂载
│   ├── OssCloudAlbumApp.kt             # 全局依赖容器与 512MB Coil 缩略图磁盘缓存配置
│   ├── data/
│   │   ├── db/                         # Room 数据库（多 Bucket 复合主键、迁移与 DAO）
│   │   ├── local/LocalMediaScanner.kt  # 本机 MediaStore 扫描、实况双文件配对与时间戳校准
│   │   ├── oss/OssDirectClient.kt      # 阿里云 OSS 直连客户端（分片续传、预签名缩略图、零流量移动/复制）
│   │   └── prefs/OssSettingsStore.kt   # AES256-GCM 加密凭据与多 Bucket 档案存储
│   ├── sync/
│   │   ├── AlbumSyncWorker.kt          # WorkManager 前台 dataSync 通知栏同步服务
│   │   ├── OssSyncEngine.kt            # 增量防重传与双文件实况原子上传引擎
│   │   └── SyncStateBus.kt             # 实时传输进度总线
│   ├── ui/
│   │   ├── AlbumViewModel.kt           # 核心状态流、星标「收藏/」同步、搜索与文件夹编排
│   │   ├── CloudTimelineScreen.kt      # 云端倒序时间轴、智能筛选、搜索与多选操作坞
│   │   ├── CloudViewerDialog.kt        # 全屏查看器（实况有声播放、手势缩放、旋转、幻灯片、EXIF 面板）
│   │   ├── LocalAlbumsScreen.kt        # 本机相册目录备份开关与全屏实况预览选传
│   │   ├── SyncSettingsScreen.kt       # macOS 风格折叠设置页、省电保活指引与传输日志
│   │   ├── TimelineFastScroller.kt     # 原生相册级右侧日期快滑条与悬浮日期气泡
│   │   ├── GridDragSelectModifier.kt   # 长按/横向滑动批量连选与上下边缘自动滚屏手势
│   │   ├── FolderDialogs.kt            # 新建文件夹、移动/复制目录选择与联动重命名弹窗
│   │   ├── BucketSwitcherBar.kt        # 顶栏多 Bucket 秒切胶囊与空间管理弹窗
│   │   ├── AppUpdateDialog.kt          # OSS 应用内自更新下载与 FileProvider 安装器
│   │   └── theme/MacGlassTheme.kt      # macOS 毛玻璃设计系统与多尺寸屏幕响应式布局参数
│   └── util/
│       ├── MediaInspector.kt           # 512KB HTTP Range EXIF/相机参数探测与中文逆地理编码
│       ├── MotionPhotoHelper.kt        # 单文件动态照片 XMP / ftyp 内嵌视频流提取器
│       └── FormatUtils.kt              # 权限分级检测、品牌保活指引与日期格式化
├── .oss-publish.json.example           # OTA 更新发布脚本配置模板
└── publish_update.py                   # 电脑端零依赖一键推送新版 APK 至私有 OSS 脚本
```

---

## 🛠️ 本地编译与签名打包

### 环境要求
- **JDK 17**
- **Android SDK** (`compileSdk = 35`, `minSdk = 26`)
- **Gradle 8.9+**

### 单元测试与调试包

设置 `JAVA_HOME` 指向包含 jlink 的完整 JDK，`ANDROID_HOME` 指向 Android SDK。在仓库根目录执行以下命令，无需任何阿里云凭据。

```bash
gradle :app:test :app:assembleDebug
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`，测试报告位于 `app/build/reports/tests/`。

### 配置正式签名（可选）
如需使用自定义正式签名密钥（保证后续版本可无缝覆盖安装），在项目根目录创建 `keystore/keystore.properties`（已被 `.gitignore` 自动忽略，不会上传至仓库）：

```properties
storeFile=your_release_key.jks
storePassword=你的密钥库密码
keyAlias=你的别名
keyPassword=你的密钥密码
```
> 若未配置 `keystore/keystore.properties`，`assembleRelease` 会自动回退使用默认调试签名以便直接编译体验。

### 编译命令
```bash
gradle assembleRelease
```
生成的安装包位于：`app/build/outputs/apk/release/app-release.apk`。

---

## 🚀 推送手机端应用内弹窗更新（双通道 OTA）

App 内置了 **GitHub Releases + 私有阿里云 OSS 双通道热更新检测**，任选一种方式发布新版即可让手机自动收到更新弹窗：

### 方式一：GitHub Actions 合并 `main` 全自动打包发版（推荐）
仓库已配置 `.github/workflows/auto-release.yml` 云端自动发版流水线，签名证书已加密托管于仓库 **Actions Secrets**（`SIGNING_KEYSTORE_BASE64` / `SIGNING_STORE_PASSWORD` / `SIGNING_KEY_ALIAS` / `SIGNING_KEY_PASSWORD`）：

1. 修改代码后，将 `app/build.gradle.kts` 中的 **`versionName`** 与 **`versionCode`** 递增（例如 `"1.0.0"` / `100` → `"1.0.1"` / `101`）；
2. 推送或合并到 `main` 分支；
3. GitHub Actions 自动在云端完成 JDK 17 + Android SDK 35 编译、使用同一正式签名证书签名并校验 V2/V3 签名、创建 **`v1.0.1` Release** 并上传 `.apk` 附件；
4. 手机端打开 **OSS 云相册** 即会自动检测到 GitHub 新版本并弹出「立即更新」按钮（内置国内网络下载加速自动回退）。

> 注：若本次提交未修改 `versionName`（或该版本 Release 已存在），流水线会自动跳过发版，也可在 GitHub Actions 页面手动触发 `workflow_dispatch` 并勾选 `force_rebuild` 强制重打包。

### 方式二：推送到个人私有阿里云 OSS（国内直连满速秒下）
无需数据线连接手机，直接通过项目自带的零依赖脚本 `publish_update.py` 即可推送到你的私有 OSS：

1. 首次使用将 `.oss-publish.json.example` 复制为 `.oss-publish.json`（已被 `.gitignore` 忽略）并填入你的 OSS 信息。
2. 执行发布：
   ```bash
   python3 publish_update.py \
     --apk ./app/build/outputs/apk/release/app-release.apk \
     --code 100 \
     --version 1.0.0 \
     --notes "更新内容说明"
   ```
3. 手机端打开 **OSS 云相册** 即可自动收到更新弹窗，点击「立即更新」一键完成升级。

---

## 📄 License

MIT License © [xuannnn523](https://github.com/xuannnn523)
