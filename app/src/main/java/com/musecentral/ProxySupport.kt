package com.musecentral

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.webkit.HttpAuthHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray

/**
 * Pengaturan proxy milik satu akun. Tersimpan di dalam data akun yang sama
 * (SharedPreferences muse_central_accounts), kata sandi hanya dalam bentuk
 * terenkripsi Android Keystore (lihat ProxyCrypto).
 */
data class ProxySettings(
    val enabled: Boolean = false,
    val type: String = TYPE_HTTP,
    val host: String = "",
    val port: Int = 0,
    val username: String = "",
    val password: String = ""
) {
    fun isConfigured(): Boolean = enabled && host.isNotBlank() && port in 1..65535

    fun proxyUrl(): String {
        val scheme = if (type == TYPE_HTTPS) "https" else "http"
        return "$scheme://$host:$port"
    }

    fun describe(): String = "$type $host:$port"

    companion object {
        const val TYPE_HTTP = "HTTP"
        const val TYPE_HTTPS = "HTTPS"

        const val KEY_ON = "px_on"
        const val KEY_TYPE = "px_type"
        const val KEY_HOST = "px_host"
        const val KEY_PORT = "px_port"
        const val KEY_USER = "px_user"
        const val KEY_PASS = "px_pass"

        /** Membaca pengaturan proxy akun [accountId] dari penyimpanan akun bersama. */
        fun loadForAccount(context: Context, accountId: String): ProxySettings {
            if (accountId.isEmpty()) {
                return ProxySettings()
            }
            val json = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_ACCOUNTS, null) ?: return ProxySettings()
            return try {
                val array = JSONArray(json)
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    if (item.optString("id", "") == accountId) {
                        return ProxySettings(
                            enabled = item.optBoolean(KEY_ON, false),
                            type = item.optString(KEY_TYPE, TYPE_HTTP),
                            host = item.optString(KEY_HOST, ""),
                            port = item.optInt(KEY_PORT, 0),
                            username = item.optString(KEY_USER, ""),
                            password = ProxyCrypto.decrypt(item.optString(KEY_PASS, ""))
                        )
                    }
                }
                ProxySettings()
            } catch (e: RuntimeException) {
                ProxySettings()
            }
        }

        private const val PREFS_NAME = "muse_central_accounts"
        private const val KEY_ACCOUNTS = "accounts_json"
    }
}

/** Enkripsi lokal AES-GCM dengan kunci di Android Keystore. */
object ProxyCrypto {

    private const val KEY_ALIAS = "muse_central_proxy_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) {
            return ""
        }
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val combined = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (e: Exception) {
            ""
        }
    }

    fun decrypt(encoded: String): String {
        if (encoded.isEmpty()) {
            return ""
        }
        return try {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= IV_BYTES) {
                return ""
            }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(128, combined, 0, IV_BYTES)
            )
            String(
                cipher.doFinal(combined, IV_BYTES, combined.size - IV_BYTES),
                Charsets.UTF_8
            )
        } catch (e: Exception) {
            ""
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)
        val existing = keyStore.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) {
            return existing
        }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }
}

/**
 * Menerapkan / membersihkan proxy WebView.
 *
 * PENTING (hasil audit): ProxyController AndroidX bersifat global untuk
 * seluruh proses aplikasi, bukan per profil WebView. MUSE CENTRAL hanya
 * menampilkan satu WebView akun pada satu waktu, jadi proxy diterapkan
 * tepat sebelum akun dibuka dan dibersihkan saat akun ditutup. Callback
 * [onDone] selalu dipanggil setelah perubahan benar-benar diterapkan,
 * supaya tidak ada navigasi yang memakai proxy akun sebelumnya.
 */
object ProxyApplier {

    private val mainHandler = Handler(Looper.getMainLooper())

    fun isSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)

    fun apply(settings: ProxySettings, onDone: () -> Unit) {
        if (!isSupported()) {
            onDone()
            return
        }
        try {
            if (settings.isConfigured()) {
                val config = ProxyConfig.Builder()
                    .addProxyRule(settings.proxyUrl())
                    .build()
                ProxyController.getInstance().setProxyOverride(
                    config,
                    { command -> command.run() },
                    { mainHandler.post(onDone) }
                )
            } else {
                clear(onDone)
            }
        } catch (e: RuntimeException) {
            onDone()
        }
    }

    fun clear(onDone: () -> Unit = {}) {
        if (!isSupported()) {
            onDone()
            return
        }
        try {
            ProxyController.getInstance().clearProxyOverride(
                { command -> command.run() },
                { mainHandler.post(onDone) }
            )
        } catch (e: RuntimeException) {
            onDone()
        }
    }
}

/**
 * Tes koneksi proxy yang nyata: proxy diterapkan sementara, lalu sebuah
 * WebView tersembunyi memuat layanan IP publik. Tes hanya dinyatakan
 * berhasil bila halaman benar-benar termuat lewat proxy dan mengembalikan
 * alamat IP keluar. Setelah tes selesai proxy selalu dibersihkan.
 */
object ProxyTester {

    private const val TEST_URL = "https://api.ipify.org"
    private const val TIMEOUT_MS = 25_000L

    private var running = false

    fun test(context: Context, settings: ProxySettings, onResult: (String) -> Unit) {
        if (running) {
            onResult("Tes lain sedang berjalan, tunggu sebentar.")
            return
        }
        if (!settings.isConfigured()) {
            onResult("Isi host dan port proxy yang valid dulu.")
            return
        }
        if (!ProxyApplier.isSupported()) {
            onResult("Gagal: versi WebView perangkat ini tidak mendukung pengaturan proxy.")
            return
        }
        running = true
        val handler = Handler(Looper.getMainLooper())
        var finished = false

        fun finish(message: String, webView: WebView?) {
            if (finished) {
                return
            }
            finished = true
            try {
                webView?.stopLoading()
                webView?.destroy()
            } catch (e: RuntimeException) {
                // WebView sudah berhenti.
            }
            ProxyApplier.clear {
                running = false
                onResult(message)
            }
        }

        ProxyApplier.apply(settings) {
            val webView = WebView(context)
            webView.settings.javaScriptEnabled = true
            webView.webViewClient = object : WebViewClient() {
                override fun onReceivedHttpAuthRequest(
                    view: WebView?,
                    handler: HttpAuthHandler?,
                    host: String?,
                    realm: String?
                ) {
                    if (handler != null && settings.username.isNotEmpty() &&
                        host != null && host.equals(settings.host, ignoreCase = true)
                    ) {
                        handler.proceed(settings.username, settings.password)
                    } else {
                        super.onReceivedHttpAuthRequest(view, handler, host, realm)
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    view?.evaluateJavascript("document.body.innerText") { raw ->
                        val ip = raw?.trim()?.trim('"')?.trim() ?: ""
                        if (ip.matches(Regex("[0-9a-fA-F.:]+")) && ip.contains(".")) {
                            finish(
                                "Berhasil: koneksi keluar lewat proxy, IP publik terdeteksi $ip",
                                webView
                            )
                        } else {
                            finish(
                                "Gagal: halaman uji termuat tapi IP keluar tidak terbaca.",
                                webView
                            )
                        }
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        finish(
                            "Gagal: tidak bisa menjangkau internet lewat proxy ini " +
                                "(${error?.description ?: "koneksi error"}).",
                            webView
                        )
                    }
                }
            }
            handler.postDelayed(
                {
                    finish(
                        "Gagal: waktu habis (25 detik) — proxy tidak merespons.",
                        webView
                    )
                },
                TIMEOUT_MS
            )
            webView.loadUrl(TEST_URL)
        }
    }
}
