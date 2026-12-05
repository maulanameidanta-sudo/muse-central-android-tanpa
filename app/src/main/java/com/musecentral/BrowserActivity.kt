package com.musecentral

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.HttpAuthHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

class BrowserActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    private var mode: String = MODE_OPEN
    private var accountId: String = ""
    private var profileName: String = ""
    private var suggestedName: String = ""
    private var profileSupported: Boolean = false
    private var loginPromptShown: Boolean = false
    private var accountSaved: Boolean = false
    private var detectedStatus: String? = null
    private var proxySettings: ProxySettings = ProxySettings()

    // Callback unggah file milik halaman web (tombol lampiran Muse.ai).
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = fileChooserCallback
        fileChooserCallback = null
        if (callback == null) {
            return@registerForActivityResult
        }
        if (result.resultCode != Activity.RESULT_OK) {
            // Pengguna membatalkan pemilihan file.
            callback.onReceiveValue(null)
            return@registerForActivityResult
        }
        val data = result.data
        val uris: Array<Uri>? = when {
            data?.clipData != null -> {
                val clip = data.clipData!!
                Array(clip.itemCount) { i -> clip.getItemAt(i).uri }
            }
            data?.data != null -> arrayOf(data.data!!)
            else -> null
        }
        callback.onReceiveValue(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_OPEN
        accountId = intent.getStringExtra(EXTRA_ACCOUNT_ID) ?: ""
        profileName = intent.getStringExtra(EXTRA_PROFILE) ?: ""
        suggestedName = intent.getStringExtra(EXTRA_SUGGESTED_NAME) ?: ""

        // Proxy milik akun ini (mode tambah akun: belum ada proxy, selalu bersih).
        proxySettings = if (mode == MODE_OPEN) {
            ProxySettings.loadForAccount(this, accountId)
        } else {
            ProxySettings()
        }

        val density = resources.displayMetrics.density
        val pad = (12 * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.background))
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.surface))
            setPadding(pad, pad, pad, pad)
        }

        val title = TextView(this).apply {
            text = if (mode == MODE_ADD) "Login Muse.ai" else suggestedName
            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        }
        topBar.addView(title)

        if (mode == MODE_ADD) {
            val saveButton = Button(this).apply {
                text = "Simpan Akun"
                isAllCaps = false
                setOnClickListener { showSaveDialog() }
            }
            topBar.addView(saveButton)
        }

        val closeButton = Button(this).apply {
            text = "Tutup"
            isAllCaps = false
            setOnClickListener { closeWithResult() }
        }
        topBar.addView(closeButton)
        root.addView(topBar)

        webView = WebView(this)
        profileSupported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        if (profileSupported && profileName.isNotEmpty()) {
            try {
                WebViewCompat.setProfile(webView, profileName)
            } catch (e: RuntimeException) {
                profileSupported = false
            }
        }

        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url != null) {
                    handlePageFinished(url)
                }
            }

            override fun onReceivedHttpAuthRequest(
                view: WebView?,
                handler: HttpAuthHandler?,
                host: String?,
                realm: String?
            ) {
                // Hanya jawab tantangan autentikasi dari server proxy akun ini
                // sendiri; tantangan dari situs lain tidak diberi kredensial proxy.
                if (handler != null && proxySettings.isConfigured() &&
                    proxySettings.username.isNotEmpty() && host != null &&
                    host.equals(proxySettings.host, ignoreCase = true)
                ) {
                    handler.proceed(proxySettings.username, proxySettings.password)
                } else {
                    super.onReceivedHttpAuthRequest(view, handler, host, realm)
                }
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                // Batalkan callback lama yang belum terjawab, sesuai kontrak WebView.
                fileChooserCallback?.onReceiveValue(null)
                fileChooserCallback = filePathCallback
                val intent = try {
                    fileChooserParams?.createIntent()
                } catch (e: RuntimeException) {
                    null
                } ?: Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(
                        Intent.EXTRA_MIME_TYPES,
                        arrayOf("image/*", "video/*", "application/pdf", "text/*")
                    )
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return try {
                    fileChooserLauncher.launch(intent)
                    true
                } catch (e: RuntimeException) {
                    fileChooserCallback = null
                    filePathCallback?.onReceiveValue(null)
                    false
                }
            }
        }
        root.addView(
            webView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        setContentView(root)

        if (!profileSupported) {
            AlertDialog.Builder(this)
                .setTitle("Isolasi sesi tidak didukung")
                .setMessage(
                    "Versi WebView di perangkat ini belum mendukung profil terpisah. " +
                        "Sesi akun mungkin berbagi data dengan akun lain di perangkat ini. " +
                        "Perbarui Android System WebView untuk isolasi penuh."
                )
                .setPositiveButton("Mengerti", null)
                .show()
        }

        if (proxySettings.isConfigured() && !ProxyApplier.isSupported()) {
            AlertDialog.Builder(this)
                .setTitle("Proxy tidak didukung")
                .setMessage(
                    "Akun ini punya proxy aktif, tapi versi WebView di perangkat ini " +
                        "tidak mendukung pengaturan proxy. Halaman dimuat dengan " +
                        "koneksi normal TANPA proxy."
                )
                .setPositiveButton("Mengerti", null)
                .show()
        }

        // Proxy akun ini diterapkan (atau proxy lama dibersihkan) dan ditunggu
        // sampai benar-benar berlaku SEBELUM halaman pertama dimuat, supaya
        // tidak ada permintaan jaringan yang memakai proxy akun sebelumnya.
        ProxyApplier.apply(proxySettings) {
            if (!isFinishing && !isDestroyed && ::webView.isInitialized) {
                webView.loadUrl(MUSE_URL)
            }
        }
    }

    private fun handlePageFinished(url: String) {
        val loginRelated = isLoginRelated(url)
        if (mode == MODE_OPEN) {
            detectedStatus = when {
                loginRelated -> STATUS_NEEDS_LOGIN
                isMuseHost(url) -> STATUS_ACTIVE
                else -> detectedStatus
            }
        }
        if (mode == MODE_ADD && !accountSaved && !loginPromptShown &&
            isMuseHost(url) && !loginRelated
        ) {
            loginPromptShown = true
            showSaveDialog()
        }
    }

    private fun isMuseHost(url: String): Boolean {
        val host = Uri.parse(url).host ?: return false
        return host == "muse.ai" || host.endsWith(".muse.ai")
    }

    private fun isLoginRelated(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("/login") ||
            lower.contains("signin") ||
            lower.contains("sign-in") ||
            lower.contains("/auth") ||
            lower.contains("accounts.google.com") ||
            lower.contains("oauth")
    }

    private fun showSaveDialog() {
        val input = EditText(this).apply {
            setText(suggestedName)
            hint = "Nama akun"
        }
        AlertDialog.Builder(this)
            .setTitle("Simpan Akun")
            .setMessage("Beri nama akun yang baru saja login ini.")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                val name = input.text.toString().trim().ifEmpty { suggestedName }
                accountSaved = true
                val result = Intent().apply {
                    putExtra(EXTRA_MODE, MODE_ADD)
                    putExtra(EXTRA_ACCOUNT_ID, accountId)
                    putExtra(EXTRA_PROFILE, profileName)
                    putExtra(EXTRA_NAME, name)
                    putExtra(EXTRA_STATUS, STATUS_ACTIVE)
                }
                setResult(Activity.RESULT_OK, result)
                finish()
            }
            .setNegativeButton("Nanti", null)
            .show()
    }

    private fun closeWithResult() {
        if (mode == MODE_OPEN && detectedStatus != null) {
            val result = Intent().apply {
                putExtra(EXTRA_MODE, MODE_OPEN)
                putExtra(EXTRA_ACCOUNT_ID, accountId)
                putExtra(EXTRA_STATUS, detectedStatus)
            }
            setResult(Activity.RESULT_OK, result)
        } else {
            setResult(Activity.RESULT_CANCELED)
        }
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            closeWithResult()
        }
    }

    override fun onDestroy() {
        fileChooserCallback?.onReceiveValue(null)
        fileChooserCallback = null
        if (::webView.isInitialized) {
            try {
                webView.stopLoading()
                webView.destroy()
            } catch (e: RuntimeException) {
                // WebView sudah berhenti; tidak ada yang perlu dibersihkan lagi.
            }
        }
        // Proxy selalu dibersihkan saat browser akun ditutup, agar tidak ada
        // sisa proxy yang terbawa ke akun berikutnya atau pemakaian lain.
        ProxyApplier.clear()
        if (mode == MODE_ADD && !accountSaved && profileSupported && profileName.isNotEmpty()) {
            try {
                ProfileStore.getInstance().deleteProfile(profileName)
            } catch (e: RuntimeException) {
                // Profil sementara gagal dihapus; sesi yatim akan tertimpa saat id sama dipakai lagi.
            }
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_MODE = "extra_mode"
        const val EXTRA_ACCOUNT_ID = "extra_account_id"
        const val EXTRA_PROFILE = "extra_profile"
        const val EXTRA_SUGGESTED_NAME = "extra_suggested_name"
        const val EXTRA_NAME = "extra_name"
        const val EXTRA_STATUS = "extra_status"

        const val MODE_ADD = "add"
        const val MODE_OPEN = "open"

        const val STATUS_ACTIVE = "active"
        const val STATUS_NEEDS_LOGIN = "needs_login"

        private const val MUSE_URL = "https://muse.ai"
    }
}
