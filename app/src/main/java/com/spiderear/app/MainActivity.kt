package com.spiderear.app

import android.Manifest
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.*
import android.os.*
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlin.math.*

class MainActivity : AppCompatActivity() {

    private var isRunning = false
    private var isRedTheme = false
    private var audioThread: Thread? = null
    @Volatile private var centerFreq = 1200.0
    @Volatile private var qFactor = 2.0
    @Volatile private var gain = 2.5
    @Volatile private var currentLevel = 0f

    private val sampleRate = 44100
    private val uiHandler = Handler(Looper.getMainLooper())
    private lateinit var rootLayout: LinearLayout
    private lateinit var themeBtn: TextView
    private lateinit var tunerContainer: LinearLayout
    private lateinit var presetsContainer: LinearLayout
    private lateinit var navBar: LinearLayout
    private lateinit var tabTuner: TextView
    private lateinit var tabPresets: TextView
    private lateinit var powerBtn: TextView
    private lateinit var levelBarFill: View
    private lateinit var freqSeek: SeekBar
    private lateinit var qSeek: SeekBar
    private lateinit var gainSeek: SeekBar

    private val cardViews = mutableListOf<LinearLayout>()
    private val secondaryTexts = mutableListOf<TextView>()
    private val accentTexts = mutableListOf<TextView>()
    private val seekBars = mutableListOf<SeekBar>()
    private var lastHapticStep = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.parseColor("#121214")

        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(56, 72, 56, 32)
            gravity = Gravity.CENTER_VERTICAL
        }

        topBar.addView(TextView(this).apply {
            text = "ЛичныйСлух"; textSize = 30f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        })

        themeBtn = TextView(this).apply {
            text = "Красная тема"; textSize = 13f; setTextColor(Color.parseColor("#FF3B30"))
            setPadding(32, 16, 32, 16); background = roundBg(Color.parseColor("#1C1C1E"), 50f)
            setOnClickListener { vibrate(true); toggleTheme() }
        }
        topBar.addView(themeBtn)
        rootLayout.addView(topBar)
        val contentFrame = FrameLayout(this).apply { layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) }
        tunerContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 12, 48, 24) }

        val levelCard = iosCard()
        levelCard.addView(TextView(this).apply {
            text = "АКТИВНОСТЬ ЭФИРА"; textSize = 12f; letterSpacing = 0.08f; setTextColor(Color.parseColor("#8E8E93"))
        }.also { secondaryTexts.add(it) })

        val levelTrack = FrameLayout(this).apply {
            background = roundBg(Color.parseColor("#2C2C2E"), 12f)
            layoutParams = LinearLayout.LayoutParams(-1, 16).apply { topMargin = 20 }
        }
        levelBarFill = View(this).apply { background = roundBg(Color.parseColor("#FF3B30"), 12f); layoutParams = LinearLayout.LayoutParams(0, -1) }
        levelTrack.addView(levelBarFill); levelCard.addView(levelTrack); tunerContainer.addView(levelCard)

        val controlsCard = iosCard()
        freqSeek = addSlider(controlsCard, "Частота фокуса", "1200 Гц", 4800, 1000) { p -> centerFreq = (p + 200).toDouble(); "${centerFreq.toInt()} Гц" }
        addDivider(controlsCard)
        qSeek = addSlider(controlsCard, "Ширина луча (Q)", "2.0", 95, 15) { p -> qFactor = (p + 5) / 10.0; "$qFactor" }
        addDivider(controlsCard)
        gainSeek = addSlider(controlsCard, "Усиление голоса", "2.5x", 90, 15) { p -> gain = (p + 10) / 10.0; "${gain}x" }
        tunerContainer.addView(controlsCard)

        powerBtn = TextView(this).apply {
            text = "Включить прослушку"; textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); setPadding(0, 42, 0, 42)
            background = roundBg(Color.parseColor("#FF3B30"), 36f)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = 24 }
            setOnClickListener {
                vibrate(true)
                if (!isRunning) { if (checkPerm()) { startAudio(); text = "Остановить эфир" } }
                else { stopAudio(); text = "Включить прослушку" }
            }
        }
        tunerContainer.addView(powerBtn)

        tunerContainer.addView(TextView(this).apply {
            text = "Используйте проводные наушники для минимальной задержки"; textSize = 12f
            gravity = Gravity.CENTER; setTextColor(Color.parseColor("#8E8E93")); setPadding(16, 24, 16, 0)
        }.also { secondaryTexts.add(it) })
        contentFrame.addView(tunerContainer)

        presetsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 12, 48, 24); visibility = View.GONE }
        val presets = listOf(
            arrayOf("Голос в шумной толпе", "Чёткое выделение речи", "1450", "25", "30"),
            arrayOf("Тихий шёпот рядом", "Акцент на высокие частоты", "3200", "18", "45"),
            arrayOf("Низкий мужской тембр", "Отсекает звон и визг", "450", "20", "25"),
            arrayOf("Широкий обзор", "Мягкая фильтрация", "1100", "3", "15")
        )
        for (p in presets) {
            val card = iosCard()
            card.addView(TextView(this).apply { text = p[0]; textSize = 17f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) })
            card.addView(TextView(this).apply { text = "${p[1]} • ${p[2].toInt() + 200} Гц"; textSize = 13f; setTextColor(Color.parseColor("#8E8E93")); setPadding(0, 8, 0, 0) }.also { secondaryTexts.add(it) })
            card.setOnClickListener { vibrate(true); freqSeek.progress = p[2].toInt(); qSeek.progress = p[3].toInt(); gainSeek.progress = p[4].toInt(); switchTab(true); Toast.makeText(this, "Пресет «${p[0]}»", Toast.LENGTH_SHORT).show() }
            presetsContainer.addView(card)
        }
        contentFrame.addView(presetsContainer); rootLayout.addView(contentFrame)

        navBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(Color.parseColor("#121214")); setPadding(24, 24, 24, 36) }
        tabTuner = tabBtn("Тюнер", true) { if (tunerContainer.visibility != View.VISIBLE) { vibrate(false); switchTab(true) } }
        tabPresets = tabBtn("Пресеты", false) { if (presetsContainer.visibility != View.VISIBLE) { vibrate(false); switchTab(false) } }
        navBar.addView(tabTuner); navBar.addView(tabPresets); rootLayout.addView(navBar)

        setContentView(rootLayout)
        uiHandler.post(object : Runnable {
            override fun run() {
                val w = (levelBarFill.parent as? View)?.width ?: 0
                if (w > 0) {
                    val target = if (isRunning) (w * currentLevel).toInt().coerceIn(0, w) else 0
                    levelBarFill.layoutParams = levelBarFill.layoutParams.apply { width = (width * 0.6 + target * 0.4).toInt() }
                }
                uiHandler.postDelayed(this, 40)
            }
        })
    }
    private fun iosCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; background = roundBg(Color.parseColor("#1C1C1E"), 38f)
        setPadding(44, 36, 44, 36); layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 28 }
    }.also { cardViews.add(it) }

    private fun addDivider(p: LinearLayout) = p.addView(View(this).apply {
        setBackgroundColor(Color.parseColor("#2C2C2E")); layoutParams = LinearLayout.LayoutParams(-1, 2).apply { topMargin = 28; bottomMargin = 28 }
    })

    private fun addSlider(p: LinearLayout, title: String, initVal: String, maxV: Int, initP: Int, fmt: (Int) -> String): SeekBar {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(TextView(this).apply { text = title; textSize = 15f; setTextColor(Color.WHITE); layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
        val valT = TextView(this).apply { text = initVal; textSize = 15f; setTextColor(Color.parseColor("#FF3B30")); typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }.also { accentTexts.add(it) }
        row.addView(valT); p.addView(row)
        return SeekBar(this).apply {
            max = maxV; progress = initP; progressTintList = ColorStateList.valueOf(Color.parseColor("#FF3B30")); thumbTintList = ColorStateList.valueOf(Color.WHITE); setPadding(0, 24, 0, 8)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, pr: Int, user: Boolean) {
                    valT.text = fmt(pr); val step = pr / (maxV / 25).coerceAtLeast(1)
                    if (user && step != lastHapticStep) { lastHapticStep = step; vibrate(false) }
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }.also { seekBars.add(it); p.addView(it) }
    }

    private fun tabBtn(lbl: String, active: Boolean, click: () -> Unit) = TextView(this).apply {
        text = lbl; textSize = 15f; gravity = Gravity.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        setTextColor(if (active) Color.parseColor("#FF3B30") else Color.parseColor("#8E8E93"))
        layoutParams = LinearLayout.LayoutParams(0, -2, 1f); setOnClickListener { click() }
    }

    private fun switchTab(toTuner: Boolean) {
        val act = if (isRedTheme) Color.WHITE else Color.parseColor("#FF3B30")
        val inact = if (isRedTheme) Color.parseColor("#FFB3B0") else Color.parseColor("#8E8E93")
        tunerContainer.visibility = if (toTuner) View.VISIBLE else View.GONE
        presetsContainer.visibility = if (toTuner) View.GONE else View.VISIBLE
        tabTuner.setTextColor(if (toTuner) act else inact); tabPresets.setTextColor(if (toTuner) inact else act)
    }

    private fun toggleTheme() {
        isRedTheme = !isRedTheme
        val bgF = if (isRedTheme) Color.BLACK else Color.parseColor("#6B000D"); val bgT = if (isRedTheme) Color.parseColor("#6B000D") else Color.BLACK
        val cF = if (isRedTheme) Color.parseColor("#1C1C1E") else Color.parseColor("#8C0818"); val cT = if (isRedTheme) Color.parseColor("#8C0818") else Color.parseColor("#1C1C1E")
        val nF = if (isRedTheme) Color.parseColor("#121214") else Color.parseColor("#4A0009"); val nT = if (isRedTheme) Color.parseColor("#4A0009") else Color.parseColor("#121214")
        val acc = if (isRedTheme) Color.WHITE else Color.parseColor("#FF3B30"); val sec = if (isRedTheme) Color.parseColor("#FFD1CE") else Color.parseColor("#8E8E93")
        themeBtn.text = if (isRedTheme) "Чёрная тема" else "Красная тема"; themeBtn.setTextColor(acc); themeBtn.background = roundBg(cT, 50f)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450; interpolator = DecelerateInterpolator()
            addUpdateListener { a ->
                val f = a.animatedValue as Float; val bg = ArgbEvaluator().evaluate(f, bgF, bgT) as Int; val crd = ArgbEvaluator().evaluate(f, cF, cT) as Int; val nv = ArgbEvaluator().evaluate(f, nF, nT) as Int
                rootLayout.setBackgroundColor(bg); window.statusBarColor = bg; navBar.setBackgroundColor(nv); window.navigationBarColor = nv; cardViews.forEach { it.background = roundBg(crd, 38f) }
            }
        }.start()
        accentTexts.forEach { it.setTextColor(acc) }; secondaryTexts.forEach { it.setTextColor(sec) }; seekBars.forEach { it.progressTintList = ColorStateList.valueOf(acc) }
        levelBarFill.background = roundBg(acc, 12f); powerBtn.background = roundBg(if (isRedTheme) Color.parseColor("#1C1C1E") else Color.parseColor("#FF3B30"), 36f); switchTab(tunerContainer.visibility == View.VISIBLE)
    }

    private fun roundBg(c: Int, r: Float) = GradientDrawable().apply { setColor(c); cornerRadius = r }
    private fun vibrate(heavy: Boolean) {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator else @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) v.vibrate(VibrationEffect.createOneShot(if (heavy) 25L else 8L, if (heavy) 180 else 60))
    }
    private fun checkPerm() = if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1); false } else true

    private fun startAudio() {
        isRunning = true
        audioThread = Thread {
            val bufSize = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(1024)
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return@Thread
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize)
            val play = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(bufSize).setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build()
            val buf = ShortArray(bufSize / 2); var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0; rec.startRecording(); play.play()
            while (isRunning) {
                val read = rec.read(buf, 0, buf.size)
                if (read > 0) {
                    val w0 = 2.0 * PI * centerFreq / sampleRate; val alpha = sin(w0) / (2.0 * qFactor); val a0 = 1.0 + alpha
                    val nb0 = alpha / a0; val nb2 = -alpha / a0; val na1 = (-2.0 * cos(w0)) / a0; val na2 = (1.0 - alpha) / a0; var peak = 0
                    for (i in 0 until read) { val x0 = buf[i].toDouble(); val y0 = nb0 * x0 + nb2 * x2 - na1 * y1 - na2 * y2; x2 = x1; x1 = x0; y2 = y1; y1 = y0; val amp = (y0 * gain).toInt().coerceIn(-32768, 32767); if (abs(amp) > peak) peak = abs(amp); buf[i] = amp.toShort() }
                    currentLevel = (peak / 20000f).coerceIn(0f, 1f); play.write(buf, 0, read)
                }
            }
            rec.stop(); rec.release(); play.stop(); play.release()
        }.apply { start() }
    }
    private fun stopAudio() { isRunning = false; currentLevel = 0f; audioThread?.join(500) }
    override fun onDestroy() { super.onDestroy(); stopAudio() }
}
