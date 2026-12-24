package com.lbj.railwaywarning

import android.app.Activity
import android.app.PendingIntent
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.os.Build
import android.Manifest
import android.content.pm.PackageManager
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import java.net.InetSocketAddress
import java.net.Socket
import java.io.IOException
import android.app.AlertDialog
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.hardware.usb.UsbManager
import android.text.InputType
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.*
import android.speech.tts.TextToSpeech
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import android.webkit.WebView
import android.webkit.WebViewClient

class MainActivity : Activity() {
    private val bg = Color.rgb(7, 15, 27)
    private val panel = Color.rgb(17, 30, 47)
    private val panel2 = Color.rgb(23, 40, 61)
    private val blue = Color.rgb(55, 155, 255)
    private val muted = Color.rgb(157, 174, 194)
    private lateinit var body: LinearLayout
    private lateinit var nav: LinearLayout
    private lateinit var status: TextView
    private var currentPage = 0
    private var wifiIp = ""
    private var wifiPort = "8080"
    private var wifiConnected = false
    private var usbConnected = false
    private var selectedUsb = ""
    private var selectedBaud = "115200"
    private var tcpSocket: Socket? = null
    private var usbPort: UsbSerialPort? = null
    private var usbConnection: UsbDeviceConnection? = null
    private var receiveSummary = "尚未收到数据"
    private val receiveBuffer = StringBuilder()
    private val decoder = LbjStreamDecoder()
    private var latestAlert: LbjDecodedRecord? = null
    private var notificationEnabled = false
    private var speechEnabled = false
    private val speechFields = linkedSetOf("车次", "运行方向", "线路", "速度")
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null
    private val historyRecords = mutableListOf<LbjDecodedRecord>()
    private var filterDirection = "全部"
    private var filterLine = ""
    private var filterLoco = ""
    private var filterType = ""
    private var mapSource = "OpenRailwayMap"
    private var mapWebView: WebView? = null
    private var warningMapWebView: WebView? = null
    private var userLocation: Location? = null
    private var locationListener: LocationListener? = null
    private var permissionReceiverRegistered = false
    private val usbPermissionAction = "com.lbj.railwaywarning.USB_PERMISSION"
    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != usbPermissionAction) return
            @Suppress("DEPRECATION")
            val device = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
            val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            if (granted && device != null) openUsbDevice(device)
            else Toast.makeText(this@MainActivity, "未获得 USB 设备授权", Toast.LENGTH_LONG).show()
        }
    }
    private val pages = listOf("预警", "历史", "地图", "连接", "设置")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(10))
        }
        val brand = TextView(this).apply {
            text = "LBJ  铁路预警器"; textSize = 19f; setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }
        status = TextView(this).apply {
            text = "-- dBm   ▰ --%"; textSize = 12f; setTextColor(muted); gravity = Gravity.RIGHT
        }
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(status)
        root.addView(header)
        val line = View(this).apply { setBackgroundColor(Color.rgb(35, 55, 78)) }
        root.addView(line, LinearLayout.LayoutParams(-1, dp(1)))
        val scroller = ScrollView(this).apply { isFillViewport = true; isVerticalScrollBarEnabled = false }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(12), dp(15), dp(18))
        }
        scroller.addView(body)
        root.addView(scroller, LinearLayout.LayoutParams(-1, 0, 1f))
        nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(5), dp(6), dp(5), dp(8))
            setBackgroundColor(Color.rgb(11, 22, 36))
        }
        pages.forEachIndexed { i, name ->
            val item = TextView(this).apply {
                text = name; gravity = Gravity.CENTER; textSize = 13f
                setPadding(dp(2), dp(10), dp(2), dp(10))
                setOnClickListener { showPage(i) }
            }
            nav.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(nav)
        setContentView(root)
        val usbFilter = IntentFilter(usbPermissionAction)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbPermissionReceiver, usbFilter, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(usbPermissionReceiver, usbFilter)
        permissionReceiverRegistered = true
        val prefs = getSharedPreferences("lbj_settings", MODE_PRIVATE)
        notificationEnabled = prefs.getBoolean("notification_enabled", false)
        speechEnabled = prefs.getBoolean("speech_enabled", false)
        speechFields.clear()
        speechFields.addAll(prefs.getStringSet("speech_fields", setOf("车次", "运行方向", "线路", "速度")) ?: emptySet())
        notificationEnabled = prefs.getBoolean("notification_enabled", false)
        speechEnabled = prefs.getBoolean("speech_enabled", false)
        speechFields.clear()
        speechFields.addAll(prefs.getStringSet("speech_fields", setOf("车次", "运行方向", "线路", "速度")) ?: emptySet())
        mapSource = prefs.getString("map_source", "OpenRailwayMap") ?: "OpenRailwayMap"
        loadHistory()
        tts = TextToSpeech(this) { code -> runOnUiThread {
            ttsReady = code == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.language = Locale.CHINA
                pendingSpeech?.let { if (speechEnabled) tts?.speak(it, TextToSpeech.QUEUE_FLUSH, null, "lbj_alert") }
                pendingSpeech = null
            }
        } }
        showPage(0)
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        mapWebView?.destroy()
        mapWebView = null
        warningMapWebView?.destroy()
        warningMapWebView = null
        stopUserLocationUpdates()

        stopTcp()
        stopUsb()
        if (permissionReceiverRegistered) unregisterReceiver(usbPermissionReceiver)
        super.onDestroy()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun text(parent: LinearLayout, value: String, size: Float = 14f,
                     color: Int = Color.WHITE, bold: Boolean = false, pad: Int = 8) {
        parent.addView(TextView(this).apply {
            text = value; textSize = size; setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(dp(pad), dp(6), dp(pad), dp(6))
        })
    }

    private fun heading(value: String) {
        text(body, value, 19f, Color.WHITE, true, 2)
    }

    private fun card(title: String, content: LinearLayout.() -> Unit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7), dp(7), dp(7), dp(8))
            setBackgroundColor(panel)
        }
        text(box, title, 14f, blue, true, 8)
        box.content()
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.bottomMargin = dp(11)
        body.addView(box, lp)
    }

    private fun dataBox(label: String, value: String, valueSize: Float = 15f): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(5), dp(8), dp(7))
            background = GradientDrawable().apply {
                setColor(panel2)
                setStroke(dp(1), Color.rgb(54, 79, 108))
                cornerRadius = dp(7).toFloat()
            }
        }
        text(box, label, 11f, muted, false, 2)
        text(box, value, valueSize, if (label == "当前速度") blue else Color.WHITE, true, 2)
        return box
    }

    private fun pairRow(parent: LinearLayout, leftLabel: String, leftValue: String,
                        rightLabel: String, rightValue: String) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = dataBox(leftLabel, leftValue)
        val right = dataBox(rightLabel, rightValue)
        row.addView(left, LinearLayout.LayoutParams(0, -2, 1f).apply {
            rightMargin = dp(5); bottomMargin = dp(7)
        })
        row.addView(right, LinearLayout.LayoutParams(0, -2, 1f).apply {
            leftMargin = dp(5); bottomMargin = dp(7)
        })
        parent.addView(row)
    }

    private fun showPage(index: Int) {
        currentPage = index
        body.animate().cancel()
        body.alpha = 0.72f
        body.translationY = dp(7).toFloat()
        body.removeAllViews()
        when (index) {
            0 -> warningPage()
            1 -> historyPage()
            2 -> mapPage()
            3 -> connectionPage()
            else -> settingsPage()
        }
        body.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(220)
            .setInterpolator(DecelerateInterpolator())
            .start()
        for (i in 0 until nav.childCount) {
            val item = nav.getChildAt(i) as TextView
            item.animate().cancel()
            item.setTextColor(if (i == index) blue else muted)
            item.setTypeface(null, if (i == index) Typeface.BOLD else Typeface.NORMAL)
            if (i == index) {
                item.scaleX = 0.96f
                item.scaleY = 0.96f
                item.animate().scaleX(1f).scaleY(1f).setDuration(160)
                    .setInterpolator(DecelerateInterpolator()).start()
            }
        }
    }

    private fun warningPage() {
        heading("实时预警")
        card("列车运行信息") {
            pairRow(this, "运行方向", latestAlert?.direction.ifNullDash(), "线路信息", latestAlert?.line.ifNullDash())
            pairRow(this, "公里标", latestAlert?.mileage.ifNullDash(), "当前速度", latestAlert?.speed?.let { "$it km/h" }.ifNullDash())
            val train = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(7), dp(8), dp(7))
                background = GradientDrawable().apply {
                    setColor(panel2)
                    setStroke(dp(1), Color.rgb(54, 79, 108))
                    cornerRadius = dp(7).toFloat()
                }
            }
            train.addView(TextView(context).apply {
                text = latestAlert?.trainNumber.ifNullDash(); textSize = 25f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
            })
            train.addView(TextView(context).apply {
                text = "   车次类型：${latestAlert?.trainType.ifNullDash()}"; textSize = 12f; setTextColor(muted)
            })
            addView(train, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
        }
        card("机车信息") {
            pairRow(this, "本务机车", latestAlert?.leadingLocomotive.ifNullDash(), "机车注册号", latestAlert?.locomotiveRegNumber.ifNullDash())
        }
        card("实时地图") {
            val web = WebView(context)
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String?) {
                    if (url?.startsWith("file:///android_asset/map.html") == true) {
                        val layer = if (mapSource == "OpenRailwayMap") "rail" else "osm"
                        view.evaluateJavascript("setMapSource('$layer');", null)
                        val lat = validLatitude(); val lon = validLongitude()
                        if (lat != null && lon != null) view.evaluateJavascript("setTrainPosition($lat,$lon);", null)
                    }
                }
            }
            warningMapWebView = web
            addView(web, LinearLayout.LayoutParams(-1, dp(220)))
            loadRealtimeMap(web)
            val coords = TextView(context).apply {
                text = "纬度：${validLatitude()?.toString() ?: "--"}    经度：${validLongitude()?.toString() ?: "--"}"
                textSize = 12f; setTextColor(muted); setPadding(dp(4), dp(5), dp(4), 0)
            }
            addView(coords)
        }
        text(body, if (latestAlert == null) "等待 ESP32 设备数据" else "最近解析：${latestAlert?.receiveTime}", 12f, muted, false, 3)
    }

    private fun historyPage() {
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(this).apply {
            text = "历史记录"; textSize = 19f; setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val clearButton = Button(this).apply {
            text = "清空"; textSize = 11f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(7), 0, dp(7), 0)
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("清空历史记录")
                    .setMessage("确定删除全部历史记录吗？删除后无法恢复。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("删除") { _, _ ->
                        historyRecords.clear()
                        getSharedPreferences("lbj_history", MODE_PRIVATE).edit().putString("records", "[]").apply()
                        showPage(1)
                        Toast.makeText(this@MainActivity, "历史记录已清空", Toast.LENGTH_SHORT).show()
                    }.show()
            }
        }
        val exportButton = Button(this).apply {
            text = "导出"; textSize = 12f; minWidth = 0
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener {
                Toast.makeText(this@MainActivity, "暂无可导出的历史记录", Toast.LENGTH_SHORT).show()
            }
        }
        val filterButton = Button(this).apply {
            text = "筛选"; textSize = 12f; minWidth = 0
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener { showHistoryFilters() }
        }
        actions.addView(clearButton)
        actions.addView(exportButton, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) })
        actions.addView(filterButton, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) })
        top.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(actions)
        body.addView(top, LinearLayout.LayoutParams(-1, -2))
        if (historyRecords.isEmpty()) {
            text(body, "暂无历史记录", 15f, Color.WHITE, true, 3)
            text(body, "设备接收到预警数据后，将自动保存到这里。", 12f, muted, false, 3)
        } else historyRecords.asReversed().filter { r ->
            (filterDirection == "全部" || r.direction.contains(filterDirection)) && r.line.contains(filterLine, true) && r.leadingLocomotive.contains(filterLoco, true) && r.trainType.contains(filterType, true)
        }.also { if (it.isEmpty()) text(body, "没有符合筛选条件的记录", 14f, muted) }.forEach { record ->
            historyItem(record)
        }
    }

    private fun showHistoryFilters() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        text(content, "运行方向", 12f, muted, false, 3)
        val direction = Spinner(this)
        direction.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf("全部", "上行", "下行"))
        direction.setSelection(listOf("全部", "上行", "下行").indexOf(filterDirection).coerceAtLeast(0))
        content.addView(direction, LinearLayout.LayoutParams(-1, dp(44)))
        val lineName = historySearchInput("输入线路名称搜索")
        val locomotive = historySearchInput("输入本务机车搜索")
        val trainType = historySearchInput("输入车次类型搜索")
        lineName.setText(filterLine); locomotive.setText(filterLoco); trainType.setText(filterType)
        addHistorySearchField(content, "线路名称", lineName)
        addHistorySearchField(content, "本务机车", locomotive)
        addHistorySearchField(content, "车次类型", trainType)
        AlertDialog.Builder(this)
            .setTitle("历史记录筛选")
            .setView(content)
            .setNegativeButton("取消", null)
            .setNeutralButton("重置") { _, _ ->
                filterDirection = "全部"; filterLine = ""; filterLoco = ""; filterType = ""; showPage(1)
            }
            .setPositiveButton("应用") { _, _ ->
                filterDirection = direction.selectedItem.toString(); filterLine = lineName.text.toString().trim(); filterLoco = locomotive.text.toString().trim(); filterType = trainType.text.toString().trim(); showPage(1)
            }
            .show()
    }

    private fun historySearchInput(hintText: String): EditText {
        return EditText(this).apply {
            hint = hintText
            setHintTextColor(muted)
            setTextColor(Color.WHITE)
            textSize = 14f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setBackgroundColor(panel2)
        }
    }

    private fun addHistorySearchField(parent: LinearLayout, label: String, field: EditText) {
        text(parent, label, 12f, muted, false, 3)
        parent.addView(field, LinearLayout.LayoutParams(-1, dp(44)).apply {
            bottomMargin = dp(8)
        })
    }

    private fun spinnerRow(parent: LinearLayout, label: String, choices: List<String>) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        text(row, label, 12f, muted, false, 5)
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, choices)
        row.addView(spinner, LinearLayout.LayoutParams(0, dp(42), 1f))
        parent.addView(row)
    }

    private fun historyItem(record: LbjDecodedRecord) {
        val direction = record.direction.ifNullDash(); val train = record.trainNumber.ifNullDash(); val km = record.mileage.ifNullDash(); val time = record.receiveTime
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(9), dp(8), dp(9), dp(8))
            setBackgroundColor(panel)
        }
        val summary = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val main = TextView(this).apply {
            text = "$direction   $train"; textSize = 16f; setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }
        val marker = TextView(this).apply { text = km; textSize = 13f; setTextColor(blue) }
        summary.addView(main, LinearLayout.LayoutParams(0, -2, 1f))
        summary.addView(marker)
        box.addView(summary)
        text(box, time + "     ▾ 点击展开详情", 11f, muted, false, 2)
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            setPadding(dp(4), dp(8), dp(4), dp(2))
        }
        text(details, "运行方向：$direction    线路：${record.line.ifNullDash()}", 13f)
        text(details, "公里标：$km    速度：${record.speed.ifNullDash()} km/h", 13f)
        text(details, "车次：$train    类型：${record.trainType.ifNullDash()}", 13f)
        text(details, "本务机车：${record.leadingLocomotive.ifNullDash()}    注册号：${record.locomotiveRegNumber.ifNullDash()}", 13f)
        text(details, "纬度：${record.latitude.ifNullDash()}    经度：${record.longitude.ifNullDash()}", 13f)
        text(details, "信号：${record.signalStrength.ifNullDash()}    电量：${record.batteryVoltage.ifNullDash()}", 13f)
        text(details, "记录时间：$time", 13f)
        box.addView(details)
        box.setOnClickListener {
            if (details.visibility == View.VISIBLE) {
                details.animate().cancel()
                details.animate().alpha(0f).translationY(-dp(5).toFloat()).setDuration(130)
                    .setInterpolator(DecelerateInterpolator())
                    .withEndAction {
                        details.visibility = View.GONE
                        details.alpha = 1f
                        details.translationY = 0f
                    }.start()
            } else {
                details.visibility = View.VISIBLE
                details.alpha = 0f
                details.translationY = -dp(5).toFloat()
                details.animate().alpha(1f).translationY(0f).setDuration(190)
                    .setInterpolator(DecelerateInterpolator()).start()
            }
        }
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.bottomMargin = dp(9)
        body.addView(box, lp)
    }

    private fun mapPage() {
        heading("地图")
        card("地图来源") {
            val choices = listOf("OpenRailwayMap", "OpenStreetMap", "小破球铁路干线地图")
            val spinner = Spinner(context)
            spinner.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, choices)
            spinner.setSelection(choices.indexOf(mapSource).coerceAtLeast(0))
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) {}
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val next = choices[position]
                    if (next != mapSource) { mapSource = next; getSharedPreferences("lbj_settings", MODE_PRIVATE).edit().putString("map_source", mapSource).apply(); loadSelectedMap() }
                }
            }
            addView(spinner, LinearLayout.LayoutParams(-1, dp(44)))
        }
        card("设备实时位置") {
            val web = WebView(context)
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.webViewClient = WebViewClient()
            mapWebView = web
            addView(web, LinearLayout.LayoutParams(-1, dp(300)))
            addView(Button(context).apply {
                text = "居中车辆"
                setOnClickListener { val lat = validLatitude(); val lon = validLongitude(); if (lat != null && lon != null) web.evaluateJavascript("setTrainPosition($lat,$lon);", null) else Toast.makeText(this@MainActivity, "暂无有效车辆坐标", Toast.LENGTH_SHORT).show() }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
            text(this, "设备纬度：" + (validLatitude()?.toString() ?: "--") + "    经度：" + (validLongitude()?.toString() ?: "--"), 13f, Color.WHITE)
        }
        loadSelectedMap()
    }

    private fun validLatitude(): Double? = latestAlert?.latitude?.toDoubleOrNull()?.takeIf { it >= -90.0 && it <= 90.0 }
    private fun validLongitude(): Double? = latestAlert?.longitude?.toDoubleOrNull()?.takeIf { it >= -180.0 && it <= 180.0 }

    private fun loadSelectedMap() {
        val web = mapWebView ?: return
        if (mapSource == "小破球铁路干线地图") {
            web.loadUrl("https://journey.china-emu.cn/RailRoads/Mainlines/")
            return
        }
        loadRealtimeMap(web)
    }

    private fun loadRealtimeMap(web: WebView) {
        web.loadUrl("file:///android_asset/map.html")
        web.postDelayed({
            val layer = if (mapSource == "OpenRailwayMap") "rail" else "osm"
            web.evaluateJavascript("setMapSource('" + layer + "');", null)
            val lat = validLatitude(); val lon = validLongitude()
            if (lat != null && lon != null) web.evaluateJavascript("setTrainPosition(" + lat + "," + lon + ");", null)
            
        }, 1200)
    }

    private fun requestUserLocation() {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 3102)
            return
        }
        try {
            val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val providers = manager.getProviders(true)
            val last = providers.mapNotNull { provider ->
                try { manager.getLastKnownLocation(provider) } catch (_: SecurityException) { null }
            }.maxByOrNull { it.time }
            if (last != null) updateUserLocation(last)
            stopUserLocationUpdates()
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) { updateUserLocation(location) }
            }
            locationListener = listener
            providers.forEach { provider ->
                try { manager.requestLocationUpdates(provider, 3000L, 5f, listener, mainLooper) } catch (_: Exception) {}
            }
            if (last == null) Toast.makeText(this, "正在获取手机定位…", Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, "没有定位权限，请在系统设置中允许定位", Toast.LENGTH_LONG).show()
        }
    }

    private fun updateUserLocation(location: Location) {
        userLocation = location
        val script = "setUserPosition(" + location.latitude + "," + location.longitude + ");"
        mapWebView?.evaluateJavascript(script, null)
        warningMapWebView?.evaluateJavascript(script, null)
    }

    private fun stopUserLocationUpdates() {
        val listener = locationListener ?: return
        try { (getSystemService(Context.LOCATION_SERVICE) as LocationManager).removeUpdates(listener) } catch (_: Exception) {}
        locationListener = null
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 3101) {
            val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
            if (!granted) {
                notificationEnabled = false
                getSharedPreferences("lbj_settings", MODE_PRIVATE).edit().putBoolean("notification_enabled", false).apply()
                Toast.makeText(this, "通知权限未授予，请在系统设置中开启", Toast.LENGTH_LONG).show()
            }
            if (currentPage == 4) showPage(4)
        }
        if (requestCode == 3102 && grantResults.any { it == PackageManager.PERMISSION_GRANTED }) requestUserLocation()
        else if (requestCode == 3102) Toast.makeText(this, "未授予定位权限", Toast.LENGTH_SHORT).show()
    }

    private fun loadHistory() {
        val raw = getSharedPreferences("lbj_history", MODE_PRIVATE).getString("records", "[]") ?: "[]"
        val array = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            historyRecords.add(LbjDecodedRecord(receiveTime=o.optString("time"), direction=o.optString("direction"), trainNumber=o.optString("train"), trainType=o.optString("type"), leadingLocomotive=o.optString("loco"), locomotiveRegNumber=o.optString("reg"), speed=o.optString("speed"), line=o.optString("line"), mileage=o.optString("mileage"), latitude=o.optString("lat"), longitude=o.optString("lon"), signalStrength=o.optString("signal"), batteryVoltage=o.optString("battery"), rawBlock=o.optString("raw")))
        }
    }

    private fun saveHistory(record: LbjDecodedRecord) {
        historyRecords.add(record)
        while (historyRecords.size > 500) historyRecords.removeAt(0)
        val array = JSONArray()
        historyRecords.forEach { r -> array.put(JSONObject().put("time",r.receiveTime).put("direction",r.direction).put("train",r.trainNumber).put("type",r.trainType).put("loco",r.leadingLocomotive).put("reg",r.locomotiveRegNumber).put("speed",r.speed).put("line",r.line).put("mileage",r.mileage).put("lat",r.latitude).put("lon",r.longitude).put("signal",r.signalStrength).put("battery",r.batteryVoltage).put("raw",r.rawBlock)) }
        getSharedPreferences("lbj_history", MODE_PRIVATE).edit().putString("records", array.toString()).apply()
    }

    private fun connectionPage() {
        heading("连接")
        card("USB 串口") {
            text(this, "通过 USB OTG 连接 ESP32 设备", 13f, muted)
            text(this, "连接状态：" + if (usbConnected) "已连接" else "未连接", 13f, Color.WHITE)
            addView(Button(context).apply { text = "打开 USB 串口配置"; setOnClickListener { showUsbDialog() } })
            if (usbConnected) addView(Button(context).apply { text = "断开 USB"; setOnClickListener { stopUsb(); showPage(3) } })
        }
        card("Wi-Fi 网络") {
            text(this, "通过 Wi-Fi 局域网 TCP 连接 ESP32", 13f, muted)
            text(this, "目标地址：${if (wifiIp.isBlank()) "未设置" else wifiIp + ":" + wifiPort}", 13f, Color.WHITE)
            text(this, "连接状态：" + if (wifiConnected) "已连接" else "未连接", 13f, Color.WHITE)
            addView(Button(context).apply { text = "打开 Wi-Fi 配置"; setOnClickListener { showWifiDialog() } })
            if (wifiConnected) addView(Button(context).apply { text = "断开 Wi-Fi"; setOnClickListener { stopTcp(); showPage(3) } })
        }
        card("接收状态") {
            text(this, receiveSummary, 13f, Color.WHITE)
            text(this, receiveBuffer.toString().ifBlank { "暂无接收数据" }, 12f, muted)
        }
    }

    private fun showWifiDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val ip = EditText(this).apply {
            hint = "例如：192.168.4.1"
            setText(wifiIp)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val port = EditText(this).apply {
            hint = "例如：8080"
            setText(wifiPort)
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        layout.addView(TextView(this).apply { text = "ESP32 IP 地址"; setTextColor(Color.WHITE); textSize = 13f })
        layout.addView(ip)
        layout.addView(TextView(this).apply { text = "端口"; setTextColor(Color.WHITE); textSize = 13f })
        layout.addView(port)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Wi-Fi 网络连接")
            .setView(layout)
            .setNegativeButton("取消", null)
            .setNeutralButton(if (wifiConnected) "断开连接" else "断开", null)
            .setPositiveButton(if (wifiConnected) "保存配置" else "连接", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                stopTcp()
                dialog.dismiss()
                showPage(3)
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val address = ip.text.toString().trim()
                val p = port.text.toString().trim().toIntOrNull()
                if (address.isBlank() || p == null || p !in 1..65535) {
                    Toast.makeText(this, "请输入有效的 IP 地址和 1-65535 端口", Toast.LENGTH_LONG).show()
                } else {
                    wifiIp = address
                    wifiPort = p.toString()
                    dialog.dismiss()
                    startTcp(address, p)
                }
            }
        }
        dialog.show()
    }

    private fun showUsbDialog() {
        val manager = getSystemService(Context.USB_SERVICE) as UsbManager
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(manager)
        val devices = drivers.map { it.device }
        val names = if (devices.isEmpty()) listOf("未检测到受支持的 USB 串口") else
            devices.map { "USB 设备：VID ${it.vendorId} / PID ${it.productId}" }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        layout.addView(TextView(this).apply { text = "选择 USB 设备"; setTextColor(Color.WHITE); textSize = 13f })
        val deviceSpinner = Spinner(this)
        deviceSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        layout.addView(deviceSpinner)
        layout.addView(TextView(this).apply { text = "波特率"; setTextColor(Color.WHITE); textSize = 13f })
        val baudSpinner = Spinner(this)
        val baudRates = listOf("9600", "19200", "38400", "57600", "115200", "230400", "460800", "921600")
        baudSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, baudRates)
        baudSpinner.setSelection(baudRates.indexOf(selectedBaud).coerceAtLeast(0))
        layout.addView(baudSpinner)
        val dialog = AlertDialog.Builder(this)
            .setTitle("USB 串口连接")
            .setView(layout)
            .setNegativeButton("取消", null)
            .setNeutralButton(if (usbConnected) "断开连接" else "关闭", null)
            .setPositiveButton(if (usbConnected) "保存配置" else "连接", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                stopUsb()
                dialog.dismiss()
                showPage(3)
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                selectedBaud = baudSpinner.selectedItem.toString()
                selectedUsb = if (devices.isNotEmpty()) names[deviceSpinner.selectedItemPosition] else ""
                if (devices.isEmpty()) {
                    Toast.makeText(this, "请先通过 OTG 连接 USB 串口设备", Toast.LENGTH_LONG).show()
                } else {
                    val device = devices[deviceSpinner.selectedItemPosition.coerceIn(0, devices.lastIndex)]
                    dialog.dismiss()
                    requestUsbPermission(device)
                }
            }
        }
        dialog.show()
    }

    private fun startTcp(host: String, port: Int) {
        stopTcp()
        decoder.reset()
        receiveSummary = "正在连接 $host:$port"
        showPage(3)
        Thread {
            try {
                val socket = Socket()
                socket.connect(InetSocketAddress(host, port), 6000)
                socket.tcpNoDelay = true
                tcpSocket = socket
                wifiConnected = true
                runOnUiThread { receiveSummary = "TCP 已连接，等待 ESP32 数据"; if (currentPage == 3) showPage(3) }
                val input = socket.getInputStream()
                val bytes = ByteArray(2048)
                while (!socket.isClosed) {
                    val count = input.read(bytes)
                    if (count < 0) break
                    if (count > 0) appendReceivedBytes(bytes.copyOf(count))
                }
                throw IOException("设备已关闭连接")
            } catch (e: Exception) {
                wifiConnected = false
                runOnUiThread { receiveSummary = "Wi-Fi 连接失败/已断开：${e.message ?: "未知错误"}"; if (currentPage == 3) showPage(3) }
            } finally {
                try { tcpSocket?.close() } catch (_: Exception) {}
                tcpSocket = null
                wifiConnected = false
            }
        }.start()
    }

    private fun stopTcp() {
        try { tcpSocket?.close() } catch (_: Exception) {}
        tcpSocket = null
        wifiConnected = false
        receiveBuffer.clear()
        receiveSummary = "未连接"
    }

    private fun requestUsbPermission(device: UsbDevice) {
        val manager = getSystemService(Context.USB_SERVICE) as UsbManager
        if (manager.hasPermission(device)) { openUsbDevice(device); return }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val permissionIntent = PendingIntent.getBroadcast(this, 0, Intent(usbPermissionAction).setPackage(packageName), flags)
        manager.requestPermission(device, permissionIntent)
    }

    private fun openUsbDevice(device: UsbDevice) {
        try {
            decoder.reset()
            val manager = getSystemService(Context.USB_SERVICE) as UsbManager
            val driver = UsbSerialProber.getDefaultProber().probeDevice(device) ?: throw IOException("未找到 USB 串口驱动")
            val connection = manager.openDevice(device) ?: throw IOException("无法打开 USB 设备")
            val port = driver.ports.firstOrNull() ?: throw IOException("没有可用串口")
            port.open(connection)
            port.setParameters(selectedBaud.toInt(), 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            usbConnection = connection
            usbPort = port
            usbConnected = true
            receiveSummary = "USB 串口已连接，等待 ESP32 数据"
            showPage(3)
            Thread {
                val buffer = ByteArray(2048)
                try {
                    while (usbConnected && usbPort === port) {
                        val count = port.read(buffer, 1000)
                        if (count > 0) appendReceivedBytes(buffer.copyOf(count))
                    }
                } catch (e: Exception) {
                    runOnUiThread { usbConnected = false; receiveSummary = "USB 接收异常：${e.message ?: "设备断开"}"; if (currentPage == 3) showPage(3) }
                }
            }.start()
        } catch (e: Exception) { Toast.makeText(this, "USB 连接失败：${e.message}", Toast.LENGTH_LONG).show() }
    }

    private fun stopUsb() {
        usbConnected = false
        try { usbPort?.close() } catch (_: Exception) {}
        try { usbConnection?.close() } catch (_: Exception) {}
        usbPort = null
        usbConnection = null
        receiveBuffer.clear()
        receiveSummary = "未连接"
    }

    private fun appendReceivedBytes(bytes: ByteArray) {
        val decodedRecords = decoder.feedBytes(bytes)
        val displayText = bytes.toString(Charsets.UTF_8)
        runOnUiThread {
            receiveBuffer.append(displayText)
            if (receiveBuffer.length > 2500) receiveBuffer.delete(0, receiveBuffer.length - 2500)
            receiveSummary = if (decodedRecords.isNotEmpty()) {
                "成功解析 ${decodedRecords.size} 条 LBJ 预警记录"
            } else {
                "正在接收数据 · ${receiveBuffer.length} 字符"
            }
            if (decodedRecords.isNotEmpty()) {
                decodedRecords.forEach { record -> saveHistory(record); postWarningNotification(record); if (speechEnabled) { val msg = alertText(record); if (ttsReady) tts?.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "lbj_alert") else pendingSpeech = msg } }
                latestAlert = decodedRecords.last()
                status.text = "${latestAlert?.signalStrength.ifNullDash()} dBm   ▰ ${latestAlert?.batteryVoltage.ifNullDash()}"
                if (currentPage == 0 || currentPage == 1) showPage(currentPage)
                val lat = validLatitude(); val lon = validLongitude()
                if (lat != null && lon != null) {
                    val script = "setTrainPosition(" + lat + "," + lon + ");"
                    mapWebView?.evaluateJavascript(script, null)
                    warningMapWebView?.evaluateJavascript(script, null)
                }
            }
            if (currentPage == 3) showPage(3)
        }
    }

    private fun String?.ifNullDash(): String = this?.takeIf { it.isNotBlank() } ?: "--"

    private fun settingsPage() {
        heading("设置")
        card("地图来源") {
            val choices = listOf("OpenRailwayMap", "OpenStreetMap", "小破球铁路干线地图")
            val spinner = Spinner(context)
            spinner.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, choices)
            spinner.setSelection(choices.indexOf(mapSource).coerceAtLeast(0))
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: AdapterView<*>?) {}
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { mapSource = choices[position]; getSharedPreferences("lbj_settings", MODE_PRIVATE).edit().putString("map_source", mapSource).apply() }
            }
            addView(spinner, LinearLayout.LayoutParams(-1, dp(44)))
        }
        card("预警提醒") {
            val notifySwitch = Switch(context).apply { text = "通知栏提醒"; setTextColor(Color.WHITE); isChecked = notificationEnabled }
            notifySwitch.setOnCheckedChangeListener { _, checked ->
                notificationEnabled = checked
                getSharedPreferences("lbj_settings", MODE_PRIVATE).edit().putBoolean("notification_enabled", checked).apply()
                if (checked && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3101)
            }
            addView(notifySwitch)
            val speechSwitch = Switch(context).apply { text = "声音播报"; setTextColor(Color.WHITE); isChecked = speechEnabled }
            speechSwitch.setOnCheckedChangeListener { _, checked -> speechEnabled = checked; getSharedPreferences("lbj_settings", MODE_PRIVATE).edit().putBoolean("speech_enabled", checked).apply() }
            addView(speechSwitch)
            addView(Button(context).apply { text = "选择语音播报内容"; setOnClickListener { showSpeechFieldsDialog() } })
            text(this, "通知和声音播报独立控制，可分别开启或关闭。", 12f, muted)
        }
        card("应用信息") { text(this, "LBJ 铁路预警器", 14f, Color.WHITE); text(this, "个人使用版本 · UI 更新构建", 12f, muted) }
    }
    private fun showSpeechFieldsDialog() {
        val options = arrayOf("车次", "运行方向", "线路", "速度", "公里标", "本务机车", "机车注册号")
        val checked = BooleanArray(options.size) { speechFields.contains(options[it]) }
        AlertDialog.Builder(this).setTitle("选择语音播报内容")
            .setMultiChoiceItems(options, checked) { _, which, value -> if (value) speechFields.add(options[which]) else speechFields.remove(options[which]) }
            .setNegativeButton("取消", null)
            .setPositiveButton("保存") { _, _ -> getSharedPreferences("lbj_settings", MODE_PRIVATE).edit().putStringSet("speech_fields", speechFields.toSet()).apply(); Toast.makeText(this, "播报内容已保存", Toast.LENGTH_SHORT).show() }
            .show()
    }

    private fun alertText(record: LbjDecodedRecord): String {
        val parts = mutableListOf<String>()
        if (speechFields.contains("车次")) parts.add("车次 " + record.trainNumber.ifBlank { "未知" })
        if (speechFields.contains("运行方向")) parts.add(record.direction.ifBlank { "方向未知" })
        if (speechFields.contains("线路")) parts.add("线路 " + record.line.ifBlank { "未知" })
        if (speechFields.contains("速度")) parts.add("速度 " + record.speed.ifBlank { "未知" } + " 公里每小时")
        if (speechFields.contains("公里标")) parts.add("公里标 " + record.mileage.ifBlank { "未知" })
        if (speechFields.contains("本务机车")) parts.add("本务机车 " + record.leadingLocomotive.ifBlank { "未知" })
        if (speechFields.contains("机车注册号")) parts.add("机车注册号 " + record.locomotiveRegNumber.ifBlank { "未知" })
        return parts.joinToString("，").ifBlank { "收到新的铁路预警信息" }
    }

    private fun postWarningNotification(record: LbjDecodedRecord) {
        if (!notificationEnabled) return
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "lbj_warning"
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(channelId, "铁路预警提醒", NotificationManager.IMPORTANCE_HIGH))
        val content = alertText(record)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        builder.setSmallIcon(android.R.drawable.ic_dialog_alert).setContentTitle("LBJ 铁路预警").setContentText(content).setStyle(Notification.BigTextStyle().bigText(content)).setAutoCancel(true)
        manager.notify(3102, builder.build())
    }
}
