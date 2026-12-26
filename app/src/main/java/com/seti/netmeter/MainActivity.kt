package com.seti.netmeter

import android.Manifest
import android.app.*
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.*
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.View
import android.widget.*
import org.json.JSONObject
import java.net.URL
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : Activity() {
    private val cyan = Color.parseColor("#38BDF8")
    private val green = Color.parseColor("#A855F7")
    private val orange = Color.parseColor("#FFA726")
    private val red = Color.parseColor("#FF4D5E")
    private val gray = Color.parseColor("#8FA9BF")
    private val handler = Handler(Looper.getMainLooper())
    private var meter = Meter()
    private var seconds = 0
    private var days = 7

    private lateinit var status: TextView
    private lateinit var operatorText: TextView
    private lateinit var linkText: TextView
    private lateinit var signal: SignalView
    private lateinit var gauge: GaugeView
    private lateinit var down: TextView
    private lateinit var up: TextView
    private val today = mutableListOf<Pair<TextView, ProgressBar>>()
    private lateinit var split: TextView
    private lateinit var pkgText: TextView
    private lateinit var pkgBar: ProgressBar
    private lateinit var bars: UsageChart
    private lateinit var pkgRing: RingView
    private lateinit var pkgDays: TextView
    private lateinit var pkgDaily: TextView
    private lateinit var historyText: TextView
    private lateinit var apps: LinearLayout
    private lateinit var ip: LinearLayout
    private lateinit var sparkDown: SparkView
    private lateinit var sparkUp: SparkView
    private lateinit var donut: DonutView
    private lateinit var chart: UsageChart
    private lateinit var ipScore: TextView
    private lateinit var ipCountry: TextView
    private val histDown = mutableListOf<Float>()
    private val histUp = mutableListOf<Float>()

    private val tick = object : Runnable {
        override fun run() {
            update()
            handler.postDelayed(this, 1000)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun ltr(s: String) = "\u2066$s\u2069"
    private fun tint(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    private fun shape(color: Int, radius: Int = 20) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(Color.parseColor("#1E1B4B"), Color.parseColor("#070312"))).apply {
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(2), tint(color, 150))
    }

    private fun box(parent: LinearLayout, color: Int = cyan, weight: Float = 0f) =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape(color)
            elevation = dp(6).toFloat()
            if (Build.VERSION.SDK_INT >= 28) outlineSpotShadowColor = color
            setPadding(dp(6), dp(5), dp(6), dp(5))
            val lp = LinearLayout.LayoutParams(if (weight > 0f) 0 else -1, if (weight > 0f) -1 else -2, weight)
            lp.setMargins(dp(2), dp(2), dp(2), dp(2))
            parent.addView(this, lp)
        }

    private fun row(parent: LinearLayout) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        parent.addView(this, LinearLayout.LayoutParams(-1, -2))
    }

    private fun label(parent: LinearLayout, s: String, sp: Float = 14f, color: Int = Color.WHITE) =
        TextView(this).apply {
            text = s
            textSize = sp
            setTextColor(color)
            gravity = Gravity.CENTER
            parent.addView(this, LinearLayout.LayoutParams(-1, -2))
        }

    private fun icon(parent: LinearLayout, res: Int, color: Int, s: Int = 42, click: (() -> Unit)? = null) {
        val v = ImageView(this)
        v.setImageResource(res); v.setColorFilter(color)
        v.setPadding(dp(6), dp(6), dp(6), dp(6))
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(tint(color, 25))
            setStroke(dp(2), tint(color, 170))
        }
        if (click != null) v.setOnClickListener { click() }
        parent.addView(v, LinearLayout.LayoutParams(dp(s), dp(s)).apply { setMargins(dp(2), 0, dp(2), 0) })
    }

    /** icon beside a title and a value; returns the value */
    private fun tile(parent: LinearLayout, res: Int, title: String, color: Int, weight: Float = 0f): TextView {
        val card = box(parent, color, weight)
        val line = row(card)
        icon(line, res, color, 38)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        line.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
        label(column, title, 12f, gray)
        return label(column, "—", 17f, color).apply { typeface = Typeface.DEFAULT_BOLD }
    }

    private fun bar(parent: LinearLayout, color: Int) =
        ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = ColorStateList.valueOf(color)
            parent.addView(this, LinearLayout.LayoutParams(-1, dp(9)))
        }

    private fun title(parent: LinearLayout, res: Int, s: String, color: Int) {
        val line = row(parent)
        icon(line, res, color, 36)
        label(line, s, 17f).typeface = Typeface.DEFAULT_BOLD
    }

    private fun button(parent: LinearLayout, s: String, color: Int, click: () -> Unit) {
        val card = box(parent, color)
        card.setOnClickListener { click() }
        label(card, s, 15f, color)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.parseColor("#030014"))
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(4), dp(4), dp(4), dp(7))
        }
        scroll.addView(page)

        val head = row(page)
        icon(head, R.drawable.ic_gauge, green, 64)
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        head.addView(names, LinearLayout.LayoutParams(0, -2, 1f))
        label(names, "NetPulse", 26f).typeface = Typeface.DEFAULT_BOLD
        label(names, "داشبورد سرعت شبکه  •  آبی بنفش نئونی", 11f, gray)
        icon(head, R.drawable.ic_bell, cyan) {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
        icon(head, R.drawable.ic_gear, cyan) { settings() }
        val net = row(box(page, green))
        signal = SignalView(this)
        net.addView(signal, LinearLayout.LayoutParams(dp(52), dp(38)))
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        net.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        operatorText = label(info, "", 18f)
        operatorText.typeface = Typeface.DEFAULT_BOLD
        status = label(info, "", 12f, gray)
        linkText = label(net, "", 13f, green)
        linkText.layoutParams = LinearLayout.LayoutParams(dp(86), dp(34))
        linkText.background = shape(green, 17)

        val main = box(page, green)
        label(main, "سرعت دانلود فعلی", 14f, cyan)
        gauge = GaugeView(this)
        gauge.max = Store.prefs(this).getInt("max", 100).toFloat()
        main.addView(gauge)
        val speeds = row(main)
        down = tile(speeds, R.drawable.ic_download, "دانلود • دریافت لحظه‌ای", cyan, 1f)
        up = tile(speeds, R.drawable.ic_upload, "آپلود • ارسال لحظه‌ای", green, 1f)
        val sparks = row(main)
        sparkDown = SparkView(this, cyan); sparkUp = SparkView(this, green)
        sparks.addView(sparkDown, LinearLayout.LayoutParams(0, dp(42), 1f))
        sparks.addView(sparkUp, LinearLayout.LayoutParams(0, dp(42), 1f))
        label(main, "▲ نسبت به قبل  •  پایدار  •  زنده ●", 11f, gray)

        val cards = row(page)
        for ((i, color) in listOf(green, cyan).withIndex()) {
            val value = tile(cards, if (i == 0) R.drawable.ic_download else R.drawable.ic_upload,
                if (i == 0) "دانلود امروز" else "آپلود امروز", color, 1f)
            val holder = value.parent.parent.parent as LinearLayout
            today.add(value to bar(holder, color).also { it.visibility = View.GONE })
            label(holder, "از ساعت ۰۰:۰۰", 10f, gray)
        }
        split = label(box(page), "", 13f, gray)

        val pkg = box(page, green)
        title(pkg, R.drawable.ic_package, "بسته اینترنت", green)
        val top = row(pkg)
        pkgRing = RingView(this)
        top.addView(pkgRing, LinearLayout.LayoutParams(dp(130), dp(130)))
        pkgText = label(top, "", 16f)
        pkgText.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        val facts = row(pkg)
        pkgDays = tile(facts, R.drawable.ic_history, "روز مانده", cyan, 1f)
        pkgDaily = tile(facts, R.drawable.ic_usage, "سهم هر روز", green, 1f)
        button(pkg, "＋ ثبت بسته جدید", green) { newPackage() }

        val chartCard = box(page, green)
        title(chartCard, R.drawable.ic_usage, "مصرف امروز، ساعت به ساعت", green)
        chart = UsageChart(this)
        chartCard.addView(chart, LinearLayout.LayoutParams(-1, dp(170)))
        val history = box(page)
        title(history, R.drawable.ic_history, "تاریخچه مصرف", cyan)
        val tabs = row(history)
        for ((s, n) in listOf("هفتگی" to 7, "ماهانه" to 30)) {
            val t = label(tabs, s, 14f, cyan)
            t.layoutParams = LinearLayout.LayoutParams(0, dp(28), 1f)
            t.background = shape(cyan)
            t.setOnClickListener { days = n; loadHistory() }
        }
        bars = UsageChart(this)
        history.addView(bars, LinearLayout.LayoutParams(-1, dp(170)))
        historyText = label(history, "", 13f, gray)

        val appCard = box(page)
        title(appCard, R.drawable.ic_usage, "مصرف امروز برنامه‌ها", cyan)
        apps = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        appCard.addView(apps)

        val ipCard = box(page, green)
        title(ipCard, R.drawable.ic_globe, "IP من", green)
        ip = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ipCard.addView(ip)
        button(ipCard, "تازه‌سازی IP", cyan) { loadIp() }

        label(page, "ساخته شده توسط Ali Mtmd", 13f, gray).setPadding(0, dp(12), 0, 0)
        setContentView(scroll)

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        if (Store.prefs(this).getBoolean("service", true)) startForegroundService(Intent(this, SpeedService::class.java))
        loadIp()
    }

    override fun onResume() {
        super.onResume()
        meter = Meter()
        seconds = 0
        handler.post(tick)
        loadApps()
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    private fun rate(b: Long) = ltr(if (b >= 1048576) String.format(Locale.US, "%.2f MB/s", b / 1048576.0)
        else "${b / 1024} KB/s")

    private fun update() {
        val s = meter.read()
        gauge.setSpeed(s[0] / 1048576f)
        down.text = rate(s[0])
        up.text = rate(s[1])
        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        // the SIM used for mobile data; no permission needed
        var tm = getSystemService(TelephonyManager::class.java)
        val sim = android.telephony.SubscriptionManager.getDefaultDataSubscriptionId()
        if (sim >= 0) tm = tm.createForSubscriptionId(sim)
        val type = when {
            caps == null -> "قطع"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
            else -> "دیتای موبایل"
        }
        val vpn = if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) " • VPN" else ""
        val clock = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val dbm = if (Build.VERSION.SDK_INT >= 29) tm.signalStrength?.cellSignalStrengths?.firstOrNull()?.dbm else null
        val level = when {
            dbm != null && dbm > -140 && dbm < 0 ->
                if (dbm >= -85) 5 else if (dbm >= -95) 4 else if (dbm >= -105) 3 else if (dbm >= -115) 2 else 1
            Build.VERSION.SDK_INT >= 28 -> (tm.signalStrength?.level ?: 0).let { if (it == 0) 0 else it + 1 }
            else -> -1
        }
        signal.level = level.coerceAtLeast(0)
        operatorText.text = ltr(tm.networkOperatorName.ifBlank { "بدون سیم‌کارت" })
        val strength = if (level < 0) "" else " • آنتن ${ltr("$level/5")}"
        status.text = "$type$vpn$strength • ${ltr(clock)}"
        linkText.text = if (caps != null) "● متصل" else "○ قطع"
        histDown.add(s[0] / 1048576f); histUp.add(s[1] / 1048576f)
        if (histDown.size > 30) { histDown.removeAt(0); histUp.removeAt(0) }
        sparkDown.data = histDown.toList(); sparkUp.data = histUp.toList()
        sparkDown.invalidate(); sparkUp.invalidate()

        if (seconds++ % 5 == 0) loadHistory()
        showPackage()
    }

    private fun loadHistory() {
        val count = days
        Thread {
            val data = (count - 1 downTo 0).map { back ->
                val start = dayStart(back)
                val end = if (back == 0) System.currentTimeMillis() else dayStart(back - 1)
                Store.day(this, dayKey(start))
            }
            runOnUiThread {
                if (count != days) return@runOnUiThread
                val d = data.last()
                val values = longArrayOf(d[0] + d[2], d[1] + d[3])
                val most = maxOf(values[0], values[1], 1L)
                today.forEachIndexed { i, (text, progress) ->
                    text.text = ltr(size(values[i]))
                    progress.progress = (values[i] * 100 / most).toInt()
                }
                split.text = "امروز  •  دیتا: ${ltr(size(d[0] + d[1]))}   وای‌فای: ${ltr(size(d[2] + d[3]))}"
                val format = android.icu.text.SimpleDateFormat("M/d", android.icu.util.ULocale("en_US@calendar=persian"))
                bars.show(data.map { it.sum() }, List(data.size) { format.format(Date(dayStart(data.size - 1 - it))) })
                val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                val prefs = Store.prefs(this)
                chart.show(List(hour + 1) { prefs.getLong("u$it", 0L) }, List(hour + 1) { "$it" })
                historyText.text = "دیتا: ${ltr(size(data.sumOf { it[0] + it[1] }))}\n" +
                    "وای‌فای: ${ltr(size(data.sumOf { it[2] + it[3] }))}"
            }
        }.start()
    }

    private fun showPackage() {
        val p = Store.prefs(this)
        val total = p.getLong("pkgTotal", 0L)
        val left = (total - p.getLong("pkgUsed", 0L)).coerceAtLeast(0L)
        val time = p.getLong("pkgEnd", 0L) - System.currentTimeMillis()
        val rest = if (total > 0 && time > 0) (time + 86399999L) / 86400000L else 0L
        val percent = if (total > 0) (left * 100 / total).toInt() else 0
        pkgRing.show(percent, if (total > 0) "$percent٪" else "—", if (percent > 25) green else red)
        pkgText.text = if (total <= 0) "هنوز بسته‌ای\nثبت نشده است" else if (rest == 0L) "مهلت بسته\nتمام شده است"
            else "باقی‌مانده\n${ltr(size(left))}\nاز ${ltr(size(total))}"
        pkgDays.text = if (rest > 0) "$rest" else "—"
        pkgDaily.text = if (rest > 0) ltr(size(left / rest)) else "—"
    }

    private fun newPackage() {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val volume = EditText(this).apply { hint = "حجم باقی‌مانده (گیگابایت)"; inputType = 8194 }
        val rest = EditText(this).apply { hint = "چند روز مانده؟"; inputType = 2 }
        val wifi = CheckBox(this).apply { text = "وای‌فای هم از بسته کم شود (مودم سیم‌کارتی)" }
        form.addView(volume)
        form.addView(rest)
        form.addView(wifi)
        AlertDialog.Builder(this).setTitle("بسته جدید").setView(form)
            .setPositiveButton("ثبت") { _, _ ->
                val gb = volume.text.toString().toDoubleOrNull()
                val n = rest.text.toString().toLongOrNull()
                if (gb == null || n == null || gb <= 0 || n <= 0) {
                    Toast.makeText(this, "عدد درست وارد کنید", Toast.LENGTH_SHORT).show()
                } else {
                    Store.prefs(this).edit().putLong("pkgTotal", (gb * 1073741824).toLong())
                        .putLong("pkgUsed", 0L).putBoolean("pkgWifi", wifi.isChecked)
                        .putLong("pkgEnd", System.currentTimeMillis() + n * 86400000L).apply()
                }
            }.setNegativeButton("لغو", null).show()
    }

    @Suppress("DEPRECATION")
    private fun loadApps() {
        apps.removeAllViews()
        val allowed = Store.hasAccess(this)
        (apps.parent as View).visibility = if (allowed) View.VISIBLE else View.GONE
        if (!allowed) return
        Thread {
            val manager = getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            val totals = HashMap<Int, Long>()
            for (net in intArrayOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
                runCatching {
                    val stats = manager.querySummary(net, null, dayStart(0), System.currentTimeMillis())
                    val b = NetworkStats.Bucket()
                    while (stats.hasNextBucket()) {
                        stats.getNextBucket(b)
                        totals[b.uid] = (totals[b.uid] ?: 0L) + b.rxBytes + b.txBytes
                    }
                    stats.close()
                }
            }
            val top = totals.entries.sortedByDescending { it.value }.take(6).map { it.key to it.value }
            runOnUiThread {
                apps.removeAllViews()
                val colors = intArrayOf(Color.MAGENTA, cyan, red, green, orange, cyan)
                val most = top.firstOrNull()?.second?.coerceAtLeast(1L) ?: 1L
                top.forEachIndexed { i, (uid, bytes) ->
                    val pm = packageManager
                    val info = pm.getPackagesForUid(uid)?.firstOrNull()
                        ?.let { runCatching { pm.getApplicationInfo(it, 0) }.getOrNull() }
                    val line = row(apps)
                    val image = ImageView(this)
                    image.setImageDrawable(info?.let { pm.getApplicationIcon(it) } ?: getDrawable(R.drawable.ic_usage))
                    line.addView(image, dp(28), dp(28))
                    val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    line.addView(column, LinearLayout.LayoutParams(0, -2, 1f))
                    val name = info?.let { pm.getApplicationLabel(it).toString() } ?: "سیستم / سایر"
                    label(column, "$name  •  ${ltr(size(bytes))}", 13f)
                    bar(column, colors[i]).progress = (bytes * 100 / most).toInt()
                }
            }
        }.start()
    }

    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection()
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) NetPulse")
        return JSONObject(c.getInputStream().bufferedReader().use { it.readText() })
    }

    /** tries several free services and returns one common shape */
    private fun findIp(): JSONObject {
        var failure: Exception? = null
        for (url in listOf("https://ipwho.is/", "https://ipapi.co/json/",
            "https://api.ip.sb/geoip", "https://api.ipify.org/?format=json")) {
            try {
                val j = get(url)
                check(j.optBoolean("success", true) && j.optString("ip").isNotBlank())
                if (j.has("country_name")) j.put("country", j.optString("country_name"))
                if (!j.has("connection")) {
                    val isp = j.optString("isp").ifBlank { j.optString("org") }
                    j.put("connection", JSONObject().put("isp", isp.ifBlank { "نامشخص" }))
                }
                return j
            } catch (e: Exception) {
                failure = e
            }
        }
        throw failure ?: IllegalStateException()
    }

    private fun loadIp() {
        ip.removeAllViews()
        label(ip, "در حال دریافت…", 14f, gray)
        Thread {
            try {
                val j = findIp()
                val address = j.getString("ip")
                val code = j.optString("country_code").lowercase(Locale.US)
                val flag = listOf("https://flagcdn.com/w160/$code.png",
                    "https://flagsapi.com/${code.uppercase(Locale.US)}/flat/64.png")
                    .asSequence().mapNotNull { link ->
                        runCatching {
                            val c = URL(link).openConnection()
                            c.connectTimeout = 5000
                            c.readTimeout = 5000
                            c.getInputStream().use { BitmapFactory.decodeStream(it) }
                        }.getOrNull()
                    }.firstOrNull()
                val risk = runCatching {
                    get("https://proxycheck.io/v2/$address?vpn=1&risk=1").getJSONObject(address).optInt("risk", -1)
                }.getOrDefault(-1)
                runOnUiThread { showIp(j, address, flag, risk) }
            } catch (e: Exception) {
                runOnUiThread {
                    ip.removeAllViews()
                    label(ip, "دریافت IP ناموفق بود. اینترنت را بررسی و دوباره تلاش کنید.\n" + e.javaClass.simpleName, 14f, red)
                }
            }
        }.start()
    }

    private fun showIp(j: JSONObject, address: String, flag: Bitmap?, risk: Int) {
        ip.removeAllViews()
        val cm = getSystemService(ConnectivityManager::class.java)
        val vpn = cm.getNetworkCapabilities(cm.activeNetwork)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val hero = box(ip, if (vpn) green else cyan)
        if (flag != null) {
            val image = ImageView(this)
            image.setImageBitmap(flag)
            image.adjustViewBounds = true
            image.background = shape(cyan, 14)
            image.clipToOutline = true
            hero.addView(image, LinearLayout.LayoutParams(dp(110), dp(70)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            image.scaleType = ImageView.ScaleType.CENTER_CROP
        }
        // offline fallback when no flag image could be downloaded
        val code = j.optString("country_code").uppercase(Locale.US)
        if (flag == null && code.length == 2 && code.all { it in 'A'..'Z' }) {
            val emoji = code.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
            label(hero, emoji, 48f)
        }
        label(hero, j.optString("country", "نامشخص"), 24f).typeface = Typeface.DEFAULT_BOLD
        label(hero, j.optString("city", "نامشخص"), 14f, gray)
        label(hero, ltr(address), 21f, cyan).typeface = Typeface.MONOSPACE
        label(hero, if (vpn) "● VPN فعال است" else "○ بدون VPN", 13f, if (vpn) green else orange)
        val line = row(ip)
        val score = if (risk < 0) -1 else (100 - risk).coerceIn(0, 100)
        val color = if (score < 0) gray else if (score >= 67) green else if (score >= 34) orange else red
        val clean = box(line, color, 1f)
        label(clean, "تمیزی IP (تخمینی)", 12f, gray)
        val ring = RingView(this)
        ring.show(score.coerceAtLeast(0), if (score < 0) "—" else "$score٪", color)
        clean.addView(ring, LinearLayout.LayoutParams(-1, dp(100)))
        label(clean, if (score < 0) "نامشخص" else if (score >= 67) "تمیز" else if (score >= 34) "مشکوک" else "کثیف", 15f, color)
        val company = box(line, cyan, 1f)
        company.gravity = Gravity.CENTER
        icon(company, R.drawable.ic_globe, cyan, 48)
        label(company, "اپراتور / ISP", 12f, gray)
        label(company, ltr(j.optJSONObject("connection")?.optString("isp") ?: "—"), 14f)
    }

    private fun settings() {
        val names = arrayOf("سقف عقربه: ۱۰", "سقف عقربه: ۵۰", "سقف عقربه: ۱۰۰",
            "هشدار مصرف: خاموش", "هشدار مصرف: ۵۰۰ مگابایت", "هشدار مصرف: ۱ گیگابایت",
            "نمایش سرعت در اعلان: روشن / خاموش")
        AlertDialog.Builder(this).setTitle("تنظیمات").setItems(names) { _, i ->
            val p = Store.prefs(this)
            val e = p.edit()
            if (i < 3) {
                val max = intArrayOf(10, 50, 100)[i]
                gauge.max = max.toFloat()
                e.putInt("max", max)
            } else if (i < 6) {
                e.putLong("limit", longArrayOf(0L, 500L shl 20, 1L shl 30)[i - 3]).remove("warned")
            } else {
                val on = !p.getBoolean("service", true)
                val intent = Intent(this, SpeedService::class.java)
                if (on) startForegroundService(intent) else stopService(intent)
                e.putBoolean("service", on)
            }
            e.apply()
        }.show()
    }
}

class BarsView(context: Context) : View(context) {
    var data: List<LongArray> = emptyList()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        if (data.isEmpty()) return
        val top = data.maxOf { maxOf(it[0] + it[1], it[2] + it[3]) }.coerceAtLeast(1L).toFloat()
        val w = width.toFloat() / data.size
        data.forEachIndexed { i, d ->
            for (k in 0..1) {
                p.color = Color.parseColor(if (k == 0) "#A855F7" else "#38BDF8")
                val h = ((d[k * 2] + d[k * 2 + 1]) / top * (height - 8)).coerceAtLeast(3f)
                val x = i * w + w * (0.08f + k * 0.44f)
                canvas.drawRoundRect(x, height - h, x + w * 0.4f, height.toFloat(), 6f, 6f, p)
            }
        }
    }
}


class SparkView(context: Context, private val color: Int) : View(context) {
    var data: List<Float> = emptyList()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        if (data.size < 2) return
        val max = data.max().coerceAtLeast(0.01f); val path = Path()
        data.forEachIndexed { i, v ->
            val x = width * i / (data.size - 1).toFloat(); val y = height - 6 - (v / max) * (height - 14)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            p.style = Paint.Style.FILL; p.color = color; c.drawCircle(x, y, 3.5f, p)
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = color
        p.setShadowLayer(8f, 0f, 0f, color); c.drawPath(path, p); p.clearShadowLayer()
    }
}
class DonutView(context: Context) : View(context) {
    var percent = 0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val r = minOf(width, height) * 0.38f; val box = RectF(width/2f-r, height/2f-r, width/2f+r, height/2f+r)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = r * 0.28f
        p.color = Color.parseColor("#1E1B4B"); c.drawArc(box, 0f, 360f, false, p)
        p.shader = SweepGradient(width/2f, height/2f, intArrayOf(Color.parseColor("#38BDF8"), Color.parseColor("#D946EF")), null)
        p.setShadowLayer(14f, 0f, 0f, Color.parseColor("#A855F7"))
        c.drawArc(box, -90f, percent * 3.6f, false, p); p.shader = null; p.clearShadowLayer()
        p.style = Paint.Style.FILL; p.color = Color.WHITE; p.textAlign = Paint.Align.CENTER; p.textSize = r * 0.55f
        p.typeface = Typeface.DEFAULT_BOLD; c.drawText("$percent٪", width/2f, height/2f + r*0.2f, p)
    }
}
class HourlyChartView(context: Context) : View(context) {
    var data: List<Float> = emptyList()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 1f; p.color = Color.parseColor("#334155")
        for (i in 0..4) { val y = height * i / 4f; c.drawLine(0f, y, width.toFloat(), y, p) }
        if (data.size < 2) return
        val max = data.max().coerceAtLeast(0.01f); val line = Path(); val area = Path()
        data.forEachIndexed { i, v ->
            val x = width * i / (data.size - 1).toFloat(); val y = height - 18 - (v / max) * (height - 36)
            if (i == 0) { line.moveTo(x, y); area.moveTo(x, height.toFloat()); area.lineTo(x, y) }
            else { line.lineTo(x, y); area.lineTo(x, y) }
            p.style = Paint.Style.FILL; p.color = Color.WHITE; c.drawCircle(x, y, 3f, p)
        }
        area.lineTo(width.toFloat(), height.toFloat()); area.close()
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, Color.parseColor("#5538BDF8"), Color.parseColor("#55D946EF"), Shader.TileMode.CLAMP)
        c.drawPath(area, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = 3.5f
        p.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, Color.parseColor("#38BDF8"), Color.parseColor("#D946EF"), Shader.TileMode.CLAMP)
        p.setShadowLayer(10f, 0f, 0f, Color.parseColor("#A855F7")); c.drawPath(line, p)
        p.shader = null; p.clearShadowLayer()
        p.style = Paint.Style.FILL; p.color = Color.parseColor("#94A3B8"); p.textSize = 22f
        c.drawText("00        04        08        12        16        20        23", 8f, height - 2f, p)
    }
}


class SignalView(context: Context) : View(context) {
    var level = 0
        set(v) { if (field != v) { field = v; invalidate() } }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val w = width / 5f
        for (i in 0..4) {
            val top = height * (0.76f - i * 0.19f)
            p.shader = if (i < level) LinearGradient(0f, top, 0f, height.toFloat(),
                Color.parseColor("#38BDF8"), Color.parseColor("#D946EF"), Shader.TileMode.CLAMP) else null
            p.color = Color.parseColor(if (i < level) "#FFFFFF" else "#332B5C")
            canvas.drawRoundRect(i * w + w * 0.16f, top, (i + 1) * w - w * 0.16f, height.toFloat(), w * 0.3f, w * 0.3f, p)
        }
    }
}

class RingView(context: Context) : View(context) {
    private var percent = 0
    private var text = "—"
    private var tone = Color.GREEN
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun show(value: Int, label: String, color: Int) {
        percent = value; text = label; tone = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val r = minOf(width, height) * 0.4f
        val cx = width / 2f
        val cy = height / 2f
        val box = RectF(cx - r, cy - r, cx + r, cy + r)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = r * 0.2f
        p.color = Color.parseColor("#251D52")
        canvas.drawOval(box, p)
        p.color = tone
        canvas.drawArc(box, -90f, percent * 3.6f, false, p)
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        p.textAlign = Paint.Align.CENTER
        p.textSize = r * 0.48f
        canvas.drawText(text, cx, cy + p.textSize / 3, p)
    }
}

class UsageChart(context: Context) : View(context) {
    private var data = listOf<Long>()
    private var names = listOf<String>()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun show(values: List<Long>, labels: List<String>) {
        data = values; names = labels
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (data.isEmpty()) return
        val dp = resources.displayMetrics.density
        val top = 22 * dp
        val bottom = height - 18 * dp
        val side = 14 * dp
        val most = data.maxOf { it }.coerceAtLeast(1L)
        // round grid values: 1, 2, 2.5 or 5 times a power of ten
        val giga = most >= (1L shl 30)
        val unit = if (giga) 1073741824.0 else 1048576.0
        val raw = most / unit / 4
        val power = Math.pow(10.0, kotlin.math.floor(kotlin.math.log10(raw)))
        val nice = power * listOf(1.0, 2.0, 2.5, 5.0, 10.0).first { it * power >= raw }
        val lines = kotlin.math.ceil(most / unit / nice).toInt().coerceAtLeast(1)
        val ceiling = lines * nice * unit
        val left = 50 * dp
        val step = (width - left - side) / maxOf(data.size - 1, 1)
        fun x(i: Int) = left + i * step
        fun y(i: Int) = bottom - (bottom - top) * (data[i] / ceiling).toFloat()
        p.shader = null
        p.style = Paint.Style.FILL
        p.textSize = 10 * dp
        p.color = Color.parseColor("#33FFFFFF")
        for (k in 0..lines) {
            val h = bottom - (bottom - top) * k / lines
            p.color = Color.parseColor("#33FFFFFF")
            canvas.drawRect(left, h, width.toFloat(), h + 1, p)
            p.color = Color.parseColor("#8FA9BF")
            p.textAlign = Paint.Align.RIGHT
            val value = java.math.BigDecimal(String.format(Locale.US, "%.3f", k * nice)).stripTrailingZeros().toPlainString()
            canvas.drawText(value, left - 8 * dp, h + 4 * dp, p)
        }
        p.color = Color.parseColor("#8FA9BF")
        p.textAlign = Paint.Align.LEFT
        canvas.drawText(if (giga) "GB" else "MB", 4 * dp, 11 * dp, p)
        p.textAlign = Paint.Align.CENTER
        val every = maxOf(1, (data.size + 5) / 6)
        for (i in data.indices step every) canvas.drawText(names[i], x(i), height - 4 * dp, p)
        val line = Path()
        line.moveTo(x(0), y(0))
        for (i in 1 until data.size) {
            val mid = (x(i - 1) + x(i)) / 2
            line.cubicTo(mid, y(i - 1), mid, y(i), x(i), y(i))
        }
        val area = Path(line)
        area.lineTo(x(data.size - 1), bottom)
        area.lineTo(x(0), bottom)
        area.close()
        p.shader = LinearGradient(0f, top, 0f, bottom, Color.parseColor("#99D946EF"),
            Color.parseColor("#0038BDF8"), Shader.TileMode.CLAMP)
        canvas.drawPath(area, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f * dp
        p.shader = LinearGradient(0f, 0f, width.toFloat(), 0f, Color.parseColor("#38BDF8"),
            Color.parseColor("#D946EF"), Shader.TileMode.CLAMP)
        canvas.drawPath(line, p)
        p.shader = null
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        for (i in data.indices) if (data[i] > 0) canvas.drawCircle(x(i), y(i), 2.5f * dp, p)
    }
}
