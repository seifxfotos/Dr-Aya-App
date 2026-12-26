package com.drayakhattab.system

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private val homeUrl = "https://drayakhattab.com/all"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webView = WebView(this)
        setContentView(webView)

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }

        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            // زرار الطباعة في الموقع يفتح قايمة طباعة الأندرويد
            override fun onPageFinished(view: WebView?, url: String?) {
                view?.evaluateJavascript(
                    "window.print = function () { window.dispatchEvent(new Event('beforeprint')); AndroidBridge.printPage(); };",
                    null
                )
            }

            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("https://wa.me") || url.startsWith("whatsapp:") ||
                    url.startsWith("tel:") || url.startsWith("mailto:")) {
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {}
                    return true
                }
                return false
            }
        }

        webView.addJavascriptInterface(PrintBridge(this, webView), "AndroidBridge")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView.canGoBack()) webView.goBack()
                else { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
            }
        })

        webView.loadUrl(homeUrl)
    }

    class PrintBridge(private val context: AppCompatActivity, private val webView: WebView) {
        private fun toast(text: String) =
            context.runOnUiThread { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }

        @JavascriptInterface
        fun sendWhatsapp(base64: String, phone: String, message: String) {
            context.runOnUiThread {
                try {
                    val dir = File(context.cacheDir, "plans").apply { mkdirs() }
                    val file = File(dir, "diet-plan.png")
                    file.writeBytes(Base64.decode(base64, Base64.DEFAULT))
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

                    // نسخة في الحافظة
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newUri(context.contentResolver, "diet plan", uri))

                    // فتح شات المريض والصورة مرفقة (واتساب العادي ثم البيزنس)
                    val number = phone.filter { it.isDigit() }
                    val sent = listOf("com.whatsapp", "com.whatsapp.w4b").any { app ->
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_SEND).apply {
                                type = "image/png"
                                setPackage(app)
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_TEXT, message)
                                putExtra("jid", "$number@s.whatsapp.net")
                                clipData = ClipData.newRawUri("diet plan", uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            })
                        }.isSuccess
                    }
                    if (!sent) {
                        context.startActivity(Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://wa.me/$number?text=${Uri.encode(message)}")))
                    }
                } catch (e: Exception) {
                    toast("تعذر فتح واتساب: ${e.message}")
                }
            }
        }

        @JavascriptInterface
        fun saveImage(base64: String, fileName: String) {
            // أندرويد 9 وأقدم محتاج إذن تخزين
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
                context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                context.runOnUiThread {
                    context.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
                }
                toast("وافق على الإذن واضغط تحميل تاني")
                return
            }
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DietPlans")
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("insert failed")
                resolver.openOutputStream(uri)!!.use { it.write(Base64.decode(base64, Base64.DEFAULT)) }
                toast("الصورة اتحفظت في المعرض")
            } catch (e: Exception) {
                toast("تعذر حفظ الصورة: ${e.message}")
            }
        }

        @JavascriptInterface
        fun printPage() {
            webView.post {
                val currentUrl = webView.url ?: ""
                val isLandscape = currentUrl.contains("food_map") || currentUrl.contains("cards")
                val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
                val jobName = "DrAya_Print_${System.currentTimeMillis()}"
                val printAdapter = webView.createPrintDocumentAdapter(jobName)
                val mediaSize = if (isLandscape) PrintAttributes.MediaSize.ISO_A4.asLandscape() else PrintAttributes.MediaSize.ISO_A4.asPortrait()
                val attributes = PrintAttributes.Builder()
                    .setMediaSize(mediaSize)
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .build()
                printManager.print(jobName, printAdapter, attributes)
            }
        }
    }
}
