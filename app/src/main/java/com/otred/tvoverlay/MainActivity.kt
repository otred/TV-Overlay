package com.otred.tvoverlay

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.Formatter
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    private lateinit var tvNetworkInfo: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnToggleService: Button
    private lateinit var btnFontSize: Button
    private lateinit var btnBgStyle: Button

    private val fontSizes = listOf(20f to "الخط: صغير", 24f to "الخط: متوسط", 30f to "الخط: كبير")
    private var fontIndex = 1
    private var isDarkBg = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvNetworkInfo = findViewById(R.id.tvNetworkInfo)
        tvStatus = findViewById(R.id.tvStatus)
        btnToggleService = findViewById(R.id.btnToggleService)
        btnFontSize = findViewById(R.id.btnFontSize)
        btnBgStyle = findViewById(R.id.btnBgStyle)

        val btnPermission: Button = findViewById(R.id.btnPermission)
        val btnTestOverlay: Button = findViewById(R.id.btnTestOverlay)

        // Generate 4-digit pairing code
        val prefs = getSharedPreferences("tv_overlay_prefs", Context.MODE_PRIVATE)
        var pin = prefs.getString("pin", null)
        if (pin == null) {
            pin = Random.nextInt(1000, 9999).toString()
            prefs.edit().putString("pin", pin).apply()
        }
        OverlayService.pairingPin = pin

        val ipAddress = getLocalIpAddress()
        tvNetworkInfo.text = "عنوان الشاشة: $ipAddress  |  رمز الربط: $pin"

        btnPermission.setOnClickListener {
            requestOverlayPermission()
        }

        btnToggleService.setOnClickListener {
            if (!hasOverlayPermission()) {
                Toast.makeText(this, "يرجى منح صلاحية الظهور فوق التطبيقات أولاً", Toast.LENGTH_LONG).show()
                requestOverlayPermission()
                return@setOnClickListener
            }
            if (OverlayService.isRunning) {
                stopService(Intent(this, OverlayService::class.java))
                updateUiState(false)
            } else {
                val intent = Intent(this, OverlayService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
                updateUiState(true)
            }
        }

        btnTestOverlay.setOnClickListener {
            if (!OverlayService.isRunning) {
                Toast.makeText(this, "شغّل خدمة استقبال الترجمة أولاً", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val testIntent = Intent(this, OverlayService::class.java).apply {
                action = OverlayService.ACTION_TEST_SUBTITLE
            }
            startService(testIntent)
        }

        btnFontSize.setOnClickListener {
            fontIndex = (fontIndex + 1) % fontSizes.size
            btnFontSize.text = fontSizes[fontIndex].second
            sendStyleUpdate()
        }

        btnBgStyle.setOnClickListener {
            isDarkBg = !isDarkBg
            btnBgStyle.text = if (isDarkBg) "الخلفية: داكنة" else "الخلفية: شفافة"
            sendStyleUpdate()
        }

        updateUiState(OverlayService.isRunning)
        btnPermission.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        updateUiState(OverlayService.isRunning)
    }

    private fun updateUiState(running: Boolean) {
        if (running) {
            tvStatus.text = "الحالة: الخدمة نشطة وجاهزة لاستقبال الترجمة فوق HDMI"
            btnToggleService.text = "2. إيقاف خدمة استقبال الترجمة"
        } else {
            tvStatus.text = if (hasOverlayPermission()) {
                "الحالة: الصلاحية مفعلة — اضغط تشغيل الخدمة"
            } else {
                "الحالة: بانتظار منح صلاحية الظهور فوق الشاشة"
            }
            btnToggleService.text = "2. تشغيل خدمة استقبال الترجمة في الخلفية"
        }
    }

    private fun sendStyleUpdate() {
        if (!OverlayService.isRunning) return
        val intent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_UPDATE_STYLE
            putExtra("fontSize", fontSizes[fontIndex].first)
            putExtra("darkBg", isDarkBg)
        }
        startService(intent)
    }

    private fun hasOverlayPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else {
            true
        }
    }

    private fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } else {
            Toast.makeText(this, "الصلاحية مفعّلة مسبقاً!", Toast.LENGTH_SHORT).show()
        }
    }

    @Suppress("DEPRECATION")
    private fun getLocalIpAddress(): String {
        return try {
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            Formatter.formatIpAddress(wifiManager.connectionInfo.ipAddress)
        } catch (_: Exception) {
            "غير متصل بالواي فاي"
        }
    }
}
