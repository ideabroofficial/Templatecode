package imrankst1221.website.`in`.webview

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.autofill.AutofillManager
import android.net.http.SslError
import android.webkit.*
import android.widget.Button
import android.widget.ProgressBar
import android.widget.RelativeLayout
import android.widget.Toast
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import androidx.activity.OnBackPressedCallback
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.io.File
import java.io.IOException
import java.security.NoSuchAlgorithmException
import java.security.SecureRandom
import java.security.spec.InvalidKeySpecException
import java.text.SimpleDateFormat
import java.util.*
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

class MainActivity : AppCompatActivity() {
    private lateinit var mContext: Context
    internal var mLoaded = false

    // Target URL resolved securely from AppConfig in memory
    internal val targetUrl: String
        get() = AppConfig.getDecodedUrl()

    // Splash and No-Internet Modal state
    private var isSplashDismissed = false
    private var noInternetDialog: BottomSheetDialog? = null

    // for attach files
    private var mCameraPhotoPath: String? = null
    private var mFilePathCallback: ValueCallback<Array<Uri>>? = null
    internal var doubleBackToExitPressedOnce = false

    // Navigation tracking
    private val visitedHistoryUrls = ArrayList<String>()

    private lateinit var btnTryAgain: Button
    private lateinit var mWebView: WebView
    private lateinit var prgs: ProgressBar
    private var viewSplash: View? = null
    private lateinit var layoutSplash: RelativeLayout
    private lateinit var layoutWebview: RelativeLayout
    private lateinit var layoutNoInternet: RelativeLayout

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        AppCompatDelegate.setCompatVectorFromResourcesEnabled(true)

        mContext = this
        mWebView = findViewById<View>(R.id.webview) as WebView
        prgs = findViewById<View>(R.id.progressBar) as ProgressBar
        btnTryAgain = findViewById<View>(R.id.btn_try_again) as Button
        viewSplash = findViewById(R.id.view_splash) as View
        layoutWebview = findViewById<View>(R.id.layout_webview) as RelativeLayout
        layoutNoInternet = findViewById<View>(R.id.layout_no_internet) as RelativeLayout
        layoutSplash = findViewById<View>(R.id.layout_splash) as RelativeLayout

        // Block Google Autofill & Save Password / Credential Dialogs (prevents revealing host domain)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mWebView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            layoutWebview.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            try {
                val autofillManager = getSystemService(AutofillManager::class.java)
                autofillManager?.cancel()
            } catch (e: Exception) {
                Log.w(TAG, "Autofill cancel: ${e.message}")
            }
        }

        // Configure Edge-to-Edge and Auto-detect System Bar theme via AppConfig
        setupEdgeToEdgeAndSystemBars()

        // Modern OnBackPressedCallback for Android 13-16 and back stack loop prevention
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleSmartBackPress()
            }
        })

        // Request website load
        requestForWebview()

        btnTryAgain.setOnClickListener {
            retryConnection()
        }
    }

    /**
     * Edge-to-Edge and WindowInsetsControllerCompat setup:
     * - Status bar and bottom navigation bar configured dynamically via AppConfig
     * - Auto-detects theme and sets system icons to WHITE for dark background
     *   or DARK for light background.
     */
    private fun setupEdgeToEdgeAndSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val surfaceColor = try {
            Color.parseColor(AppConfig.STATUS_BAR_COLOR)
        } catch (e: Exception) {
            Color.parseColor("#0D0B18")
        }

        if (AppConfig.IS_TRANSPARENT_STATUS_BAR) {
            window.statusBarColor = Color.TRANSPARENT
        } else {
            window.statusBarColor = surfaceColor
        }
        window.navigationBarColor = surfaceColor

        val rootLayout = findViewById<View>(R.id.swipe_container)
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { view, insets ->
            val statusBarInsets = insets.getInsets(WindowInsetsCompat.Type.statusBars())
            val navBarInsets = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            val topPadding = if (AppConfig.IS_TRANSPARENT_STATUS_BAR) 0 else statusBarInsets.top
            view.setPadding(0, topPadding, 0, navBarInsets.bottom)
            insets
        }

        autoDetectSystemBarTheme(surfaceColor)
    }

    private fun autoDetectSystemBarTheme(customBackgroundColor: Int? = null) {
        val bgColor = customBackgroundColor ?: try {
            Color.parseColor(AppConfig.STATUS_BAR_COLOR)
        } catch (e: Exception) {
            Color.parseColor("#0D0B18")
        }
        val luminance = ColorUtils.calculateLuminance(bgColor)
        val isDark = luminance < 0.5

        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        // For Dark background: Ensure system icons (time, battery, Wi-Fi, navigation buttons) turn WHITE (isAppearanceLight = false)
        // For Light background: System icons turn DARK (isAppearanceLight = true)
        insetsController.isAppearanceLightStatusBars = !isDark
        insetsController.isAppearanceLightNavigationBars = !isDark
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        autoDetectSystemBarTheme()
    }

    private fun requestForWebview() {
        if (!AppConfig.SHOW_SPLASH) {
            layoutSplash.visibility = View.GONE
            isSplashDismissed = true
        } else {
            layoutSplash.visibility = View.VISIBLE
            layoutSplash.alpha = 1f
            Handler(Looper.getMainLooper()).postDelayed({
                dismissSplash()
            }, AppConfig.SPLASH_DURATION_MS)
        }

        if (!mLoaded) {
            requestWebView()
        } else {
            mWebView.visibility = View.VISIBLE
            prgs.visibility = View.GONE
            dismissSplash()
            dismissNoInternetModal()
        }
    }

    private fun dismissSplash() {
        if (isSplashDismissed) return
        isSplashDismissed = true
        if (layoutSplash.visibility == View.VISIBLE) {
            layoutSplash.animate()
                .alpha(0f)
                .setDuration(400)
                .withEndAction {
                    layoutSplash.visibility = View.GONE
                }
                .start()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @RequiresApi(api = Build.VERSION_CODES.LOLLIPOP)
    private fun requestWebView() {
        if (internetCheck(mContext)) {
            mWebView.visibility = View.VISIBLE
            layoutNoInternet.visibility = View.GONE
            dismissNoInternetModal()
            mWebView.loadUrl(targetUrl)
        } else {
            prgs.visibility = View.GONE
            mWebView.visibility = View.GONE
            dismissSplash()
            showNoInternetModal()
            return
        }

        mWebView.isFocusable = true
        mWebView.isFocusableInTouchMode = true
        mWebView.setLayerType(View.LAYER_TYPE_NONE, null)
        mWebView.scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY

        mWebView.settings.apply {
            javaScriptEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            domStorageEnabled = true
            databaseEnabled = true
            setSupportMultipleWindows(false)
            loadWithOverviewMode = true
            useWideViewPort = true
            allowFileAccess = AppConfig.ENABLE_FILE_UPLOAD
            allowContentAccess = AppConfig.ENABLE_FILE_UPLOAD
            setGeolocationEnabled(AppConfig.ENABLE_LOCATION)

            // Block Google Autofill and native credential saving prompts
            saveFormData = false
        }

        mWebView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, url: String?): Boolean {
                if (url == null) return false
                Log.d(TAG, "URL: $url")

                // Safely route external URL schemes (tel, mailto, whatsapp, upi, intent, etc.)
                if (isExternalScheme(url)) {
                    return handleExternalUrl(url)
                }

                if (internetCheck(mContext)) {
                    view.loadUrl(url)
                } else {
                    prgs.visibility = View.GONE
                    mWebView.visibility = View.GONE
                    showNoInternetModal()
                }
                return true
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                if (url != null && !url.startsWith("data:") && !url.startsWith("about:")) {
                    val normalized = normalizeUrl(url)
                    if (normalized.isNotEmpty()) {
                        if (visitedHistoryUrls.isEmpty() || !isSamePage(visitedHistoryUrls.last(), normalized)) {
                            visitedHistoryUrls.add(normalized)
                        }
                    }
                }
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (!mLoaded) {
                    prgs.visibility = View.VISIBLE
                }
                dismissNoInternetModal()
            }

            override fun onPageFinished(view: WebView, url: String) {
                super.onPageFinished(view, url)
                mLoaded = true
                // Fix Loader Bar: completely hide progress bar when onPageFinished fires
                prgs.visibility = View.GONE
                prgs.progress = 100

                dismissNoInternetModal()
                dismissSplash()
            }

            override fun onReceivedError(
                view: WebView?,
                errorCode: Int,
                description: String?,
                failingUrl: String?
            ) {
                super.onReceivedError(view, errorCode, description, failingUrl)
                Log.e(TAG, "WebView error ($errorCode): $description for $failingUrl")
                prgs.visibility = View.GONE

                // Suppress raw full-page error
                view?.stopLoading()
                view?.loadUrl("about:blank")
                showNoInternetModal()
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                super.onReceivedError(view, request, error)
                if (request?.isForMainFrame == true) {
                    Log.e(TAG, "WebView main frame error: ${error?.description}")
                    prgs.visibility = View.GONE
                    view?.stopLoading()
                    view?.loadUrl("about:blank")
                    showNoInternetModal()
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                Log.w(TAG, "onReceivedSslError: ${error?.toString()}")
                handler?.proceed()
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                val didCrash = detail?.didCrash() ?: false
                Log.e(TAG, "WebView render process exited (didCrash=$didCrash). Handling recovery.")
                if (view != null) {
                    val parent = view.parent as? ViewGroup
                    parent?.removeView(view)
                    view.destroy()
                }
                Handler(Looper.getMainLooper()).postDelayed({
                    recreate()
                }, 200)
                return true
            }
        }

        mWebView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                if (newProgress >= 100 || mLoaded) {
                    prgs.visibility = View.GONE
                } else {
                    prgs.visibility = View.VISIBLE
                    prgs.progress = newProgress
                }
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback?
            ) {
                if (AppConfig.ENABLE_LOCATION) {
                    callback?.invoke(origin, true, false)
                } else {
                    callback?.invoke(origin, false, false)
                }
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: WebChromeClient.FileChooserParams
            ): Boolean {
                if (!AppConfig.ENABLE_FILE_UPLOAD) {
                    filePathCallback.onReceiveValue(null)
                    return false
                }

                if (mFilePathCallback != null) {
                    mFilePathCallback!!.onReceiveValue(null)
                }
                mFilePathCallback = filePathCallback

                var takePictureIntent: Intent? = null
                val hasCameraPermission = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED

                if (hasCameraPermission) {
                    val cameraIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                    if (cameraIntent.resolveActivity(this@MainActivity.packageManager) != null) {
                        try {
                            val photoFile = createImageFile()
                            mCameraPhotoPath = "file:" + photoFile.absolutePath
                            takePictureIntent = cameraIntent
                        } catch (ex: IOException) {
                            Log.e(TAG, "Unable to create Image File", ex)
                        }
                    }
                }

                val contentSelectionIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }

                val intentArray: Array<Intent?> = if (takePictureIntent != null) {
                    arrayOf(takePictureIntent)
                } else {
                    arrayOfNulls(0)
                }

                val chooserIntent = Intent(Intent.ACTION_CHOOSER).apply {
                    putExtra(Intent.EXTRA_INTENT, contentSelectionIntent)
                    putExtra(Intent.EXTRA_TITLE, "Select File")
                    if (intentArray.isNotEmpty()) {
                        putExtra(Intent.EXTRA_INITIAL_INTENTS, intentArray)
                    }
                }

                try {
                    startActivityForResult(chooserIntent, INPUT_FILE_REQUEST_CODE)
                    return true
                } catch (e: Exception) {
                    Log.e(TAG, "Error launching file chooser: ${e.message}")
                    mFilePathCallback?.onReceiveValue(null)
                    mFilePathCallback = null
                    return false
                }
            }
        }
    }

    /**
     * Smart Back Navigation:
     * 1. Detects and breaks history loops caused by in-page redirects/location.href back buttons
     *    (e.g., Profile -> Edit Profile -> Profile: pressing back returns to the page before Profile,
     *    skipping Edit Profile entirely).
     * 2. Bypasses redundant consecutive duplicate URLs and transient form-submission redirects.
     * 3. Activates double-press-to-exit only when at the true root URL.
     */
    private fun handleSmartBackPress() {
        val history = mWebView.copyBackForwardList()
        val currentIndex = history.currentIndex

        if (currentIndex <= 0) {
            handleDoubleBackToExit()
            return
        }

        val currentItem = history.getItemAtIndex(currentIndex)
        val currentUrl = currentItem?.url ?: ""
        val normalizedCurrent = normalizeUrl(currentUrl)

        // 1. Loop detection: check if current URL exists earlier in history (e.g. A -> B -> A)
        var loopOriginIndex = -1
        for (i in 0 until currentIndex) {
            val prevUrl = history.getItemAtIndex(i)?.url ?: ""
            if (isSamePage(prevUrl, normalizedCurrent)) {
                loopOriginIndex = i
                break
            }
        }

        if (loopOriginIndex >= 0) {
            val targetIndex = loopOriginIndex - 1
            if (targetIndex >= 0) {
                val steps = targetIndex - currentIndex
                mWebView.goBackOrForward(steps)
                return
            } else {
                // Loop originated at root (index 0). User is logically at the root page.
                handleDoubleBackToExit()
                return
            }
        }

        // 2. Check for duplicate consecutive entries or transient redirect/form submissions
        var stepBack = -1
        while (currentIndex + stepBack >= 0) {
            val candidateUrl = history.getItemAtIndex(currentIndex + stepBack)?.url ?: ""
            if (!isSamePage(candidateUrl, normalizedCurrent) && !isTransientOrRedirectUrl(candidateUrl)) {
                break
            }
            stepBack--
        }

        if (currentIndex + stepBack >= 0) {
            mWebView.goBackOrForward(stepBack)
        } else {
            handleDoubleBackToExit()
        }
    }

    private fun handleDoubleBackToExit() {
        if (doubleBackToExitPressedOnce) {
            finish()
            return
        }
        this.doubleBackToExitPressedOnce = true
        Toast.makeText(this, "Please click BACK again to exit", Toast.LENGTH_SHORT).show()
        Handler(Looper.getMainLooper()).postDelayed({
            doubleBackToExitPressedOnce = false
        }, 2000)
    }

    private fun normalizeUrl(url: String?): String {
        if (url.isNullOrBlank()) return ""
        var clean = url.trim()
        val hashIndex = clean.indexOf('#')
        if (hashIndex != -1) {
            clean = clean.substring(0, hashIndex)
        }
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length - 1)
        }
        return clean
    }

    private fun isSamePage(url1: String?, url2: String?): Boolean {
        val u1 = normalizeUrl(url1)
        val u2 = normalizeUrl(url2)
        if (u1.isEmpty() || u2.isEmpty()) return false
        return u1.equals(u2, ignoreCase = true)
    }

    private fun isTransientOrRedirectUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase(Locale.ROOT)
        return lower.contains("redirect") ||
               lower.contains("callback") ||
               lower.contains("oauth") ||
               lower.contains("login_check") ||
               lower.contains("auth/status") ||
               lower.contains("/post-checkout") ||
               lower.contains("form_action")
    }

    @Throws(IOException::class)
    private fun createImageFile(): File {
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val imageFileName = "JPEG_" + timeStamp + "_"
        val storageDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        return File.createTempFile(imageFileName, ".jpg", storageDir)
    }

    public override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != INPUT_FILE_REQUEST_CODE || mFilePathCallback == null) {
            super.onActivityResult(requestCode, resultCode, data)
            return
        }

        var results: Array<Uri>? = null
        if (resultCode == Activity.RESULT_OK) {
            if (data == null) {
                if (mCameraPhotoPath != null) {
                    results = arrayOf(Uri.parse(mCameraPhotoPath))
                }
            } else {
                val dataString = data.dataString
                if (dataString != null) {
                    results = arrayOf(Uri.parse(dataString))
                }
            }
        }

        mFilePathCallback!!.onReceiveValue(results)
        mFilePathCallback = null
    }

    private fun isExternalScheme(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.startsWith("tel:") ||
                lower.startsWith("mailto:") ||
                lower.startsWith("sms:") ||
                lower.startsWith("smsto:") ||
                lower.startsWith("whatsapp:") ||
                lower.startsWith("upi:") ||
                lower.startsWith("intent:") ||
                lower.startsWith("geo:") ||
                lower.startsWith("market:") ||
                lower.startsWith("play.google.com")
    }

    private fun handleExternalUrl(url: String): Boolean {
        try {
            if (url.startsWith("intent:", ignoreCase = true)) {
                val intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                if (intent != null) {
                    val packageManager = packageManager
                    val info = packageManager.resolveActivity(intent, 0)
                    if (info != null) {
                        startActivity(intent)
                        return true
                    }
                    val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                    if (!fallbackUrl.isNullOrEmpty()) {
                        mWebView.loadUrl(fallbackUrl)
                        return true
                    }
                    val pack = intent.`package`
                    if (!pack.isNullOrEmpty()) {
                        val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pack"))
                        if (marketIntent.resolveActivity(packageManager) != null) {
                            startActivity(marketIntent)
                            return true
                        }
                    }
                }
                return true
            }

            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            return true
        } catch (e: Exception) {
            Log.w(TAG, "Cannot launch external app for $url: ${e.message}")
            Toast.makeText(this, "No application found to handle this action.", Toast.LENGTH_SHORT).show()
            return true
        }
    }

    private fun showNoInternetModal() {
        if (isFinishing || isDestroyed) return

        layoutNoInternet.visibility = View.VISIBLE
        mWebView.visibility = View.GONE
        dismissSplash()

        if (noInternetDialog?.isShowing == true) {
            return
        }

        try {
            val dialog = BottomSheetDialog(this, R.style.DarkBottomSheetDialogTheme)
            val sheetView = layoutInflater.inflate(R.layout.bottom_sheet_no_internet, null)
            val btnRetry = sheetView.findViewById<Button>(R.id.btn_retry_modal)

            btnRetry.setOnClickListener {
                retryConnection()
            }

            dialog.setContentView(sheetView)
            dialog.setCancelable(true)
            dialog.show()
            noInternetDialog = dialog
        } catch (e: Exception) {
            Log.w(TAG, "BottomSheetDialog show error: ${e.message}")
        }
    }

    private fun dismissNoInternetModal() {
        try {
            if (noInternetDialog?.isShowing == true) {
                noInternetDialog?.dismiss()
            }
        } catch (e: Exception) {
            Log.w(TAG, "BottomSheetDialog dismiss error: ${e.message}")
        }
        noInternetDialog = null
        layoutNoInternet.visibility = View.GONE
    }

    private fun retryConnection() {
        if (internetCheck(mContext)) {
            dismissNoInternetModal()
            mWebView.visibility = View.VISIBLE
            prgs.visibility = View.VISIBLE
            val currentUrl = mWebView.url
            if (currentUrl.isNullOrEmpty() || currentUrl == "about:blank") {
                mWebView.loadUrl(targetUrl)
            } else {
                mWebView.reload()
            }
        } else {
            Toast.makeText(this, "Please check your network connection and try again.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        try {
            if (noInternetDialog?.isShowing == true) {
                noInternetDialog?.dismiss()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Dialog dismiss on destroy: ${e.message}")
        }
        noInternetDialog = null
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            handleSmartBackPress()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    companion object {
        internal var TAG = "---MainActivity"
        const val INPUT_FILE_REQUEST_CODE = 1
        const val EXTRA_FROM_NOTIFICATION = "EXTRA_FROM_NOTIFICATION"

        @Throws(NoSuchAlgorithmException::class, InvalidKeySpecException::class)
        fun generateKey(): SecretKey {
            val random = SecureRandom()
            val key = byteArrayOf(1, 0, 0, 0, 0, 0, 0, 1, 1, 1, 0, 1, 0, 0, 0, 0)
            return SecretKeySpec(key, "AES")
        }

        fun internetCheck(context: Context): Boolean {
            val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val network = connectivity.activeNetwork ?: return false
                val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
                return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } else {
                @Suppress("DEPRECATION")
                val networkInfo = connectivity.activeNetworkInfo
                @Suppress("DEPRECATION")
                return networkInfo != null && networkInfo.isConnected
            }
        }
    }
}
