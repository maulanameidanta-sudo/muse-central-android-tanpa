package com.musecentral

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private data class ClaudeAccount(val name: String, val url: String)

    private lateinit var textEmptyAccounts: TextView
    private lateinit var layoutAccounts: LinearLayout
    private val accounts = mutableListOf<ClaudeAccount>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        textEmptyAccounts = findViewById(R.id.textEmptyAccounts)
        layoutAccounts = findViewById(R.id.layoutAccounts)

        loadAccounts()
        renderAccounts()

        findViewById<Button>(R.id.buttonAddAccount).setOnClickListener {
            showAddAccountDialog()
        }
    }

    private fun showAddAccountDialog() {
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        val inputName = EditText(this).apply {
            hint = "Nama akun (mis. Akun Utama)"
        }
        val inputUrl = EditText(this).apply {
            hint = "Alamat website Muse"
            setText(DEFAULT_URL)
        }
        container.addView(inputName)
        container.addView(inputUrl)

        AlertDialog.Builder(this)
            .setTitle("Tambah Akun Muse")
            .setView(container)
            .setPositiveButton("Simpan") { _, _ ->
                val name = inputName.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(this, "Nama akun tidak boleh kosong", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val url = normalizeUrl(inputUrl.text.toString().trim())
                accounts.add(ClaudeAccount(name, url))
                saveAccounts()
                renderAccounts()
                Toast.makeText(this, "Akun ditambahkan", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun normalizeUrl(raw: String): String = when {
        raw.isEmpty() -> DEFAULT_URL
        raw.startsWith("http://") || raw.startsWith("https://") -> raw
        else -> "https://$raw"
    }

    private fun renderAccounts() {
        layoutAccounts.removeAllViews()
        textEmptyAccounts.visibility = if (accounts.isEmpty()) View.VISIBLE else View.GONE
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()
        for (account in accounts) {
            val card = TextView(this).apply {
                text = account.name + "\n" + account.url
                setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
                textSize = 15f
                setBackgroundColor(ContextCompat.getColor(context, R.color.surfaceCard))
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (14 * density).toInt()
                }
            }
            layoutAccounts.addView(card)
        }
    }

    private fun saveAccounts() {
        val array = JSONArray()
        for (account in accounts) {
            array.put(
                JSONObject()
                    .put(KEY_NAME, account.name)
                    .put(KEY_URL, account.url)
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
                accounts.add(ClaudeAccount(item.getString(KEY_NAME), item.getString(KEY_URL)))
            }
        } catch (e: JSONException) {
            accounts.clear()
        }
    }

    companion object {
        private const val PREFS_NAME = "muse_central_accounts"
        private const val KEY_ACCOUNTS = "accounts_json"
        private const val KEY_NAME = "name"
        private const val KEY_URL = "url"
        private const val DEFAULT_URL = "https://claude.ai"
    }
}
