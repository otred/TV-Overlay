package com.otred.tvoverlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket

class OverlayService : Service() {

    companion object {
        const val ACTION_TEST_SUBTITLE = "com.otred.tvoverlay.TEST_SUBTITLE"
        const val ACTION_UPDATE_STYLE = "com.otred.tvoverlay.UPDATE_STYLE"
        const val UDP_DATA_PORT = 9876
        const val UDP_DISCOVERY_PORT = 9877
        var isRunning = false
        var pairingPin = "1234"
    }

    private lateinit var windowManager: WindowManager
    private var overlayView: View? = null
    private var tvBottom: TextView? = null
    private var tvTopLeft: TextView? = null
    private var tvMenu: TextView? = null

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var dataSocket: DatagramSocket? = null
    private var discoverySocket: DatagramSocket? = null
    private var clearBottomJob: Job? = null
    private var clearTopJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        startForegroundNotification()
        setupOverlayWindow()
        startUdpListeners()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TEST_SUBTITLE -> {
                showZoneText("SUBTITLE", "تجربة الترجمة الفورية: النظام جاهز ويعمل فوق شاشة اللعب بدون أي تأخير!", 5000L)
                showZoneText("TOP_LEFT", "المهمة الحالية: توجه إلى نقطة الالتقاء", 5000L)
            }
            ACTION_UPDATE_STYLE -> {
                val fontSize = intent.getFloatExtra("fontSize", 24f)
                val darkBg = intent.getBooleanExtra("darkBg", true)
                applyStyle(fontSize, darkBg)
            }
        }
        return START_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "tv_overlay_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "خدمة الترجمة الفورية",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("مترجم الشاشة نشط")
            .setContentText("بانتظار استقبال الترجمة من تطبيق الجوال...")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        startForeground(101, notification)
    }

    private fun setupOverlayWindow() {
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_subtitles, null)

        tvBottom = overlayView?.findViewById(R.id.tvBottomSubtitle)
        tvTopLeft = overlayView?.findViewById(R.id.tvTopLeftOverlay)
        tvMenu = overlayView?.findViewById(R.id.tvMenuOverlay)

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.CENTER

        windowManager.addView(overlayView, params)
    }

    private fun applyStyle(fontSize: Float, darkBg: Boolean) {
        val bgColor = if (darkBg) Color.parseColor("#CC000000") else Color.TRANSPARENT
        tvBottom?.textSize = fontSize
        tvBottom?.setBackgroundColor(bgColor)
        tvTopLeft?.textSize = (fontSize - 4f).coerceAtLeast(14f)
        tvTopLeft?.setBackgroundColor(bgColor)
    }

    private fun startUdpListeners() {
        // 1. High-speed Subtitle Receiver (Port 9876)
        serviceScope.launch {
            try {
                dataSocket = DatagramSocket(UDP_DATA_PORT)
                val buffer = ByteArray(8192)
                while (isActive) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    dataSocket?.receive(packet)
                    val payload = String(packet.data, 0, packet.length, Charsets.UTF_8)
                    handleIncomingPayload(payload)
                }
            } catch (_: Exception) {
            }
        }

        // 2. Auto-Discovery Responder for Mobile App (Port 9877)
        serviceScope.launch {
            try {
                discoverySocket = DatagramSocket(UDP_DISCOVERY_PORT)
                val buffer = ByteArray(512)
                while (isActive) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    discoverySocket?.receive(packet)
                    val msg = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                    if (msg.startsWith("OTRED_DISCOVER")) {
                        val reply = "OTRED_TV_READY|$pairingPin".toByteArray(Charsets.UTF_8)
                        val replyPacket = DatagramPacket(
                            reply,
                            reply.size,
                            packet.address,
                            packet.port
                        )
                        discoverySocket?.send(replyPacket)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun handleIncomingPayload(raw: String) {
        try {
            val json = JSONObject(raw)
            val zone = json.optString("zone", "SUBTITLE")
            val text = json.optString("text", "")
            val durationMs = json.optLong("ttl", 6000L)
            showZoneText(zone, text, durationMs)
        } catch (_: Exception) {
            // Fallback for raw plain text
            showZoneText("SUBTITLE", raw, 6000L)
        }
    }

    private fun showZoneText(zone: String, text: String, durationMs: Long) {
        serviceScope.launch(Dispatchers.Main) {
            when (zone) {
                "TOP_LEFT" -> {
                    clearTopJob?.cancel()
                    if (text.isBlank()) {
                        tvTopLeft?.visibility = View.GONE
                    } else {
                        tvTopLeft?.text = text
                        tvTopLeft?.visibility = View.VISIBLE
                        clearTopJob = launch {
                            delay(durationMs)
                            tvTopLeft?.visibility = View.GONE
                        }
                    }
                }
                "MENU" -> {
                    if (text.isBlank()) {
                        tvMenu?.visibility = View.GONE
                    } else {
                        tvMenu?.text = text
                        tvMenu?.visibility = View.VISIBLE
                    }
                }
                else -> {
                    clearBottomJob?.cancel()
                    if (text.isBlank()) {
                        tvBottom?.visibility = View.GONE
                    } else {
                        tvBottom?.text = text
                        tvBottom?.visibility = View.VISIBLE
                        clearBottomJob = launch {
                            delay(durationMs)
                            tvBottom?.visibility = View.GONE
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        isRunning = false
        dataSocket?.close()
        discoverySocket?.close()
        serviceScope.cancel()
        if (overlayView != null) {
            windowManager.removeView(overlayView)
            overlayView = null
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
