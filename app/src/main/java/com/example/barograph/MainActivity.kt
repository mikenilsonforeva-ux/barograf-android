package com.example.barograph

import android.app.*
import android.os.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.net.Uri
import android.view.*
import android.widget.*
import org.json.*
import java.net.*
import java.io.File
import java.util.concurrent.Executors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

data class Sample(val ts: Long, val pressure: Float, val temp: Float?, val humidity: Float?)

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private var base = "http://192.168.1.79"
    private var current = JSONObject()
    private var forecast = JSONObject()
    private var status = JSONObject()
    private var settings = JSONObject()
    private var samples = listOf<Sample>()
    private var selectedHours = 3.0
    private var page = "Обзор"
    private lateinit var body: LinearLayout
    private lateinit var connection: TextView
    private var poll: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        base = getSharedPreferences("barograph", 0).getString("base", base) ?: base
        val root = LinearLayout(this).apply { orientation = 1; setBackgroundColor(0xFF101820.toInt()) }
        root.addView(TextView(this).apply {
            text = "БАРОГРАФ"; textSize = 22f; setTextColor(0xFFEAF2F5.toInt())
            setPadding(20, 20, 16, 8); letterSpacing = .12f
        })
        connection = TextView(this).apply { textSize = 12f; setTextColor(0xFF8FA3AD.toInt()); setPadding(20, 0, 20, 12) }
        root.addView(connection)
        body = LinearLayout(this).apply { orientation = 1 }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val nav = LinearLayout(this).apply { setBackgroundColor(0xFF172630.toInt()) }
        listOf("Обзор", "История", "Прогноз", "Устройство", "Настройки").forEach { p ->
            nav.addView(Button(this).apply {
                text = p; textSize = 10f; isAllCaps = false
                setTextColor(0xFFEAF2F5.toInt()); setBackgroundColor(0xFF172630.toInt())
                setOnClickListener { page = p; render() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(nav)
        setContentView(root)
        refreshAll()
        startPolling()
        render()
    }

    private fun card(title: String, value: String, sub: String = "") {
        val box = LinearLayout(this).apply {
            orientation = 1; setPadding(16, 14, 16, 14); setBackgroundColor(0xFF1B2A35.toInt())
        }
        box.addView(TextView(this).apply { text = title.uppercase(); textSize = 11f; setTextColor(0xFF9FB2BC.toInt()) })
        box.addView(TextView(this).apply { text = value; textSize = 27f; setTextColor(0xFFEAF2F5.toInt()); setPadding(0, 5, 0, 2) })
        if (sub.isNotBlank()) box.addView(TextView(this).apply { text = sub; textSize = 13f; setTextColor(0xFF55C7B5.toInt()) })
        body.addView(box, LinearLayout.LayoutParams(-1, -2).apply { setMargins(14, 6, 14, 6) })
    }

    private fun heading(s: String) {
        body.addView(TextView(this).apply { text = s; textSize = 17f; setTextColor(0xFFEAF2F5.toInt()); setPadding(18, 14, 18, 6) })
    }

    private fun button(s: String, action: () -> Unit) {
        body.addView(Button(this).apply { text = s; isAllCaps = false; setOnClickListener { action() } },
            LinearLayout.LayoutParams(-1, -2).apply { setMargins(14, 3, 14, 3) })
    }

    private fun render() {
        body.removeAllViews()
        when (page) {
            "Обзор" -> dashboard()
            "История" -> {
                heading("Период")
                val labels = listOf("30 минут", "3 часа", "6 часов", "12 часов", "24 часа", "72 часа")
                val hours = listOf(.5, 3.0, 6.0, 12.0, 24.0, 72.0)
                val spinner = Spinner(this)
                spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, labels)
                spinner.setSelection(hours.indexOf(selectedHours).coerceAtLeast(0))
                spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                    override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, pos: Int, id: Long) {
                        if (selectedHours != hours[pos]) { selectedHours = hours[pos]; loadHistory() }
                    }
                }
                body.addView(spinner, LinearLayout.LayoutParams(-1, -2).apply { setMargins(16, 0, 16, 8) })
                body.addView(PressureChart(this, samples), LinearLayout.LayoutParams(-1, 280))
                card("Точек на графике", samples.size.toString())
                button("Произвольный период (Unix UTC)") { rangeDialog() }
                button("Экспорт CSV из памяти (72 ч)") { export("/api/export.csv") }
                button("Полный CSV с SD-карты") { export("/api/export/full.csv") }
                button("Обновить историю") { loadHistory() }
            }
            "Прогноз" -> {
                card("Прогноз", forecast.optString("summary", "Пока недостаточно истории"))
                card("Тренд", forecast.optString("trend_label", "—"),
                    forecast.optString("level", ""))
                val rate = forecast.optDouble("rate_mmhg_h", Double.NaN)
                card("Скорость изменения", if (rate.isNaN()) "—" else "%+.2f мм рт. ст./ч".format(rate))
                card("Изменение за 3 часа", forecast.optDouble("change_3h_mmhg", Double.NaN).let { if (it.isNaN()) "—" else "%+.2f мм рт. ст.".format(it) })
                card("Вероятность ухудшения", "${forecast.optInt("probability_worse", 0)} %")
                card("Вероятность улучшения", "${forecast.optInt("probability_better", 0)} %")
                card("Подробности", forecast.optString("details", "—"))
                button("Обновить прогноз") { api("/api/forecast") { forecast = it; render() } }
            }
            "Устройство" -> {
                card("Подключение", status.optString("wifi_state", "—"), status.optString("ip", ""))
                card("Wi-Fi", status.optString("ssid", "—"), "RSSI: ${status.optInt("rssi", 0)} dBm")
                card("Датчик", status.optString("sensor", "—"), status.optString("sensor_state", ""))
                card("Хранилище", status.optString("storage", "—"), "SD: " + if (status.optBoolean("sd")) "подключена" else "нет")
                card("История", "${status.optInt("history_records")} записей", "Вместимость: ${status.optInt("history_capacity")}")
                card("Время", status.optString("datetime", "—"), "Источник: ${status.optString("time_source", "—")}")
                card("Работа ESP32", "${status.optLong("uptime")} сек.", "Свободная память: ${status.optLong("free_heap")} байт")
                card("Прошивка", status.optString("fw_version", "—"), "mDNS: ${status.optString("mdns", "—")}")
                button("Обновить статус") { api("/api/status") { status = it; render() } }
                button("Установить время телефона") {
                    val epoch = System.currentTimeMillis() / 1000
                    api("/api/time", "POST", "epoch=$epoch") { toast("Ответ: " + it.optString("source")) }
                }
            }
            "Настройки" -> settingsPage()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int = 18): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    private fun dashboard() {
        val p = current.optDouble("pressure", Double.NaN)
        val t = current.optDouble("temperature", Double.NaN)
        val h = current.optDouble("humidity", Double.NaN)
        val rate = current.optDouble("trend_mmhg_h", Double.NaN)
        val pressureText = if (p.isNaN()) "— — —" else "%.2f".format(p)
        val state = current.optString("state", "ОЖИДАНИЕ ДАННЫХ")
        val stamp = current.optLong("timestamp", 0L)
        val updated = if (stamp > 0) SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(stamp * 1000)) else "нет данных"

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(18))
            background = rounded(0xFF1B303B.toInt(), 22)
        }
        hero.addView(TextView(this).apply {
            text = "АТМОСФЕРНОЕ ДАВЛЕНИЕ"
            textSize = 11f; letterSpacing = .13f
            setTextColor(0xFF9FB8C2.toInt())
        })
        hero.addView(TextView(this).apply {
            text = pressureText
            textSize = 48f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFFF2F7F8.toInt())
            setPadding(0, dp(8), 0, 0)
        })
        hero.addView(TextView(this).apply {
            text = if (p.isNaN()) "мм рт. ст." else "мм рт. ст.   •   $state"
            textSize = 13f; setTextColor(0xFF55C7B5.toInt())
        })
        hero.addView(TextView(this).apply {
            text = "Последнее обновление: $updated"
            textSize = 11f; setTextColor(0xFF8FA3AD.toInt())
            setPadding(0, dp(12), 0, 0)
        })
        body.addView(hero, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(14), dp(10), dp(14), dp(10))
        })

        val metrics = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun metric(title: String, value: String, unit: String): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(14), dp(10), dp(14))
                background = rounded(0xFF1B2A35.toInt(), 18)
                addView(TextView(this@MainActivity).apply {
                    text = title.uppercase(); textSize = 10f
                    setTextColor(0xFF8FA3AD.toInt())
                })
                addView(TextView(this@MainActivity).apply {
                    text = value; textSize = 25f; setTypeface(typeface, Typeface.BOLD)
                    setTextColor(0xFFEAF2F5.toInt())
                    setPadding(0, dp(7), 0, 0)
                })
                addView(TextView(this@MainActivity).apply {
                    text = unit; textSize = 11f; setTextColor(0xFF55C7B5.toInt())
                })
            }
        }
        metrics.addView(metric("Температура", if (t.isNaN()) "—" else "%.1f".format(t), "°C"),
            LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(14), 0, dp(5), dp(6)) })
        metrics.addView(metric("Влажность", if (h.isNaN()) "—" else "%.1f".format(h), "%"),
            LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(5), 0, dp(14), dp(6)) })
        body.addView(metrics)

        val trend = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(13), dp(16), dp(13))
            background = rounded(0xFF1B2A35.toInt(), 16)
        }
        val direction = when {
            rate.isNaN() -> "—"
            rate > 0.03 -> "↗"
            rate < -0.03 -> "↘"
            else -> "→"
        }
        trend.addView(TextView(this).apply {
            text = direction; textSize = 28f
            setTextColor(0xFF55C7B5.toInt())
            setPadding(0, 0, dp(12), 0)
        })
        val trendText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        trendText.addView(TextView(this).apply {
            text = "ТРЕНД ДАВЛЕНИЯ"; textSize = 10f
            setTextColor(0xFF8FA3AD.toInt())
        })
        trendText.addView(TextView(this).apply {
            text = if (rate.isNaN()) "Недостаточно данных" else "%+.2f мм рт. ст. / ч".format(rate)
            textSize = 15f; setTextColor(0xFFEAF2F5.toInt())
            setPadding(0, dp(3), 0, 0)
        })
        trend.addView(trendText)
        body.addView(trend, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(14), dp(5), dp(14), dp(12))
        })

        val chartPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(8))
            background = rounded(0xFF1B2A35.toInt(), 18)
        }
        chartPanel.addView(TextView(this).apply {
            text = "ИСТОРИЯ ДАВЛЕНИЯ"; textSize = 11f; letterSpacing = .08f
            setTextColor(0xFF9FB2BC.toInt())
        })
        chartPanel.addView(PressureChart(this, samples), LinearLayout.LayoutParams(-1, dp(190)))
        body.addView(chartPanel, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(14), dp(2), dp(14), dp(10))
        })
        button("Измерить сейчас") { api("/api/measure?store=1", "POST") { refreshAll() } }
        button("Обновить данные") { refreshAll() }
        button("Открыть веб-интерфейс ESP32") { openWeb() }
    }

    private fun settingsPage() {
        val ip = EditText(this).apply { setSingleLine(); setText(base); hint = "http://192.168.1.79" }
        heading("Адрес ESP32")
        body.addView(ip, LinearLayout.LayoutParams(-1, -2).apply { setMargins(16, 0, 16, 8) })
        button("Сохранить адрес") {
            base = ip.text.toString().trim().trimEnd('/')
            if (!base.startsWith("http://") && !base.startsWith("https://")) base = "http://$base"
            getSharedPreferences("barograph", 0).edit().putString("base", base).apply()
            refreshAll()
        }
        button("Загрузить настройки ESP32") { api("/api/settings") { settings = it; render() } }
        card("Текущая сеть", settings.optString("ssid", "—"),
            "Пароль задан: " + if (settings.optBoolean("wifi_password_set")) "да" else "нет")
        card("Интервал измерений", "${settings.optInt("measure_interval_s")} с")
        card("Интервал записи", "${settings.optInt("record_interval_s")} с")
        button("Изменить Wi-Fi") { wifiDialog() }
        button("Изменить интервалы") { intervalsDialog() }
        button("Сканировать Wi-Fi сети") {
            api("/api/wifi/scan?start=1") { toast("Сканирование запущено"); handler.postDelayed({ scanResults() }, 2500) }
        }
        button("Показать найденные сети") { scanResults() }
    }

    private fun wifiDialog() {
        val box = LinearLayout(this).apply { orientation = 1; setPadding(20, 4, 20, 0) }
        val ssid = EditText(this).apply { hint = "Имя Wi-Fi (SSID)" }
        val pass = EditText(this).apply { hint = "Пароль (8–63 символа)"; inputType = 129 }
        box.addView(ssid); box.addView(pass)
        AlertDialog.Builder(this).setTitle("Настройки Wi-Fi ESP32").setView(box)
            .setNegativeButton("Отмена", null).setPositiveButton("Сохранить") { _, _ ->
                api("/api/settings", "POST", "ssid=${enc(ssid.text.toString())}&password=${enc(pass.text.toString())}") { settings = it; toast("Настройки отправлены; ESP32 переподключается") }
            }.show()
    }

    private fun intervalsDialog() {
        val box = LinearLayout(this).apply { orientation = 1; setPadding(20, 4, 20, 0) }
        val measure = EditText(this).apply { hint = "measure_interval_s (5–3600)"; inputType = 2 }
        val record = EditText(this).apply { hint = "record_interval_s (60–3600)"; inputType = 2 }
        box.addView(measure); box.addView(record)
        AlertDialog.Builder(this).setTitle("Интервалы, секунды").setView(box)
            .setNegativeButton("Отмена", null).setPositiveButton("Сохранить") { _, _ ->
                val m = measure.text.toString().toIntOrNull()
                val r = record.text.toString().toIntOrNull()
                if (m == null && r == null) { toast("Введите хотя бы один интервал"); return@setPositiveButton }
                val fields = mutableListOf<String>()
                if (m != null) fields.add("measure_interval_s=$m")
                if (r != null) fields.add("record_interval_s=$r")
                api("/api/settings", "POST", fields.joinToString("&")) { settings = it; toast("Настройки сохранены"); render() }
            }.show()
    }

    private fun scanResults() {
        api("/api/wifi/scan") { json ->
            val arr = json.optJSONArray("networks") ?: JSONArray()
            if (json.optString("status") == "scanning") { toast("Сканирование ещё выполняется"); return@api }
            if (arr.length() == 0) { toast("Сети не найдены"); return@api }
            val names = (0 until arr.length()).map { i ->
                val n = arr.getJSONObject(i)
                "${n.optString("ssid")}  •  ${n.optInt("rssi")} dBm  •  ${n.optString("security")}"
            }
            AlertDialog.Builder(this).setTitle("Найденные Wi-Fi сети")
                .setItems(names.toTypedArray()) { _, which ->
                    val n = arr.getJSONObject(which)
                    val box = LinearLayout(this).apply { orientation = 1; setPadding(20, 4, 20, 0) }
                    val pass = EditText(this).apply { hint = "Пароль Wi-Fi"; inputType = 129 }
                    box.addView(pass)
                    AlertDialog.Builder(this).setTitle(n.optString("ssid")).setView(box)
                        .setNegativeButton("Отмена", null).setPositiveButton("Подключить") { _, _ ->
                            api("/api/settings", "POST", "ssid=${enc(n.optString("ssid"))}&password=${enc(pass.text.toString())}") { toast("Данные отправлены ESP32") }
                        }.show()
                }.show()
        }
    }

    private fun rangeDialog() {
        val box = LinearLayout(this).apply { orientation = 1; setPadding(20, 4, 20, 0) }
        val from = EditText(this).apply { hint = "От (Unix timestamp, секунды)"; inputType = 2 }
        val to = EditText(this).apply { hint = "До (Unix timestamp, секунды)"; inputType = 2 }
        box.addView(from); box.addView(to)
        AlertDialog.Builder(this).setTitle("История за произвольный период").setView(box)
            .setNegativeButton("Отмена", null).setPositiveButton("Загрузить") { _, _ ->
                val f = from.text.toString().toLongOrNull()
                val t = to.text.toString().toLongOrNull()
                if (f == null && t == null) { toast("Введите хотя бы одну границу"); return@setPositiveButton }
                val q = listOfNotNull(f?.let { "from=$it" }, t?.let { "to=$it" }).joinToString("&")
                api("/api/history?$q&max=1000") { parseHistory(it); page = "История"; render() }
            }.show()
    }

    private fun refreshAll() {
        api("/api/current") { current = it
            api("/api/forecast") { forecast = it
                api("/api/status") { status = it
                    connection.text = "ESP32: ${status.optString("ip", base)}  •  ${status.optString("wifi_state", "доступен")}"
                    loadHistory()
                    if (page == "Обзор" || page == "Прогноз" || page == "Устройство") render()
                }
            }
        }
    }

    private fun loadHistory() {
        api("/api/history?hours=$selectedHours&max=400") { parseHistory(it); if (page == "История" || page == "Обзор") render() }
    }

    private fun parseHistory(json: JSONObject) {
        val arr = json.optJSONArray("data") ?: JSONArray()
        samples = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val p = o.optDouble("pressure", Double.NaN)
            val ts = o.optLong("timestamp", 0)
            if (p.isNaN() || ts <= 0) null else Sample(ts, p.toFloat(),
                o.optDouble("temperature", Double.NaN).takeUnless { it.isNaN() }?.toFloat(),
                o.optDouble("humidity", Double.NaN).takeUnless { it.isNaN() }?.toFloat())
        }
    }

    private fun startPolling() {
        poll = object : Runnable {
            override fun run() {
                api("/api/current") { current = it; if (page == "Обзор") render() }
                handler.postDelayed(this, 10000)
            }
        }
        handler.postDelayed(poll!!, 10000)
    }

    private fun api(path: String, method: String = "GET", data: String? = null, done: (JSONObject) -> Unit = {}) {
        connection.text = "Запрос ESP32…"
        worker.execute {
            try {
                val c = (URL(base + path).openConnection() as HttpURLConnection).apply {
                    requestMethod = method; connectTimeout = 5000; readTimeout = 30000
                    setRequestProperty("Accept", "application/json")
                    if (data != null) {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                        outputStream.use { it.write(data.toByteArray(Charsets.UTF_8)) }
                    }
                }
                val code = c.responseCode
                val stream = if (code in 200..299) c.inputStream else c.errorStream
                val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
                c.disconnect()
                if (code !in 200..299) throw Exception("HTTP $code: $text")
                val json = JSONObject(text)
                handler.post { connection.text = "ESP32 подключён"; done(json) }
            } catch (e: Exception) {
                handler.post { connection.text = "Нет связи: ${e.message}"; if (page == "Обзор") { /* retain last readings */ } }
            }
        }
    }

    private fun export(path: String) {
        worker.execute {
            try {
                val c = URL(base + path).openConnection() as HttpURLConnection
                c.connectTimeout = 7000; c.readTimeout = 120000
                val code = c.responseCode
                val stream = if (code == 200) c.inputStream else c.errorStream
                val data = stream?.bufferedReader()?.use { it.readText() } ?: ""
                c.disconnect()
                if (code != 200) throw Exception("HTTP $code: $data")
                val file = File(cacheDir, "barograph_${System.currentTimeMillis()}.csv")
                file.writeText(data, Charsets.UTF_8)
                handler.post {
                    val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/csv"; putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(intent, "Экспорт CSV"))
                }
            } catch (e: Exception) { handler.post { toast("Экспорт не выполнен: ${e.message}") } }
        }
    }

    private fun openWeb() {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(base))) }
        catch (_: Exception) { toast("Не найден браузер") }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    override fun onDestroy() {
        poll?.let { handler.removeCallbacks(it) }
        worker.shutdownNow()
        super.onDestroy()
    }
}

class PressureChart(context: Context, private val values: List<Sample>) : View(context) {
    private val line = Paint(3).apply { color = 0xFF55C7B5.toInt(); strokeWidth = 4f; style = Paint.Style.STROKE }
    private val grid = Paint(3).apply { color = 0xFF344651.toInt(); strokeWidth = 1f }
    private val label = Paint(3).apply { color = 0xFF9FB2BC.toInt(); textSize = 26f }
    private val areaPaint = Paint(3).apply { color = 0x3355C7B5; style = Paint.Style.FILL }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val l = 72f; val r = width - 18f; val t = 20f; val b = height - 38f
        for (i in 0..4) { val y = t + (b - t) * i / 4f; canvas.drawLine(l, y, r, y, grid) }
        if (values.size < 2) { canvas.drawText("Недостаточно точек истории", l, height / 2f, label); return }
        val minV = values.minOf { it.pressure }; val maxV = values.maxOf { it.pressure }
        val span = max(.05f, maxV - minV)
        val path = Path(); val area = Path()
        values.forEachIndexed { i, p ->
            val x = l + (r - l) * i / (values.size - 1).toFloat()
            val y = b - (p.pressure - minV) / span * (b - t)
            if (i == 0) { path.moveTo(x, y); area.moveTo(x, b); area.lineTo(x, y) }
            else { path.lineTo(x, y); area.lineTo(x, y) }
        }
        area.lineTo(r, b); area.close()
        canvas.drawPath(area, areaPaint); canvas.drawPath(path, line)
        canvas.drawText("%.1f".format(maxV), 4f, t + 8, label)
        canvas.drawText("%.1f".format(minV), 4f, b, label)
        canvas.drawText("${values.size} измерений", l, height - 6f, label)
    }
}
