package com.findhubguard

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Shows the logged-in Google account + app info, with a re-login option. */
class AccountActivity : AppCompatActivity() {
    private val scope = CoroutineScope(Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_account)
        val info = findViewById<TextView>(R.id.accInfo)
        findViewById<Button>(R.id.relogin).setOnClickListener {
            startActivity(Intent(this, LoginActivity::class.java))
        }
        scope.launch {
            val acc = withContext(Dispatchers.IO) { JSONObject(App.py().callAttr("account_info").toString()) }
            val trackers = withContext(Dispatchers.IO) {
                try { JSONObject(App.py().callAttr("list_trackers").toString()).optJSONArray("trackers")?.length() ?: 0 }
                catch (e: Exception) { 0 }
            }
            val sb = StringBuilder()
            val email = acc.optString("email")
            sb.append(getString(R.string.account_email_fmt, if (email.isEmpty()) "—" else email)).append("\n")
            sb.append(getString(
                if (acc.optBoolean("logged_in")) R.string.account_logged_in else R.string.account_logged_out)).append("\n")
            sb.append(getString(R.string.account_trackers_fmt, trackers)).append("\n")
            sb.append("FindHub Guard v").append(BuildConfig.VERSION_NAME).append("\n\n")
            sb.append(getString(R.string.account_battery_note))
            info.text = sb.toString()
        }
    }
}
