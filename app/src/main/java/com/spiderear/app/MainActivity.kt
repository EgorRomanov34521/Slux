package com.spiderear.app

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.*
import android.os.*
import android.view.*
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlin.math.*

class MainActivity : AppCompatActivity() {

    private var isRunning = false
    private var useHeadsetMic = false
    private var audioThread: Thread? = null

    @Volatile private var centerFreq = 1200.0
    @Volatile private var qFactor = 3.0
    @Volatile private var gain = 2.8
    @Volatile private var currentLevel = 0f

    private val sampleRate = 44100
    private val uiHandler = Handler(Looper.getMainLooper())
    private lateinit var tunerContainer: LinearLayout
    private lateinit var presetsContainer: LinearLayout
    private lateinit var powerBtn: TextView
    private lateinit var micStatusText: TextView
    private lateinit var micPhoneBtn: TextView
    private lateinit var micHeadsetBtn: TextView
    private lateinit var glassDock: FrameLayout
    private lateinit var glassLens: View
    private lateinit var tabTuner: TextView
    private lateinit var tabPresets: TextView
    private lateinit var eqFreq: SegmentBarView
    private lateinit var eqQ: SegmentBarView
    private lateinit var eqGain: SegmentBarView
    private var lastHaptic = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#120004")
        window.navigationBarColor = Color.parseColor("#080002")

        val root = FrameLayout(this)
        root.addView(SeamlessFlowBgView(this), FrameLayout.LayoutParams(-1, -1))

        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 48, 0, 0)
        }

        val contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
        }

        tunerContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(44, 12, 44, 8)
        }
        val eqCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = pureGlassCard(44f)
            setPadding(24, 36, 24, 36)
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = 18 }
        }

        eqFreq = SegmentBarView(this, "ЧАСТОТА", "1200 Гц", 0.22f) { v ->
            centerFreq = 200.0 + v * 4800.0; "${centerFreq.toInt()} Гц"
        }
        eqQ = SegmentBarView(this, "ФОКУС Q", "3.0", 0.26f) { v ->
            qFactor = 0.8 + v * 11.2; String.format("%.1f", qFactor)
        }
        eqGain = SegmentBarView(this, "УСИЛЕНИЕ", "2.8x", 0.20f) { v ->
            gain = 1.0 + v * 9.0; String.format("%.1fx", gain)
        }

        eqCard.addView(eqFreq, LinearLayout.LayoutParams(0, -1, 1f))
        eqCard.addView(eqQ, LinearLayout.LayoutParams(0, -1, 1f))
        eqCard.addView(eqGain, LinearLayout.LayoutParams(0, -1, 1f))
        tunerContainer.addView(eqCard)

        // Стеклянный переключатель микрофонов
        val micRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = pureGlassCard(34f)
            setPadding(8, 8, 8, 8)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 10 }
        }

        micPhoneBtn = TextView(this).apply {
            text = "Телефон"; textSize = 14f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); setPadding(0, 20, 0, 20)
            background = liquidLensDrawable(28f, true)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setOnClickListener { selectMic(false) }
        }
        micHeadsetBtn = TextView(this).apply {
            text = "Наушники"; textSize = 14f; gravity = Gravity.CENTER; setTextColor(Color.parseColor("#99FFFFFF"))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); setPadding(0, 20, 0, 20)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setOnClickListener { selectMic(true) }
        }
        micRow.addView(micPhoneBtn); micRow.addView(micHeadsetBtn)
        tunerContainer.addView(micRow)

        micStatusText = TextView(this).apply {
            text = "Источник: Встроенный микрофон"; textSize = 12f; gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#AAFFD6DC")); setPadding(0, 0, 0, 14)
        }
        tunerContainer.addView(micStatusText)

        powerBtn = TextView(this).apply {
            text = "Включить эфир"; textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); setPadding(0, 36, 0, 36)
            background = liquidLensDrawable(38f, true)
            layoutParams = LinearLayout.LayoutParams(-1, -2)
            setOnClickListener {
                vibrate(true)
                if (!isRunning) {
                    if (checkPerm()) { startAudio(); text = "Остановить эфир"; background = pureGlassCard(38f) }
                } else {
                    stopAudio(); text = "Включить эфир"; background = liquidLensDrawable(38f, true)
                }
            }
        }
        tunerContainer.addView(powerBtn)
        contentFrame.addView(tunerContainer)
        presetsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(44, 12, 44, 12); visibility = View.GONE
        }
        val presets = listOf(
            Triple("Точечный голос в толпе", "Узкий луч • 1450 Гц", floatArrayOf(0.26f, 0.42f, 0.35f)),
            Triple("Тихий шёпот рядом", "Высокие согласные • 3200 Гц", floatArrayOf(0.62f, 0.30f, 0.50f)),
            Triple("Глубокий мужской голос", "Отсекает гул и визг • 480 Гц", floatArrayOf(0.06f, 0.32f, 0.30f)),
            Triple("Чистая речь без шума", "Сбалансированный • 1150 Гц", floatArrayOf(0.20f, 0.18f, 0.22f))
        )
        for (p in presets) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(44, 34, 44, 34)
                background = pureGlassCard(38f)
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 20 }
            }
            card.addView(TextView(this).apply { text = p.first; textSize = 17f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) })
            card.addView(TextView(this).apply { text = p.second; textSize = 13f; setTextColor(Color.parseColor("#CCFFD6DC")); setPadding(0, 6, 0, 0) })
            card.setOnClickListener {
                vibrate(true); eqFreq.setVal(p.third[0]); eqQ.setVal(p.third[1]); eqGain.setVal(p.third[2])
                animateToTab(true); Toast.makeText(this, "Пресет «${p.first}»", Toast.LENGTH_SHORT).show()
            }
            presetsContainer.addView(card)
        }
        contentFrame.addView(presetsContainer)
        mainCol.addView(contentFrame)

        // Интерактивный перетаскиваемый Liquid Glass Dock снизу
        val navWrapper = FrameLayout(this).apply { setPadding(64, 14, 64, 40) }
        glassDock = FrameLayout(this).apply {
            background = pureGlassCard(100f)
            setPadding(10, 10, 10, 10)
        }

        glassLens = View(this).apply {
            background = liquidLensDrawable(90f, false)
            layoutParams = FrameLayout.LayoutParams(0, 88)
        }
        glassDock.addView(glassLens)

        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabTuner = TextView(this).apply {
            text = "Тюнер"; textSize = 15f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); setPadding(0, 24, 0, 24)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        tabPresets = TextView(this).apply {
            text = "Пресеты"; textSize = 15f; gravity = Gravity.CENTER; setTextColor(Color.parseColor("#88FFFFFF"))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); setPadding(0, 24, 0, 24)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        tabRow.addView(tabTuner); tabRow.addView(tabPresets)
        glassDock.addView(tabRow)

        // Обработка перетаскивания пальцем и нажатий на нижнюю капсулу
        glassDock.setOnTouchListener { v, e ->
            val maxSlide = (v.width - 20 - glassLens.width).toFloat().coerceAtLeast(1f)
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    glassLens.animate().scaleX(1.06f).scaleY(1.06f).setDuration(120).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val newX = (e.x - glassLens.width / 2f - 10f).coerceIn(0f, maxSlide)
                    glassLens.translationX = newX
                    val ratio = newX / maxSlide
                    val toTuner = ratio < 0.5f
                    if ((tunerContainer.visibility == View.VISIBLE) != toTuner) {
                        vibrate(false)
                        applyTabVisibility(toTuner)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    glassLens.animate().scaleX(1f).scaleY(1f).setDuration(150).start()
                    val toTuner = if (abs(e.x - (glassLens.translationX + glassLens.width / 2f)) < 40f && e.eventTime - e.downTime < 180) {
                        e.x < v.width / 2f
                    } else {
                        glassLens.translationX < maxSlide / 2f
                    }
                    vibrate(false)
                    animateToTab(toTuner)
                    true
                }
                else -> false
            }
        }

        navWrapper.addView(glassDock, FrameLayout.LayoutParams(-1, -2))
        mainCol.addView(navWrapper)
        root.addView(mainCol)
        setContentView(root)

        glassDock.post {
            glassLens.layoutParams = FrameLayout.LayoutParams(glassDock.width / 2 - 10, tabRow.height)
        }
        uiHandler.post(object : Runnable {
            override fun run() {
                eqFreq.signalPulse = if (isRunning) currentLevel else 0f
                eqQ.signalPulse = if (isRunning) currentLevel * 0.85f else 0f
                eqGain.signalPulse = if (isRunning) currentLevel * 0.7f else 0f
                uiHandler.postDelayed(this, 40)
            }
        })
    }
    private fun selectMic(headset: Boolean) {
        if (useHeadsetMic == headset) return
        vibrate(false)
        useHeadsetMic = headset
        micPhoneBtn.background = if (!headset) liquidLensDrawable(28f, true) else null
        micHeadsetBtn.background = if (headset) liquidLensDrawable(28f, true) else null
        micPhoneBtn.setTextColor(if (!headset) Color.WHITE else Color.parseColor("#88FFFFFF"))
        micHeadsetBtn.setTextColor(if (headset) Color.WHITE else Color.parseColor("#88FFFFFF"))
        micStatusText.text = if (headset) "Выбрано: Микрофон наушников" else "Выбрано: Микрофон телефона"
        if (isRunning) { stopAudio(); startAudio() }
    }

    private fun applyTabVisibility(toTuner: Boolean) {
        tunerContainer.visibility = if (toTuner) View.VISIBLE else View.GONE
        presetsContainer.visibility = if (toTuner) View.GONE else View.VISIBLE
        tabTuner.setTextColor(if (toTuner) Color.WHITE else Color.parseColor("#88FFFFFF"))
        tabPresets.setTextColor(if (toTuner) Color.parseColor("#88FFFFFF") else Color.WHITE)
    }

    private fun animateToTab(toTuner: Boolean) {
        applyTabVisibility(toTuner)
        val targetX = if (toTuner) 0f else (glassDock.width - 20 - glassLens.width).toFloat()
        glassLens.animate().translationX(targetX).setDuration(260).setInterpolator(OvershootInterpolator(0.9f)).start()
    }

    private fun pureGlassCard(r: Float): LayerDrawable {
        val base = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x26FFFFFF, 0x0DFFFFFF)).apply { cornerRadius = r; setStroke(2, 0x55FFFFFF) }
        val topSpec = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x38FFFFFF, 0x00FFFFFF)).apply { cornerRadius = r }
        return LayerDrawable(arrayOf(base, topSpec)).apply { setLayerInset(1, 2, 2, 2, 24) }
    }

    private fun liquidLensDrawable(r: Float, redTint: Boolean): LayerDrawable {
        val colors = if (redTint) intArrayOf(0x88FF2A44.toInt(), 0x44B8001F) else intArrayOf(0x55FFFFFF, 0x22FFFFFF)
        val body = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors).apply { cornerRadius = r; setStroke(2, 0xAAFFFFFF.toInt()) }
        val gloss = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x66FFFFFF, 0x00FFFFFF)).apply { cornerRadius = r }
        return LayerDrawable(arrayOf(body, gloss)).apply { setLayerInset(1, 4, 2, 4, 32) }
    }

    private fun vibrate(heavy: Boolean) {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator else @Suppress("DEPRECATION") getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) v.vibrate(VibrationEffect.createOneShot(if (heavy) 24L else 8L, if (heavy) 180 else 65))
    }

    private fun checkPerm() = if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), 1); false } else true

    private fun startAudio() {
        isRunning = true
        audioThread = Thread {
            val bufSize = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(1024)
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return@Thread
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val inputs = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
            val headsetDev = inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
            val phoneDev = inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }

            if (useHeadsetMic && headsetDev != null) {
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.setCommunicationDevice(headsetDev) else @Suppress("DEPRECATION") am.startBluetoothSco()
                uiHandler.post { micStatusText.text = "Активен: Микрофон наушников (${headsetDev.productName})" }
            } else {
                am.mode = AudioManager.MODE_NORMAL
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.clearCommunicationDevice() else @Suppress("DEPRECATION") am.stopBluetoothSco()
                val warn = if (useHeadsetMic) " (гарнитура не найдена)" else ""
                uiHandler.post { micStatusText.text = "Активен: Микрофон телефона$warn" }
            }

            val src = if (useHeadsetMic && headsetDev != null) MediaRecorder.AudioSource.VOICE_COMMUNICATION else MediaRecorder.AudioSource.VOICE_RECOGNITION
            val rec = AudioRecord(src, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize)
            if (useHeadsetMic && headsetDev != null) rec.preferredDevice = headsetDev else if (phoneDev != null) rec.preferredDevice = phoneDev

            val play = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(bufSize).setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build()
            val buf = ShortArray(bufSize / 2); var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0; var z1 = 0.0; var z2 = 0.0
            rec.startRecording(); play.play()
            while (isRunning) {
                val read = rec.read(buf, 0, buf.size)
                if (read > 0) {
                    val w0 = 2.0 * PI * centerFreq / sampleRate; val alpha = sin(w0) / (2.0 * qFactor); val a0 = 1.0 + alpha
                    val nb0 = alpha / a0; val nb2 = -alpha / a0; val na1 = (-2.0 * cos(w0)) / a0; val na2 = (1.0 - alpha) / a0; var peak = 0
                    for (i in 0 until read) {
                        val x0 = buf[i].toDouble(); val y0 = nb0 * x0 + nb2 * x2 - na1 * y1 - na2 * y2; val z0 = nb0 * y0 + nb2 * y2 - na1 * z1 - na2 * z2
                        x2 = x1; x1 = x0; y2 = y1; y1 = y0; z2 = z1; z1 = z0
                        val gated = if (abs(z0) < 45.0) z0 * 0.15 else z0
                        val amp = (gated * gain * 1.4).toInt().coerceIn(-32768, 32767)
                        if (abs(amp) > peak) peak = abs(amp); buf[i] = amp.toShort()
                    }
                    currentLevel = (peak / 18000f).coerceIn(0f, 1f); play.write(buf, 0, read)
                }
            }
            rec.stop(); rec.release(); play.stop(); play.release(); am.mode = AudioManager.MODE_NORMAL
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.clearCommunicationDevice()
        }.apply { start() }
    }

    private fun stopAudio() { isRunning = false; currentLevel = 0f; audioThread?.join(500) }
    override fun onDestroy() { super.onDestroy(); stopAudio() }

    inner class SeamlessFlowBgView(ctx: Context) : View(ctx) {
        private var t = 0f; private val p = Paint()
        init { ValueAnimator.ofFloat(0f, (2.0 * PI).toFloat()).apply { duration = 5000; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator(); addUpdateListener { t = it.animatedValue as Float; invalidate() } }.start() }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat(); val cx = w * (0.5f + 0.38f * sin(t)); val cy = h * (0.45f + 0.35f * sin(t * 2f))
            p.shader = RadialGradient(cx, cy, max(w, h) * (0.9f + 0.15f * cos(t)), intArrayOf(Color.parseColor("#C40022"), Color.parseColor("#42000B"), Color.parseColor("#080002")), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, p)
        }
    }

    inner class SegmentBarView(ctx: Context, private val title: String, initTxt: String, initVal: Float, private val onChg: (Float) -> String) : View(ctx) {
        private var progress = initVal; private var valText = initTxt; var signalPulse = 0f; set(v) { field = v; invalidate() }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG); private val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
        fun setVal(v: Float) { progress = v.coerceIn(0f, 1f); valText = onChg(progress); invalidate() }
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.action == MotionEvent.ACTION_DOWN || e.action == MotionEvent.ACTION_MOVE) {
                parent.requestDisallowInterceptTouchEvent(true); val norm = 1f - ((e.y - 70f) / (height - 160f)).coerceIn(0f, 1f); setVal(norm)
                val step = (norm * 18).toInt(); if (step != lastHaptic) { lastHaptic = step; vibrate(false) }; return true
            }
            return super.onTouchEvent(e)
        }
        override fun onDraw(c: Canvas) {
            val segments = 18; val cx = width / 2f; val barW = width * 0.56f; val topY = 65f; val botY = height - 85f; val stepH = (botY - topY) / segments
            txtPaint.textSize = 34f; txtPaint.color = Color.WHITE; c.drawText(valText, cx, 42f, txtPaint)
            txtPaint.textSize = 26f; txtPaint.color = Color.parseColor("#CCFF99A8"); c.drawText(title, cx, height - 24f, txtPaint)
            val activeCount = (progress * segments).roundToInt(); val pulseBoost = (signalPulse * 4).toInt()
            for (i in 0 until segments) {
                val y = botY - (i + 1) * stepH + 6f; val h = stepH - 12f
                paint.color = when {
                    i < activeCount -> if (i > segments - 5) Color.parseColor("#FFFFFF") else Color.parseColor("#FF2A44")
                    i < activeCount + pulseBoost -> Color.parseColor("#66FF2A44")
                    else -> Color.parseColor("#26FFFFFF")
                }
                c.drawRoundRect(cx - barW / 2, y, cx + barW / 2, y + h, 8f, 8f, paint)
            }
        }
    }
}
