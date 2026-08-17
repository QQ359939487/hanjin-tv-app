# 瀚锦TV Android App

> WebView 封装的直播 App，装了就能开播/看播，看起来跟原生 App 一样。

## ✨ 特性

- ✅ **摄像头/麦克风权限自动授权**（不再受浏览器限制）
- ✅ **强制不缓存**（每次打开都是最新代码，再也不会遇到"缓存问题"）
- ✅ **屏幕常亮**（主播不会锁屏）
- ✅ **横竖屏自适应**
- ✅ **返回键智能处理**
- ✅ **文件上传支持**（封面上传）

---

## 🚀 生成 APK 下载链接的两种方法

### 【方法 1 · 推荐】GitHub Actions 云打包（5 分钟拿到 APK）

**完全零环境要求，不需要装任何软件。**

#### 步骤

1. **注册 GitHub 账号**（免费）：https://github.com/signup
2. **新建仓库**：
   - 登录后点右上角 `+` → `New repository`
   - 名字：`hanjin-tv-app`
   - 选 `Public`（公开）→ 点 `Create repository`
3. **上传项目文件**：
   - 在新仓库页面点 `uploading an existing file` 链接
   - 把 `hanjin-tv-app` 文件夹里**所有文件**拖进去
   - 底部点 `Commit changes`
4. **触发打包**：
   - 顶部菜单点 `Actions`
   - 会看到 `Build Android APK` 工作流
   - 点它 → 右上角 `Run workflow` → `Run workflow`
5. **等 5-8 分钟**（首次慢，因为要下 Android SDK）
6. **下载 APK**：
   - 工作流跑完 → 点进去 → 底部 `Artifacts` → 点 `HanjinTV-APK` 下载 ZIP
   - 解压 ZIP 得到 `app-debug.apk`
   - 传到手机 → 安装

#### 遇到问题？
- 首次 workflow 失败：一般是 gradle wrapper 缺失。仓库根目录新建 `gradlew` 空文件重试即可，或点重跑
- 华为提示"未知来源"：设置 → 安全 → 允许安装未知来源应用

---

### 【方法 2】用 PWABuilder 一键生成（更简单，2 分钟）

**推荐给纯小白用户。**

1. 访问：https://www.pwabuilder.com/
2. 输入网站 URL：`https://hanjinmy.top/tv`
3. 按提示点 `Android` → `Package for Stores`
4. 选择 `Signed APK`（PWABuilder 会帮您签名）
5. 免费下载 APK

⚠️ 注意：PWABuilder 生成的是 TWA，效果比这里的 WebView 方案稍差，但**零配置**。

---

## 📱 安装到手机

1. APK 传到手机（微信/QQ/邮件都行）
2. 手机点开 APK
3. 华为/小米/OPPO 会提示"未知来源" → 允许
4. 装完后桌面出现 **瀚锦TV** 图标
5. 首次打开会问摄像头/麦克风权限 → 允许

---

## 🔧 项目结构

```
hanjin-tv-app/
├── settings.gradle              # Gradle 项目
├── build.gradle                 # 顶层构建
├── gradle.properties
├── gradle/wrapper/...
├── app/
│   ├── build.gradle             # App 模块
│   └── src/main/
│       ├── AndroidManifest.xml  # 权限声明
│       ├── java/com/hanjinmy/tv/
│       │   └── MainActivity.kt  # 主逻辑（WebView + 权限处理）
│       └── res/                 # 图标 + 主题 + 字符串
├── .github/workflows/build.yml  # 云打包脚本
├── icon-192.png, icon-512.png   # 品牌图标
└── README.md
```

## 🎨 品牌定制

想改 App 名字 / 图标 / 主题色？

- **App 名字**：改 `app/src/main/res/values/strings.xml`
- **主题色**：改 `app/src/main/res/values/colors.xml`
- **图标**：把新图标覆盖 `mipmap-*` 目录里的 `ic_launcher.png`（各尺寸都要）

## 📞 遇到问题

如果打包失败或 App 无法使用，回头找我贴报错信息。
