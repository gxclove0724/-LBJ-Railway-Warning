package com.lbj.railwaywarning

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity : Activity() {
    private val bg = Color.rgb(8, 16, 29)
    private val panel = Color.rgb(18, 31, 49)
    private val blue = Color.rgb(45, 145, 255)
    private lateinit var body: LinearLayout
    private lateinit var nav: LinearLayout
    private val pages = listOf("预警", "历史", "地图", "连接", "设置")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(18, 16, 18, 12)
        }
        val brand = TextView(this).apply { text = "LBJ  铁路预警器"; textSize = 19f; setTextColor(Color.WHITE); setTypeface(null, 1) }
        val status = TextView(this).apply { text = "  未连接  ·  -- dBm  ·  --%"; textSize = 12f; setTextColor(Color.LTGRAY); gravity = Gravity.RIGHT }
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f)); header.addView(status)
        root.addView(header)
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(16, 8, 16, 8) }
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(4, 8, 4, 12) }
        pages.forEachIndexed { i, name ->
            val b = TextView(this).apply {
                text = name; gravity = Gravity.CENTER; textSize = 13f
                setTextColor(if (i == 0) blue else Color.LTGRAY); setPadding(2, 12, 2, 12)
                setOnClickListener { showPage(i) }
            }
            nav.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(nav)
        setContentView(root)
        showPage(0)
    }

    private fun addText(parent: LinearLayout, text: String, size: Float = 15f, color: Int = Color.WHITE, bold: Boolean = false) {
        parent.addView(TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color); if (bold) setTypeface(null, 1)
            setPadding(12, 9, 12, 9)
        })
    }

    private fun card(title: String, lines: List<String>) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(panel); setPadding(6, 6, 6, 6)
        }
        addText(box, title, 16f, blue, true)
        lines.forEach { addText(box, it, 14f, Color.LTGRAY) }
        val lp = LinearLayout.LayoutParams(-1, -2); lp.bottomMargin = 12
        body.addView(box, lp)
    }

    private fun showPage(index: Int) {
        body.removeAllViews()
        when (index) {
            0 -> {
                addText(body, "实时预警", 20f, Color.WHITE, true)
                card("设备状态", listOf("ESP32：未连接", "等待设备数据；当前不显示模拟预警。"))
                card("列车信息", listOf("运行方向：--       线路：--", "车次：--             车次类型：--", "当前速度：-- km/h", "公里标：--", "本务机车：--", "机车注册号：--"))
                card("实时位置", listOf("等待定位数据"))
            }
            1 -> {
                addText(body, "历史记录", 20f, Color.WHITE, true)
                card("筛选记录", listOf("方向 / 车次 / 公里标 / 时间", "当前暂无历史数据"))
            }
            2 -> {
                addText(body, "实时地图", 20f, Color.WHITE, true)
                card("地图定位", listOf("等待 ESP32 定位数据", "经度：--        纬度：--"))
            }
            3 -> {
                addText(body, "设备连接", 20f, Color.WHITE, true)
                card("USB 串口", listOf("通过 USB OTG 连接 ESP32", "串口状态：未连接"))
                card("Wi-Fi 网络", listOf("通过局域网连接 ESP32", "网络状态：未连接"))
                addText(body, "通信协议与真实设备数据解析将在核对原始 LBJ APK 后接入。", 13f, Color.LTGRAY)
            }
            else -> {
                addText(body, "设置", 20f, Color.WHITE, true)
                card("设备管理", listOf("连接状态：未连接", "数据来源：无", "版本：1.0.0"))
                card("说明", listOf("本版本为原生工程初始骨架，尚未实现真实设备通信。"))
            }
        }
        for (i in 0 until nav.childCount) (nav.getChildAt(i) as TextView).setTextColor(if (i == index) blue else Color.LTGRAY)
    }
}
