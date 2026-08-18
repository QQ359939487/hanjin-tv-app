package com.hanjinmy.tv

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.webkit.*
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var pendingPermRequest: PermissionRequest? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    companion object {
        private const val HOME_URL = "https://hanjinmy.top/tv"
        private const val VERSION_CHECK_URL = "https://hanjinmy.top/tv/app-version.json"
        private const val REQ_PERM_MEDIA = 1001
        private const val REQ_FILE_CHOOSER = 1002
        private const val TAG = "HanjinTV"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // v1.4 · 沉浸式全屏（兼容华为荣耀 / 小米 / OPPO / vivo / 三星 / 一加 等所有 Android 5+）
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersiveMode()

        webView = WebView(this)
        setContentView(webView)

        // v1.1 · 让 WebView 底色跟美业淡玫主题一致
        webView.setBackgroundColor(0xFFfaf3ef.toInt())

        // 允许 Chrome DevTools 远程调试（发布时可关）
        WebView.setWebContentsDebuggingEnabled(true)

        setupWebView()

        // v1.6 M60 · 注册 JS 桥接 (复制/保存图片/唤起微信)
        webView.addJavascriptInterface(HanjinBridge(this), "HanjinBridge")

        // 首次进入请求摄像头 + 麦克风权限
        requestMediaPermissions()

        webView.loadUrl(HOME_URL)

        // v1.3 · 启动 3 秒后异步检查更新（不阻塞加载）
        webView.postDelayed({ checkAppUpdate() }, 3000)
    }

    /**
     * v1.4: 沉浸式全屏 - 状态栏 + 导航栏透明覆盖 + 内容延伸到刘海区
     * 兼容 Android 5.0+ 所有机型（华为荣耀 4/50/60/70/80、小米、OPPO、vivo、三星、一加、鸿蒙）
     */
    private fun applyImmersiveMode() {
        try {
            // 内容延伸到系统栏之下
            WindowCompat.setDecorFitsSystemWindows(window, false)
            // 状态栏 + 导航栏 完全透明
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
            // Android 8.1+ 导航栏分割线也去掉
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                window.navigationBarDividerColor = Color.TRANSPARENT
            }
            // 内容延伸到刘海区 (Android 9+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            // Android 11+ (R+) 用新 API 隐藏系统栏；老版本用 systemUiVisibility
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } catch (e: Exception) {
            Log.w(TAG, "applyImmersiveMode failed: ${e.message}")
            // 兜底：老式 systemUiVisibility
            try {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                )
            } catch (_: Exception) {}
        }
    }

    /** 焦点回来（比如从其他 app 返回）时重新进入沉浸式 */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveMode()
    }

    /**
     * v1.3: 从服务器 /tv/app-version.json 拉最新版本信息，
     * 跟本地 versionName 对比，如果服务器更新就弹提示对话框让用户去下载。
     */
    private fun checkAppUpdate() {
        thread(name = "app-update-check") {
            try {
                val conn = URL(VERSION_CHECK_URL).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", "HanjinTVApp-UpdateCheck")
                if (conn.responseCode != 200) {
                    Log.w(TAG, "update check http ${conn.responseCode}")
                    return@thread
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(body)
                if (root.optInt("code", 0) != 200) return@thread
                val data = root.optJSONObject("data") ?: return@thread
                val remoteName = data.optString("version_name", "")
                val remoteTag = data.optString("tag", "")
                val sizeMb = data.optDouble("size_mb", 0.0)
                val downloadUrl = data.optString("download_url", "")
                val notesUrl = data.optString("release_notes", "")
                if (downloadUrl.isEmpty() || remoteName.isEmpty()) return@thread

                val pkgInfo = packageManager.getPackageInfo(packageName, 0)
                val localName = pkgInfo.versionName ?: ""

                Log.i(TAG, "版本对比 local=$localName remote=$remoteName tag=$remoteTag")

                val hasUpdate = isRemoteNewer(localName, remoteName)
                if (!hasUpdate) {
                    Log.i(TAG, "已是最新版")
                    return@thread
                }
                runOnUiThread {
                    showUpdateDialog(remoteName, sizeMb, downloadUrl, notesUrl)
                }
            } catch (e: Exception) {
                Log.w(TAG, "update check error: ${e.message}")
            }
        }
    }

    /** 简单语义化版本对比: "1.2.1" vs "1.3.0" → true */
    private fun isRemoteNewer(local: String, remote: String): Boolean {
        if (local.isBlank() || remote.isBlank()) return false
        val l = local.split(".").mapNotNull { it.toIntOrNull() }
        val r = remote.split(".").mapNotNull { it.toIntOrNull() }
        val n = maxOf(l.size, r.size)
        for (i in 0 until n) {
            val lv = l.getOrNull(i) ?: 0
            val rv = r.getOrNull(i) ?: 0
            if (rv > lv) return true
            if (rv < lv) return false
        }
        return false
    }

    private fun showUpdateDialog(newVer: String, sizeMb: Double, downloadUrl: String, notesUrl: String) {
        try {
            AlertDialog.Builder(this)
                .setTitle("🎉 有新版本 v$newVer")
                .setMessage("发现更新（${String.format("%.1f", sizeMb)} MB）\n\n建议下载安装以获得最新功能和修复。")
                .setPositiveButton("立即下载") { _, _ ->
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)))
                    } catch (e: Exception) {
                        Toast.makeText(this, "打开下载失败: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
                .setNeutralButton("查看更新说明") { _, _ ->
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(notesUrl))) } catch (_: Exception) {}
                }
                .setNegativeButton("以后再说", null)
                .setCancelable(true)
                .show()
        } catch (e: Exception) {
            Log.w(TAG, "showUpdateDialog error: ${e.message}")
        }
    }

    private fun setupWebView() {
        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false     // ⭐ 允许自动播放视频/音频
            allowFileAccess = true
            allowContentAccess = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = false
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            cacheMode = WebSettings.LOAD_NO_CACHE    // ⭐ 每次都拉最新，不缓存
            userAgentString = "$userAgentString HanjinTVApp/1.6.0"
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                // 站内链接留在 WebView 里
                if (url.contains("hanjinmy.top")) return false
                // 站外链接（如支付、微信）用系统浏览器打开
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    true
                } catch (e: Exception) { false }
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: android.net.http.SslError) {
                // 生产环境应验证证书；这里直接放行避免证书兼容问题
                handler.proceed()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {

            // ⭐ 关键 1：WebRTC 请求摄像头/麦克风权限时
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    val needed = mutableListOf<String>()
                    for (res in request.resources) {
                        when (res) {
                            PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                                    needed.add(Manifest.permission.CAMERA)
                            PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                                    needed.add(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                    if (needed.isEmpty()) {
                        request.grant(request.resources)
                    } else {
                        pendingPermRequest = request
                        ActivityCompat.requestPermissions(this@MainActivity, needed.toTypedArray(), REQ_PERM_MEDIA)
                    }
                }
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest?) {
                pendingPermRequest = null
            }

            // ⭐ 关键 2：文件选择（封面上传）
            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                try {
                    val intent = fileChooserParams.createIntent()
                    startActivityForResult(intent, REQ_FILE_CHOOSER)
                    return true
                } catch (e: Exception) {
                    this@MainActivity.filePathCallback = null
                    Toast.makeText(this@MainActivity, "无法打开文件选择器", Toast.LENGTH_SHORT).show()
                    return false
                }
            }

            // 允许 JS console 日志（调试用）
            override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                android.util.Log.d("HanjinTV-JS",
                    "${consoleMessage.messageLevel()} ${consoleMessage.message()} " +
                            "(${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})")
                return true
            }
        }
    }

    private fun requestMediaPermissions() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            needed.add(Manifest.permission.CAMERA)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            needed.add(Manifest.permission.RECORD_AUDIO)
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), REQ_PERM_MEDIA)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERM_MEDIA) {
            val allGranted = grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            pendingPermRequest?.let {
                if (allGranted) it.grant(it.resources) else it.deny()
                pendingPermRequest = null
            }
            if (!allGranted) {
                Toast.makeText(this, "未授予摄像头/麦克风权限，直播功能无法使用", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_FILE_CHOOSER) {
            val result = if (resultCode == Activity.RESULT_OK && data != null)
                WebChromeClient.FileChooserParams.parseResult(resultCode, data) else null
            filePathCallback?.onReceiveValue(result)
            filePathCallback = null
        }
    }

    // ⭐ 关键 3：物理返回键智能处理
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        try { webView.destroy() } catch (_: Exception) {}
        super.onDestroy()
    }
}

/**
 * v1.6 M60 · JavaScript 桥接类
 * 前端 window.HanjinBridge.xxx() 调用 → 走到这里的 @JavascriptInterface 方法
 * 用途:
 *  - copyToClipboard(text): 复制文本到剪贴板
 *  - saveImageToGallery(url, filename): 下载 URL 图片保存到系统相册
 *  - shareToWeChat(url, title, text, imageUrl): 唤起系统分享面板
 *  - openApp(packageName): 尝试用包名启动第三方 APP (如微信)
 */
class HanjinBridge(private val activity: MainActivity) {

    private val TAG = "HanjinBridge"

    /** JS: HanjinBridge.copyToClipboard('要复制的文本') */
    @JavascriptInterface
    fun copyToClipboard(text: String) {
        activity.runOnUiThread {
            try {
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("瀚锦直播", text))
                Toast.makeText(activity, "✅ 已复制到剪贴板", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Log.w(TAG, "copyToClipboard err: ${e.message}")
                Toast.makeText(activity, "复制失败: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    /** JS: HanjinBridge.saveImageToGallery('https://xxx.png', 'poster.png') */
    @JavascriptInterface
    fun saveImageToGallery(imageUrl: String, filename: String) {
        // 下载 + 保存到相册, 后台线程做网络请求
        thread(name = "save-image") {
            try {
                val conn = URL(imageUrl).openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.requestMethod = "GET"
                if (conn.responseCode !in 200..299) {
                    activity.runOnUiThread {
                        Toast.makeText(activity, "下载失败: HTTP ${conn.responseCode}", Toast.LENGTH_LONG).show()
                    }
                    return@thread
                }
                val bitmap: Bitmap? = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                if (bitmap == null) {
                    activity.runOnUiThread {
                        Toast.makeText(activity, "图片解码失败", Toast.LENGTH_LONG).show()
                    }
                    return@thread
                }

                val safeName = if (filename.endsWith(".png") || filename.endsWith(".jpg") || filename.endsWith(".jpeg"))
                    filename else "$filename.png"

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    // Android 10+ 用 MediaStore, 无需权限
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                        put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/HanjinTV")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val resolver = activity.contentResolver
                    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    if (uri == null) {
                        activity.runOnUiThread { Toast.makeText(activity, "无法创建相册文件", Toast.LENGTH_LONG).show() }
                        return@thread
                    }
                    val out: OutputStream? = resolver.openOutputStream(uri)
                    if (out == null) {
                        activity.runOnUiThread { Toast.makeText(activity, "无法打开输出流", Toast.LENGTH_LONG).show() }
                        return@thread
                    }
                    out.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    activity.runOnUiThread {
                        Toast.makeText(activity, "✅ 已保存到相册 (Pictures/HanjinTV)", Toast.LENGTH_LONG).show()
                    }
                } else {
                    // Android 9 及以下 用传统文件 API
                    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "HanjinTV")
                    if (!dir.exists()) dir.mkdirs()
                    val file = File(dir, safeName)
                    FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    // 通知媒体扫描
                    activity.sendBroadcast(Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(file)))
                    activity.runOnUiThread {
                        Toast.makeText(activity, "✅ 已保存到 ${file.absolutePath}", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "saveImage err: ${e.message}")
                activity.runOnUiThread {
                    Toast.makeText(activity, "保存失败: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** JS: HanjinBridge.shareToWeChat(url, title, text, imageUrl?)
     *  优先带图片分享, 图片下载失败则退到纯文本链接分享.
     *  用系统分享面板, 用户手动选择微信/朋友圈/QQ 等.
     */
    @JavascriptInterface
    fun shareToWeChat(url: String, title: String, text: String, imageUrl: String) {
        thread(name = "share") {
            var imageUri: Uri? = null
            // 尝试下载图片到临时文件 → FileProvider 分享
            if (imageUrl.isNotEmpty()) {
                try {
                    val conn = URL(imageUrl).openConnection() as HttpURLConnection
                    conn.connectTimeout = 10000
                    conn.readTimeout = 20000
                    if (conn.responseCode in 200..299) {
                        val bitmap = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                        if (bitmap != null) {
                            // 保存到 cache 目录再通过 MediaStore 拿 Uri
                            val cacheDir = File(activity.cacheDir, "share")
                            if (!cacheDir.exists()) cacheDir.mkdirs()
                            val file = File(cacheDir, "share_${System.currentTimeMillis()}.png")
                            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                            // 用系统相册 Uri (需要先保存到相册)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                val values = ContentValues().apply {
                                    put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/HanjinTV")
                                }
                                imageUri = activity.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                                if (imageUri != null) {
                                    activity.contentResolver.openOutputStream(imageUri!!)?.use {
                                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                                    }
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "share image download err: ${e.message}")
                }
            }
            activity.runOnUiThread {
                try {
                    val intent = if (imageUri != null) {
                        Intent(Intent.ACTION_SEND).apply {
                            type = "image/png"
                            putExtra(Intent.EXTRA_STREAM, imageUri)
                            putExtra(Intent.EXTRA_SUBJECT, title)
                            putExtra(Intent.EXTRA_TEXT, "$text\n$url")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                    } else {
                        Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, title)
                            putExtra(Intent.EXTRA_TEXT, "$text\n$url")
                        }
                    }
                    val chooser = Intent.createChooser(intent, "分享到")
                    activity.startActivity(chooser)
                } catch (e: Exception) {
                    Log.w(TAG, "share start err: ${e.message}")
                    Toast.makeText(activity, "分享失败: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** JS: HanjinBridge.openApp('com.tencent.mm') 尝试直接打开微信 */
    @JavascriptInterface
    fun openApp(packageName: String) {
        activity.runOnUiThread {
            try {
                val intent = activity.packageManager.getLaunchIntentForPackage(packageName)
                if (intent != null) {
                    activity.startActivity(intent)
                } else {
                    Toast.makeText(activity, "未安装该应用", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Log.w(TAG, "openApp err: ${e.message}")
                Toast.makeText(activity, "打开失败: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
