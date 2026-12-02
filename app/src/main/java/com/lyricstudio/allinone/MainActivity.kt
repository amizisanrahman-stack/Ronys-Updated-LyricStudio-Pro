package com.lyricstudio.allinone

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var lastBackPress = 0L

    private val filePicker = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        fileCallback?.onReceiveValue(uris)
        fileCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // রেন্ডারের সময় স্ক্রিন বন্ধ হয়ে যাওয়া ঠেকাতে
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        webView = WebView(this)
        setContentView(webView)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        }

        webView.addJavascriptInterface(AndroidFileBridge(), "AndroidSave")
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                vw: WebView?,
                callback: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                val intent = params?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                filePicker.launch(intent)
                return true
            }
        }

        webView.loadUrl("file:///android_asset/www/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript(
                    "(function(){ return window.onAndroidBack ? window.onAndroidBack() : false; })()"
                ) { handled ->
                    if (handled != "true") {
                        val now = System.currentTimeMillis()
                        if (now - lastBackPress < 2000) {
                            isEnabled = false
                            onBackPressedDispatcher.onBackPressed()
                            isEnabled = true
                        } else {
                            lastBackPress = now
                            Toast.makeText(this@MainActivity, "বের হতে আবার ব্যাক চাপুন", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        })
    }

    inner class AndroidFileBridge {
        private val streams = ConcurrentHashMap<String, OutputStream>()

        @JavascriptInterface
        fun begin(fileName: String, mimeType: String): String {
            return try {
                val id = UUID.randomUUID().toString()
                val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                val os: OutputStream = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        put(MediaStore.Downloads.MIME_TYPE, mimeType)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
                    contentResolver.openOutputStream(uri)!!
                } else {
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    dir.mkdirs()
                    FileOutputStream(File(dir, safeName))
                }
                streams[id] = os
                id
            } catch (e: Exception) { "" }
        }

        @JavascriptInterface
        fun chunk(id: String, base64Chunk: String): Boolean {
            return try {
                streams[id]?.write(Base64.decode(base64Chunk, Base64.DEFAULT)) ?: return false
                true
            } catch (e: Exception) { false }
        }

        @JavascriptInterface
        fun finish(id: String): Boolean {
            return try {
                streams.remove(id)?.apply { flush(); close() } ?: return false
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "সেভ হয়েছে: Downloads ফোল্ডারে", Toast.LENGTH_LONG).show()
                }
                true
            } catch (e: Exception) { false }
        }
    }
}