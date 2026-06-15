package com.findhubguard

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Replaces GoogleFindMyTools' two desktop-Chrome login flows with in-app WebViews:
 *   1) EmbeddedSetup  -> capture the "oauth_token" cookie -> AAS master token.
 *   2) Security-domain vault page -> window.mm.setVaultSharedKeys() -> E2EE key.
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var status: TextView
    private val scope = CoroutineScope(Dispatchers.Main)
    private var cookiePoller: Runnable? = null
    private var securityUrl: String? = null
    private var vaultLoaded = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)
        web = findViewById(R.id.web)
        status = findViewById(R.id.status)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        // Already fully set up? Skip straight to the app.
        val state = JSONObject(App.py().callAttr("login_state").toString())
        if (state.optBoolean("logged_in") && state.optBoolean("has_shared_key")) {
            goMain(); return
        }
        if (state.optBoolean("logged_in")) startVaultFlow() else startOauthFlow()
    }

    // ---------------------------------------------------------------- step 1
    private fun startOauthFlow() {
        status.text = getString(R.string.login_step1)
        web.webViewClient = WebViewClient()
        web.loadUrl("https://accounts.google.com/EmbeddedSetup")
        pollForOauthCookie()
    }

    private fun pollForOauthCookie() {
        cookiePoller = Runnable {
            val cookies = CookieManager.getInstance().getCookie("https://accounts.google.com")
            val token = cookies?.split(";")
                ?.map { it.trim() }
                ?.firstOrNull { it.startsWith("oauth_token=") }
                ?.substringAfter("oauth_token=")
            if (!token.isNullOrEmpty()) {
                onOauthToken(token)
            } else {
                web.postDelayed(cookiePoller!!, 1000)
            }
        }
        web.postDelayed(cookiePoller!!, 1500)
    }

    private fun onOauthToken(token: String) {
        cookiePoller?.let { web.removeCallbacks(it) }
        status.text = getString(R.string.login_exchanging)
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                JSONObject(App.py().callAttr("complete_login", token).toString())
            }
            if (res.optBoolean("ok")) startVaultFlow()
            else status.text = getString(R.string.login_error, res.optString("error"))
        }
    }

    // ---------------------------------------------------------------- step 2
    private fun startVaultFlow() {
        status.text = getString(R.string.login_step2)
        web.addJavascriptInterface(VaultBridge(), "mm")
        scope.launch {
            securityUrl = withContext(Dispatchers.IO) {
                App.py().callAttr("security_domain_url").toString()
            }
            // The vault URL needs a FULL Google web session. So first sign in at
            // accounts.google.com and wait for the redirect to myaccount.google.com,
            // then load the encryption/unlock URL (window.mm is already registered).
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    if (!vaultLoaded && url != null && url.contains("myaccount.google.com")) {
                        vaultLoaded = true
                        status.text = getString(R.string.login_deriving)
                        securityUrl?.let { web.loadUrl(it) }
                    }
                }
            }
            web.loadUrl("https://accounts.google.com/")
        }
    }

    /** Native bridge the Google vault page calls: window.mm.setVaultSharedKeys(). */
    inner class VaultBridge {
        @JavascriptInterface
        fun setVaultSharedKeys(str: String, vaultKeys: String) {
            runOnUiThread { onVaultKeys(vaultKeys) }
        }
        @JavascriptInterface
        fun closeView() { /* page finished */ }
    }

    private fun onVaultKeys(vaultKeys: String) {
        status.text = getString(R.string.login_deriving)
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                JSONObject(App.py().callAttr("set_vault_keys", vaultKeys).toString())
            }
            if (res.optBoolean("ok")) goMain()
            else status.text = getString(R.string.login_error, res.optString("error"))
        }
    }

    private fun goMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
