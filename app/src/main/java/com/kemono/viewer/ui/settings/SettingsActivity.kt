package com.kemono.viewer.ui.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.kemono.viewer.BuildConfig
import com.kemono.viewer.R
import com.kemono.viewer.data.Repository
import com.kemono.viewer.data.Settings
import com.kemono.viewer.data.net.Api
import com.kemono.viewer.databinding.ActivitySettingsBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLDecoder

/** Settings screen: network, downloads, language, updates. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var b: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)
        setSupportActionBar(b.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        b.toolbar.setNavigationOnClickListener { finish() }

        b.tvVersion.text = getString(R.string.settings_version, BuildConfig.VERSION_NAME)
        b.tvSite.text = getString(R.string.settings_site_value, Settings.BASE_URL)
        updatePathLabel()
        b.swWifi.isChecked = Settings.onlyWifiDownload
        b.etHostIp.setText(Settings.hostIp)
        updateLanguageLabel()

        b.btnPath.setOnClickListener { showPathDialog() }
        b.btnLanguage.setOnClickListener { showLanguageDialog() }
        b.btnGithub.setOnClickListener { openUrl(GITHUB_URL) }
        b.btnTest.setOnClickListener { testConnection() }
        b.btnCheckUpdate.setOnClickListener { checkUpdate() }
        b.btnReset.setOnClickListener {
            Settings.reset()
            b.swWifi.isChecked = false
            b.etHostIp.setText("")
            Api.invalidate()
            updatePathLabel()
            updateLanguageLabel()
            Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
        }
        b.btnSave.setOnClickListener {
            Settings.onlyWifiDownload = b.swWifi.isChecked
            Settings.hostIp = b.etHostIp.text?.toString().orEmpty()
            Api.invalidate()
            Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
            finish()
        }
        b.swWifi.setOnCheckedChangeListener { _, v -> Settings.onlyWifiDownload = v }
    }

    private fun updatePathLabel() {
        b.tvSaveDir.text = when {
            Settings.downloadTreeUri.isNotBlank() -> {
                val decoded = runCatching { URLDecoder.decode(Settings.downloadTreeUri, "UTF-8") }
                    .getOrDefault(Settings.downloadTreeUri)
                decoded.substringAfterLast('/', decoded).ifEmpty { getString(R.string.settings_path_custom) }
            }
            Settings.downloadPath.isNotBlank() -> Settings.downloadPath
            else -> getString(R.string.settings_path_default)
        }
    }

    /** Choose the download folder: system folder picker or a typed absolute path. */
    private fun showPathDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_download_path)
            .setMessage(R.string.settings_path_hint)
            .setPositiveButton(R.string.settings_choose_path) { _, _ ->
                runCatching {
                    startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_TREE)
                }.onFailure { Toast.makeText(this, R.string.open_url_failed, Toast.LENGTH_SHORT).show() }
            }
            .setNeutralButton(android.R.string.ok) { _, _ -> askAbsolutePath() }
            .setNegativeButton(R.string.settings_path_default) { _, _ ->
                Settings.downloadPath = ""
                Settings.downloadTreeUri = ""
                updatePathLabel()
            }
            .show()
    }

    private fun askAbsolutePath() {
        val input = android.widget.EditText(this).apply {
            setText(Settings.downloadPath)
            hint = "/storage/emulated/0/Download/RockKemono"
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_download_path)
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val path = input.text?.toString().orEmpty().trim()
                Settings.downloadPath = path
                Settings.downloadTreeUri = ""
                updatePathLabel()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_TREE && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            // Always persist the SAF tree URI — writing through ContentResolver is
            // required on Android 11+ even when a filesystem path can be derived.
            Settings.downloadTreeUri = uri.toString()
            Settings.downloadPath = ""
            updatePathLabel()
            Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
        }
    }

    /** Convert a SAF tree URI to an absolute filesystem path (common volumes). */
    private fun treeUriToPath(uri: Uri): String? {
        val decoded = runCatching { URLDecoder.decode(uri.toString(), "UTF-8") }.getOrDefault(uri.toString())
        val tree = decoded.substringAfter("tree/", "")
        if (tree.isEmpty()) return null
        val id = if (tree.contains(":")) tree.substringAfterLast(":") else tree
        return when {
            tree.startsWith("raw:/") -> tree.substringAfter("raw:")
            tree.startsWith("primary:") -> "/storage/emulated/0/" + id
            tree.startsWith("home:") -> "/storage/emulated/0/" + id
            tree.startsWith("msd:") -> {
                val volume = tree.substringAfter("msd:").substringBefore(":")
                "/storage/$volume/$id"
            }
            DocumentsContract.isDocumentUri(this, uri) -> "/storage/emulated/0/Download/$id"
            else -> null
        }
    }

    private fun showLanguageDialog() {
        val codes = arrayOf(Settings.LANG_SYSTEM, Settings.LANG_EN, Settings.LANG_ZH, Settings.LANG_JA)
        val labels = arrayOf(
            getString(R.string.settings_language_system),
            getString(R.string.settings_language_en),
            getString(R.string.settings_language_zh),
            getString(R.string.settings_language_ja),
        )
        val current = codes.indexOf(Settings.language).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_language)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                Settings.language = codes[which]
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun updateLanguageLabel() {
        b.btnLanguage.text = when (Settings.language) {
            Settings.LANG_EN -> getString(R.string.settings_language_en)
            Settings.LANG_ZH -> getString(R.string.settings_language_zh)
            Settings.LANG_JA -> getString(R.string.settings_language_ja)
            else -> getString(R.string.settings_language_system)
        }
    }

    /** Check GitHub Releases API for a newer version. */
    private fun checkUpdate() {
        b.btnCheckUpdate.isEnabled = false
        b.btnCheckUpdate.text = getString(R.string.update_checking)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val json = JSONObject(Api.get(RELEASES_API, tries = 2))
                    val tag = json.optString("tag_name").ifEmpty { json.optString("name") }
                    val version = tag.trimStart('v', 'V')
                    val body = json.optString("body").ifEmpty { json.optString("name") }
                    val apk = json.optJSONArray("assets")?.let { assets ->
                        (0 until assets.length()).map { assets.optJSONObject(it) }
                            .firstOrNull { it?.optString("name")?.endsWith(".apk") == true }
                            ?.optString("browser_download_url")
                    }.orEmpty()
                    Triple(version, body, apk)
                }
            }
            if (isFinishing || isDestroyed) return@launch
            b.btnCheckUpdate.isEnabled = true
            b.btnCheckUpdate.text = getString(R.string.settings_check_update)
            result.onSuccess { (version, body, apk) ->
                if (version.isEmpty() || compareVersion(version, BuildConfig.VERSION_NAME) <= 0) {
                    Toast.makeText(this@SettingsActivity, R.string.update_none, Toast.LENGTH_SHORT).show()
                } else {
                    MaterialAlertDialogBuilder(this@SettingsActivity)
                        .setTitle(R.string.update_available_title)
                        .setMessage(getString(R.string.update_available_msg, version, BuildConfig.VERSION_NAME, body.take(400)))
                        .setPositiveButton(R.string.update_download) { _, _ ->
                            if (apk.isNotEmpty()) openUrl(apk) else openUrl(RELEASES_URL)
                        }
                        .setNegativeButton(R.string.update_later, null)
                        .show()
                }
            }.onFailure {
                val is404 = it.message?.contains("HTTP 404") == true
                if (is404) {
                    Toast.makeText(this@SettingsActivity, R.string.update_none, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@SettingsActivity, getString(R.string.update_error, Api.lastError.ifEmpty { it.message ?: "" }), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** Compare dotted versions; returns >0 if a>b. */
    private fun compareVersion(a: String, b: String): Int {
        val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrNull(i) ?: 0
            val y = pb.getOrNull(i) ?: 0
            if (x != y) return x - y
        }
        return 0
    }

    /** Try fetching the first page and report the real reason on failure. */
    private fun testConnection() {
        Settings.hostIp = b.etHostIp.text?.toString().orEmpty()
        Api.invalidate()
        b.btnTest.isEnabled = false
        b.btnTest.text = getString(R.string.loading)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { Repository.latest(1) } }
            if (isFinishing || isDestroyed) return@launch
            b.btnTest.isEnabled = true
            b.btnTest.text = getString(R.string.settings_test_network)
            result.onSuccess { page ->
                Toast.makeText(this@SettingsActivity, getString(R.string.network_ok, page.items.size), Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(this@SettingsActivity, getString(R.string.error_with_reason, Api.lastError.ifEmpty { it.message ?: "" }), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(this, R.string.open_url_failed, Toast.LENGTH_SHORT).show() }
    }

    companion object {
        const val GITHUB_URL = "https://github.com/rockyanyan/RockKemono"
        const val RELEASES_URL = "https://github.com/rockyanyan/RockKemono/releases/latest"
        const val RELEASES_API = "https://api.github.com/repos/rockyanyan/RockKemono/releases/latest"
        const val REQ_TREE = 2042
    }
}
