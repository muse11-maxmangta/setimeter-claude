package com.seti.netmeter

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.*

class SpeedService : Service() {
    companion object { var running = false }

    private val handler = Handler(Looper.getMainLooper())
    private var meter = Meter()
    private lateinit var nm: NotificationManager

    private val tick = object : Runnable {
        override fun run() {
            val s = meter.read()
            Store.sample(this@SpeedService, s[0])
            nm.notify(1, speedNotification(s[0], s[1]))
            SpeedWidget.update(this@SpeedService, s[0], s[1])
            checkLimit()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("speed", "سرعت لحظه‌ای", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel("alert", "هشدار مصرف", NotificationManager.IMPORTANCE_HIGH))
        val n = speedNotification(0L, 0L)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
        running = true
        meter = Meter()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 1000)
        return START_STICKY
    }

    private fun parts(b: Long): Pair<String, String> =
        if (b < 1000L * 1024) "${b / 1024}" to "KB/s"
        else String.format(java.util.Locale.US, "%.1f", b / 1048576.0) to "MB/s"

    /** the number itself is the status bar icon */
    private fun speedIcon(b: Long): android.graphics.drawable.Icon {
        val bitmap = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)
        }
        val (number, unit) = parts(b)
        paint.textSize = 62f
        canvas.drawText(number, 48f, 54f, paint)
        paint.textSize = 38f
        canvas.drawText(unit, 48f, 92f, paint)
        return android.graphics.drawable.Icon.createWithBitmap(bitmap)
    }

    private fun speedNotification(down: Long, up: Long): Notification {
        val d = parts(down)
        val u = parts(up)
        val today = Store.day(this, dayKey(System.currentTimeMillis()))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "speed")
            .setSmallIcon(speedIcon(down + up))
            .setContentTitle("\u2066↓ ${d.first} ${d.second}    ↑ ${u.first} ${u.second}\u2069")
            .setContentText("دیتا: \u2066${size(today[0] + today[1])}\u2069    وای‌فای: \u2066${size(today[2] + today[3])}\u2069")
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .build()
    }

    private fun build(text: String, channel: String = "speed"): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_gauge)
            .setContentTitle("NetPulse")
            .setContentText(text)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun checkLimit() {
        val p = Store.prefs(this)
        val total = p.getLong("pkgTotal", 0L)
        val end = p.getLong("pkgEnd", 0L)
        val left = (total - p.getLong("pkgUsed", 0L)).coerceAtLeast(0L)
        if (total > 0 && end > System.currentTimeMillis() && left <= total / 5 && p.getLong("pkgWarned", 0L) != end) {
            p.edit().putLong("pkgWarned", end).apply()
            nm.notify(3, build("از بسته اینترنت فقط ${size(left)} مانده است", "alert"))
        }
        val limit = p.getLong("limit", 0L)
        val day = p.getString("day", "")
        if (limit > 0 && p.getLong("down", 0L) + p.getLong("up", 0L) > limit && p.getString("warned", "") != day) {
            p.edit().putString("warned", day).apply()
            nm.notify(2, build("مصرف امروز از ${size(limit)} بیشتر شد", "alert"))
        }
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(tick)
        SpeedWidget.update(this, 0L, 0L)
        super.onDestroy()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && Store.prefs(context).getBoolean("service", true)) {
            context.startForegroundService(Intent(context, SpeedService::class.java))
        }
    }
}

