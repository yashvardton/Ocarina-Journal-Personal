package com.ocarina.secondscreen

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.*
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

class MainActivity : AppCompatActivity() {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var webView: WebView
    private lateinit var statusText: TextView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemBars()

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#121212"))
        }

        statusText = TextView(this).apply {
            text = "Waiting for Ocarina Journal...\n\nTurn on hotspot & start Longshot on your laptop."
            setTextColor(Color.parseColor("#E0E0E0"))
            textSize = 18f
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }

        webView = WebView(this).apply {
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#121212"))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
        }

        root.addView(statusText)
        root.addView(webView)
        setContentView(root)

        startAutoDiscovery()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun getLocalSubnets(): List<String> {
        val subnets = mutableSetOf<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && addr.isSiteLocalAddress) {
                        val parts = addr.hostAddress?.split(".")
                        if (parts != null && parts.size == 4) {
                            subnets.add("${parts[0]}.${parts[1]}.${parts[2]}.")
                        }
                    }
                }
            }
        } catch (_: Exception) {}
        if (subnets.isEmpty()) subnets.add("172.16.0.")
        return subnets.toList()
    }

    private fun startAutoDiscovery() {
        val port = 8765

        scope.launch {
            while (isActive) {
                val foundIp = withContext(Dispatchers.IO) {
                    val subnets = getLocalSubnets()
                    var result: String? = null
                    for (prefix in subnets) {
                        val deferreds = (1..254).map { lastOctet ->
                            async {
                                val ip = "$prefix$lastOctet"
                                if (isPortOpen(ip, port, 300)) ip else null
                            }
                        }
                        result = deferreds.awaitAll().firstOrNull { it != null }
                        if (result != null) break
                    }
                    result
                }

                if (foundIp != null) {
                    webView.loadUrl("http://$foundIp:$port")
                    statusText.visibility = View.GONE
                    webView.visibility = View.VISIBLE
                    break
                }
                delay(1500)
            }
        }
    }

    private fun isPortOpen(ip: String, port: Int, timeoutMs: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(ip, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}
