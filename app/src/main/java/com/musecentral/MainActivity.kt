package com.musecentral

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import java.util.UUID
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private data class Account(
        val id: String,
        var name: String,
        val profile: String,
        var status: String,
        var proxy: ProxySettings = ProxySettings()
    )

    private lateinit var textEmptyAccounts: TextView
    private lateinit var layoutAccounts: LinearLayout
    private val accounts = mutableListOf<Account>()

    private val browserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        handleBrowserResult(result)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        textEmptyAccounts = findViewById(R.id.textEmptyAccounts)
        layoutAccounts = findViewById(R.id.layoutAccounts)

        loadAccounts()
        renderAccounts()

        findViewById<Button>(R.id.buttonAddAccount).setOnClickListener {
            startAddAccount()
        }
    }

    private fun startAddAccount() {
        if (accounts.size >= MAX_ACCOUNTS) {
            Toast.makeText(
                this,
                "Maksimal $MAX_ACCOUNTS akun Muse.ai",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val id = UUID.randomUUID().toString().replace("-", "")
        val intent = Intent(this, BrowserActivity::class.java).apply {
            putExtra(BrowserActivity.EXTRA_MODE, BrowserActivity.MODE_ADD)
            putExtra(BrowserActivity.EXTRA_ACCOUNT_ID, id)
            putExtra(BrowserActivity.EXTRA_PROFILE, PROFILE_PREFIX + id)
            putExtra(BrowserActivity.EXTRA_SUGGESTED_NAME, nextSuggestedName())
        }
        browserLauncher.launch(intent)
    }

    private fun openAccount(account: Account) {
        val intent = Intent(this, BrowserActivity::class.java).apply {
            putExtra(BrowserActivity.EXTRA_MODE, BrowserActivity.MODE_OPEN)
            putExtra(BrowserActivity.EXTRA_ACCOUNT_ID, account.id)
            putExtra(BrowserActivity.EXTRA_PROFILE, account.profile)
            putExtra(BrowserActivity.EXTRA_SUGGESTED_NAME, account.name)
        }
        browserLauncher.launch(intent)
    }

    private fun handleBrowserResult(result: ActivityResult) {
        if (result.resultCode != Activity.RESULT_OK) {
            return
        }
        val data = result.data ?: return
        val mode = data.getStringExtra(BrowserActivity.EXTRA_MODE) ?: return
        val id = data.getStringExtra(BrowserActivity.EXTRA_ACCOUNT_ID) ?: return
        val status = data.getStringExtra(BrowserActivity.EXTRA_STATUS)
        if (mode == BrowserActivity.MODE_ADD) {
            val name = data.getStringExtra(BrowserActivity.EXTRA_NAME) ?: return
            val profile = data.getStringExtra(BrowserActivity.EXTRA_PROFILE) ?: return
            if (accounts.none { it.id == id }) {
                accounts.add(
                    Account(id, name, profile, status ?: BrowserActivity.STATUS_ACTIVE)
                )
                saveAccounts()
                renderAccounts()
                Toast.makeText(this, "Akun \"$name\" tersimpan", Toast.LENGTH_SHORT).show()
            }
        } else if (mode == BrowserActivity.MODE_OPEN) {
            val account = accounts.firstOrNull { it.id == id } ?: return
            if (status != null && status != account.status) {
                account.status = status
                saveAccounts()
                renderAccounts()
            }
        }
    }

    private fun nextSuggestedName(): String {
        var number = accounts.size + 1
        while (true) {
            val candidate = "Akun " + number.toString().padStart(2, '0')
            if (accounts.none { it.name == candidate }) {
                return candidate
            }
            number++
        }
    }

    private fun renderAccounts() {
        layoutAccounts.removeAllViews()
        textEmptyAccounts.visibility = if (accounts.isEmpty()) View.VISIBLE else View.GONE
        for (account in accounts) {
            layoutAccounts.addView(createAccountCard(account))
        }
    }

    private fun createAccountCard(account: Account): View {
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.surfaceCard))
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (14 * density).toInt()
            }
        }

        val nameView = TextView(this).apply {
            text = account.name
            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        card.addView(nameView)

        val statusView = TextView(this).apply {
            text = if (account.status == BrowserActivity.STATUS_ACTIVE) {
                "Status: Login aktif"
            } else {
                "Status: Perlu login lagi"
            }
            setTextColor(ContextCompat.getColor(context, R.color.accentBlue))
            textSize = 13f
        }
        card.addView(statusView)

        val proxyView = TextView(this).apply {
            text = if (account.proxy.isConfigured()) {
                "Proxy: Aktif (${account.proxy.describe()})"
            } else {
                "Proxy: Nonaktif"
            }
            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
            textSize = 13f
        }
        card.addView(proxyView)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (12 * density).toInt(), 0, 0)
        }

        val openButton = Button(this).apply {
            text = "Buka"
            isAllCaps = false
            setTextColor(ContextCompat.getColor(context, android.R.color.white))
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.accentBlue)
            )
            setOnClickListener { openAccount(account) }
        }
        row.addView(openButton)

        val renameButton = Button(this).apply {
            text = "Ganti Nama"
            isAllCaps = false
            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.surface)
            )
            setOnClickListener { showRenameDialog(account) }
        }
        row.addView(renameButton)

        val deleteButton = Button(this).apply {
            text = "Hapus"
            isAllCaps = false
            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.surface)
            )
            setOnClickListener { showDeleteDialog(account) }
        }
        row.addView(deleteButton)

        card.addView(row)

        val proxyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (8 * density).toInt(), 0, 0)
        }
        val proxyButton = Button(this).apply {
            text = "Atur Proxy"
            isAllCaps = false
            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(context, R.color.surface)
            )
            setOnClickListener { showProxyDialog(account) }
        }
        proxyRow.addView(proxyButton)
        card.addView(proxyRow)

        return card
    }

    private fun showRenameDialog(account: Account) {
        val input = EditText(this).apply {
            setText(account.name)
        }
        AlertDialog.Builder(this)
            .setTitle("Ganti Nama Akun")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty()) {
                    account.name = newName
                    saveAccounts()
                    renderAccounts()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showDeleteDialog(account: Account) {
        AlertDialog.Builder(this)
            .setTitle("Hapus Akun")
            .setMessage(
                "Hapus \"${account.name}\"? Sesi login dan data WebView akun ini " +
                    "juga akan dihapus dari perangkat."
            )
            .setPositiveButton("Hapus") { _, _ ->
                accounts.remove(account)
                saveAccounts()
                deleteWebViewProfile(account.profile)
                renderAccounts()
                Toast.makeText(this, "Akun dihapus", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun deleteWebViewProfile(profile: String) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            return
        }
        try {
            ProfileStore.getInstance().deleteProfile(profile)
        } catch (e: RuntimeException) {
            // Profil gagal dihapus; data akun lain tidak terpengaruh.
        }
    }

    private fun showProxyDialog(account: Account) {
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val current = account.proxy

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }

        val enableSwitch = Switch(this).apply {
            text = "Proxy aktif"
            isChecked = current.enabled
            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
        }
        container.addView(enableSwitch)

        val typeLabel = TextView(this).apply {
            text = "Tipe proxy"
            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
        }
        container.addView(typeLabel)

        val typeSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf(ProxySettings.TYPE_HTTP, ProxySettings.TYPE_HTTPS)
            )
            setSelection(if (current.type == ProxySettings.TYPE_HTTPS) 1 else 0)
        }
        container.addView(typeSpinner)

        val hostInput = EditText(this).apply {
            hint = "Host / IP proxy"
            setText(current.host)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        container.addView(hostInput)

        val portInput = EditText(this).apply {
            hint = "Port (mis. 8080)"
            if (current.port > 0) {
                setText(current.port.toString())
            }
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        container.addView(portInput)

        val userInput = EditText(this).apply {
            hint = "Username (boleh kosong)"
            setText(current.username)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        container.addView(userInput)

        val passInput = EditText(this).apply {
            hint = "Password (boleh kosong)"
            setText(current.password)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        container.addView(passInput)

        val note = TextView(this).apply {
            text = "Password tersimpan terenkripsi di perangkat. Proxy diterapkan " +
                "saat akun ini dibuka dan dibersihkan saat akun ditutup."
            setTextColor(ContextCompat.getColor(context, R.color.accentBlue))
            textSize = 12f
        }
        container.addView(note)

        val scroll = ScrollView(this).apply { addView(container) }

        fun readSettings(): ProxySettings = ProxySettings(
            enabled = enableSwitch.isChecked,
            type = typeSpinner.selectedItem?.toString() ?: ProxySettings.TYPE_HTTP,
            host = hostInput.text.toString().trim(),
            port = portInput.text.toString().trim().toIntOrNull() ?: 0,
            username = userInput.text.toString().trim(),
            password = passInput.text.toString()
        )

        val dialog = AlertDialog.Builder(this)
            .setTitle("Proxy — ${account.name}")
            .setView(scroll)
            .setPositiveButton("Simpan") { _, _ ->
                val settings = readSettings()
                if (settings.enabled && !settings.isConfigured()) {
                    Toast.makeText(
                        this,
                        "Proxy aktif tapi host/port belum valid — periksa lagi.",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setPositiveButton
                }
                account.proxy = settings
                saveAccounts()
                renderAccounts()
                Toast.makeText(this, "Pengaturan proxy disimpan", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Tes Koneksi", null)
            .setNegativeButton("Batal", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val settings = readSettings().copy(enabled = true)
                Toast.makeText(this, "Menguji koneksi proxy...", Toast.LENGTH_SHORT).show()
                ProxyTester.test(this@MainActivity, settings) { message ->
                    Toast.makeText(
                        this@MainActivity,
                        message,
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        dialog.show()
    }

    private fun saveAccounts() {
        val array = JSONArray()
        for (account in accounts) {
            array.put(
                JSONObject()
                    .put(KEY_ID, account.id)
                    .put(KEY_NAME, account.name)
                    .put(KEY_PROFILE, account.profile)
                    .put(KEY_STATUS, account.status)
                    .put(ProxySettings.KEY_ON, account.proxy.enabled)
                    .put(ProxySettings.KEY_TYPE, account.proxy.type)
                    .put(ProxySettings.KEY_HOST, account.proxy.host)
                    .put(ProxySettings.KEY_PORT, account.proxy.port)
                    .put(ProxySettings.KEY_USER, account.proxy.username)
                    .put(
                        ProxySettings.KEY_PASS,
                        ProxyCrypto.encrypt(account.proxy.password)
                    )
            )
        }
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putString(KEY_ACCOUNTS, array.toString())
            .apply()
    }

    private fun loadAccounts() {
        accounts.clear()
        val json = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getString(KEY_ACCOUNTS, null) ?: return
        try {
            val array = JSONArray(json)
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                var id = item.optString(KEY_ID, "")
                if (id.isEmpty()) {
                    id = UUID.randomUUID().toString().replace("-", "")
                }
                var profile = item.optString(KEY_PROFILE, "")
                if (profile.isEmpty()) {
                    profile = PROFILE_PREFIX + id
                }
                val name = item.optString(KEY_NAME, "Akun")
                val status = item.optString(KEY_STATUS, BrowserActivity.STATUS_ACTIVE)
                val proxy = ProxySettings(
                    enabled = item.optBoolean(ProxySettings.KEY_ON, false),
                    type = item.optString(ProxySettings.KEY_TYPE, ProxySettings.TYPE_HTTP),
                    host = item.optString(ProxySettings.KEY_HOST, ""),
                    port = item.optInt(ProxySettings.KEY_PORT, 0),
                    username = item.optString(ProxySettings.KEY_USER, ""),
                    password = ProxyCrypto.decrypt(
                        item.optString(ProxySettings.KEY_PASS, "")
                    )
                )
                accounts.add(Account(id, name, profile, status, proxy))
            }
        } catch (e: JSONException) {
            accounts.clear()
        }
    }

    companion object {
        private const val MAX_ACCOUNTS = 15
        private const val PROFILE_PREFIX = "account_"
        private const val PREFS_NAME = "muse_central_accounts"
        private const val KEY_ACCOUNTS = "accounts_json"
        private const val KEY_ID = "id"
        private const val KEY_NAME = "name"
        private const val KEY_PROFILE = "profile"
        private const val KEY_STATUS = "status"
    }
}
