package com.seti.netmeter

import android.app.AppOpsManager
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.Build
import android.os.Process
import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.abs

private fun wlan(rx: Boolean): Long = if (android.os.Build.VERSION.SDK_INT >= 31) {
    if (rx) TrafficStats.getRxBytes("wlan0") else TrafficStats.getTxBytes("wlan0")
} else -1L
private fun traffic(rx: Boolean): LongArray {
    val mobile = if (rx) TrafficStats.getMobileRxBytes() else TrafficStats.getMobileTxBytes()
    val all = if (rx) TrafficStats.getTotalRxBytes() else TrafficStats.getTotalTxBytes()
    return longArrayOf(mobile.coerceAtLeast(0L), wlan(rx), all.coerceAtLeast(0L))
}
/** mobile and wifi bytes between two readings */
private fun split(now: LongArray, old: LongArray): LongArray {
    val m = (now[0] - old[0]).coerceAtLeast(0L)
    val w = if (now[1] >= 0 && old[1] >= 0) (now[1] - old[1]).coerceAtLeast(0L)
        else if (m == 0L) (now[2] - old[2]).coerceAtLeast(0L) else 0L
    return longArrayOf(m, w)
}
fun size(b: Long): String =
    if (b >= 1L shl 30) String.format(Locale.US, "%.2f GB", b / 1073741824.0)
    else String.format(Locale.US, "%.1f MB", b / 1048576.0)
fun dayKey(t: Long): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(t))
fun dayStart(back: Int): Long = Calendar.getInstance().apply {
    add(Calendar.DAY_OF_YEAR, -back)
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

class Meter {
    private var rx = traffic(true)
    private var tx = traffic(false)
    private var time = SystemClock.elapsedRealtime()
    fun read(): LongArray {
        val r = traffic(true); val t = traffic(false); val now = SystemClock.elapsedRealtime()
        val ms = (now - time).coerceAtLeast(1L)
        val dr = split(r, rx).sum(); val dt = split(t, tx).sum()
        rx = r; tx = t; time = now
        return longArrayOf(dr * 1000 / ms, dt * 1000 / ms, dr, dt)
    }
}

/** Byte arrays are: mobile down, mobile up, wifi down, wifi up */
object Store {
    fun prefs(c: Context) = c.getSharedPreferences("seti", Context.MODE_PRIVATE)

    private val cache = HashMap<String, Pair<Long, LongArray>>()

    /** Android's own record when Usage Access is granted, otherwise our counter */
    @Synchronized
    fun day(c: Context, key: String): LongArray {
        if (!hasAccess(c)) return stored(c, key)
        val now = SystemClock.elapsedRealtime()
        cache[key]?.let { if (now - it.first < 5000) return it.second }
        val start = SimpleDateFormat("yyyyMMdd", Locale.US).parse(key)?.time ?: return stored(c, key)
        val value = system(c, start, minOf(start + 86400000L, System.currentTimeMillis())) ?: return stored(c, key)
        cache[key] = now to value
        return value
    }

    private fun stored(c: Context, key: String): LongArray {
        val parts = prefs(c).getString("d$key", null)?.split(",")
        return LongArray(4) { parts?.get(it)?.toLong() ?: 0L }
    }

    @Synchronized
    fun sample(c: Context, speed: Long) {
        val p = prefs(c)
        val now = System.currentTimeMillis()
        val key = dayKey(now)
        val rx = traffic(true)
        val tx = traffic(false)
        val boot = android.provider.Settings.Global.getInt(c.contentResolver, "boot_count", 0)
        val rebooted = p.getInt("bootCount", boot) != boot
        val sameDay = p.getString("day", "") == key
        fun last(name: String, now: LongArray) = LongArray(3) {
            if (rebooted) (if (now[it] < 0) -1L else 0L) else p.getLong("$name$it", now[it])
        }
        val counted = p.contains("rx0") && sameDay
        val down = if (counted) split(rx, last("rx", rx)) else LongArray(2)
        val up = if (counted) split(tx, last("tx", tx)) else LongArray(2)
        val cm = c.getSystemService(ConnectivityManager::class.java)
        if (rx[1] < 0 && cm.getNetworkCapabilities(cm.activeNetwork)
                ?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true) {
            down[1] = down[1] / 2; up[1] = up[1] / 2
        }
        val delta = longArrayOf(down[0], up[0], down[1], up[1])
        val total = stored(c, key)
        // drop impossible jumps (more than 100 MB/s since the last reading)
        val seconds = ((SystemClock.elapsedRealtime() - p.getLong("at", 0L)) / 1000).coerceIn(1L, 86400L)
        for (i in 0..3) if (delta[i] > seconds * 104857600L) delta[i] = 0L
        // one-time reset of today's inflated number
        val reset = !p.getBoolean("fix17", false)
        if (reset) {
            // start today again, from Android's own record when Usage Access is on
            val real = system(c, dayStart(0), now)
            for (i in 0..3) total[i] = real?.get(i) ?: 0L
            delta.fill(0L)
        }
        for (i in 0..3) total[i] += delta[i]
        val hourKey = "u" + Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val hourBytes = (if (sameDay && !reset) p.getLong(hourKey, 0L) else 0L) + delta.sum()
        var used = p.getLong("pkgUsed", 0L) + delta[0] + delta[1]
        if (p.getBoolean("pkgWifi", false)) used += delta[2] + delta[3]
        val e = p.edit()
        for (i in 0..2) {
            e.putLong("rx$i", if (rebooted) rx[i] else maxOf(rx[i], p.getLong("rx$i", rx[i])))
            e.putLong("tx$i", if (rebooted) tx[i] else maxOf(tx[i], p.getLong("tx$i", tx[i])))
        }
        if (!sameDay || reset) for (h in 0..23) e.remove("u$h")
        e.putLong(hourKey, hourBytes)
        e.putBoolean("fix17", true).putLong("at", SystemClock.elapsedRealtime())
        e.putString("d$key", total.joinToString(",")).putString("day", key)
        e.putInt("bootCount", boot).putLong("pkgUsed", used)
        e.apply()
        val shown = if (hasAccess(c)) day(c, key) else total
        p.edit().putLong("down", shown[0] + shown[2]).putLong("up", shown[1] + shown[3]).apply()
    }

    @Suppress("DEPRECATION")
    fun hasAccess(c: Context) = c.getSystemService(AppOpsManager::class.java).checkOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED

    /** Android's own records; needs Usage Access */
    @Suppress("DEPRECATION")
    fun system(c: Context, start: Long, end: Long): LongArray? {
        if (!hasAccess(c)) return null
        return runCatching {
            val m = c.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            val a = m.querySummaryForDevice(ConnectivityManager.TYPE_MOBILE, null, start, end)
            val w = m.querySummaryForDevice(ConnectivityManager.TYPE_WIFI, null, start, end)
            longArrayOf(a.rxBytes, a.txBytes, w.rxBytes, w.txBytes)
        }.getOrNull()
    }
}

