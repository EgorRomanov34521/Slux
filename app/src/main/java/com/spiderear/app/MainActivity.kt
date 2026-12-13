package com.spiderear.app

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.media.*
import android.os.*
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlin.math.*

class MainActivity : AppCompatActivity() {

    private var isRunning = false
    private var audioThread: Thread? = null
    @Volatile private var centerFreq = 1200.0
    @Volatile private var qFactor = 2.0
    @Volatile private var gain = 2.5
    @Volatile private var currentLevel = 0f

    private val sampleRate = 44100
    private val uiHandler = Handler(Looper.getMainLooper())
    private lateinit var tunerContainer: LinearLayout
    private lateinit var presetsContainer: LinearLayout
    private lateinit var powerBtn: TextView
    private lateinit var pillSlider: View
    private lateinit var tabTuner: TextView
    private lateinit var tabPresets: TextView
    private lateinit var eqFreq: SegmentBarView
    private lateinit var eqQ: SegmentBarView
    private lateinit var eqGain: SegmentBarView
    private var lastHaptic = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.parseColor("#1A0005")
        window.navigationBarColor = Color.parseColor("#0A0002")

        val root = FrameLayout(this)
        root.addView(FlowingBgView(this), FrameLayout.LayoutParams(-1, -1))

        val mainCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mainCol.addView(TextView(this).apply {
            text = "ЛичныйСлух"; textSize = 30f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setPadding(56, 68, 56, 20)
        })
        val contentFrame = FrameLayout(this)
        val frameParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        contentFrame.layoutParams = frameParams

        tunerContainer = LinearLayout(this)
        tunerContainer.orientation = LinearLayout.VERTICAL
        tunerContainer.setPadding(44, 8, 44, 16)

        val eqCard = LinearLayout(this)
        eqCard.orientation = LinearLayout.HORIZONTAL
        eqCard.background = glassBg(42f)
        eqCard.setPadding(24, 36, 24, 36)
        val eqParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        eqParams.bottomMargin = 24
        eqCard.layoutParams = eqParams

        eqFreq = SegmentBarView(this, "ЧАСТОТА", "1200 Гц", 0.22f) { v ->
            centerFreq = 200.0 + v * 4800.0; "${centerFreq.toInt()} Гц"
        }
        eqQ = SegmentBarView(this, "ФОКУС Q", "2.0", 0.16f) { v ->
            qFactor = 0.5 + v * 9.5; String.format("%.1f", qFactor)
        }
        eqGain = SegmentBarView(this, "УСИЛЕНИЕ", "2.5x", 0.17f) { v ->
            gain = 1.0 + v * 9.0; String.format("%.1fx", gain)
        }

        eqCard.addView(eqFreq, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        eqCard.addView(eqQ, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        eqCard.addView(eqGain, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        tunerContainer.addView(eqCard)

        powerBtn = TextView(this).apply {
            text = "Включить эфир"; textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); setPadding(0, 38, 0, 38)
            background = GradientDrawable().apply { setColor(Color.parseColor("#FF2A44")); cornerRadius = 38f }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setOnClickListener {
                vibrate(true)
                if (!isRunning) { if (checkPerm()) { startAudio(); text = "Остановить эфир"; background = glassBg(38f) } }
                else { stopAudio(); text = "Включить эфир"; background = GradientDrawable().apply { setColor(Color.parseColor("#FF2A44")); cornerRadius = 38f } }
            }
        }
        tunerContainer.addView(powerBtn)
        contentFrame.addView(tunerContainer)
        presetsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(44, 8, 44, 16); visibility = View.GONE }
        val presets = listOf(
            Triple("Голос в толпе", "Чёткая речь • 1450 Гц", floatArrayOf(0.26f, 0.25f, 0.30f)),
            Triple("Тихий шёпот", "Высокие частоты • 3200 Гц", floatArrayOf(0.62f, 0.18f, 0.45f)),
            Triple("Мужской бас", "Без звона • 450 Гц", floatArrayOf(0.05f, 0.20f, 0.25f)),
            Triple("Широкий эфир", "Мягкий фильтр • 1100 Гц", floatArrayOf(0.19f, 0.03f, 0.15f))
        )
        for (p in presets) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; background = glassBg(36f); setPadding(44, 32, 44, 32)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 20 }
            }
            card.addView(TextView(this).apply { text = p.first; textSize = 17f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) })
            card.addView(TextView(this).apply { text = p.second; textSize = 13f; setTextColor(Color.parseColor("#FFB3BD")); setPadding(0, 6, 0, 0) })
            card.setOnClickListener {
                vibrate(true); eqFreq.setVal(p.third[0]); eqQ.setVal(p.third[1]); eqGain.setVal(p.third[2])
                switchTab(true); Toast.makeText(this, "Пресет «${p.first}»", Toast.LENGTH_SHORT).show()
            }
            presetsContainer.addView(card)
        }
        contentFrame.addView(presetsContainer)
        mainCol.addView(contentFrame)

        val navWrapper = FrameLayout(this).apply { setPadding(64, 12, 64, 42) }
        val pillContainer = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#99140408")); cornerRadius = 100f
                setStroke(2, Color.parseColor("#33FF4D66"))
            }
            setPadding(10, 10, 10, 10)
        }

        pillSlider = View(this).apply {
            background = GradientDrawable().apply { setColor(Color.parseColor("#FF2A44")); cornerRadius = 90f }
            layoutParams = FrameLayout.LayoutParams(0, 96)
        }
        pillContainer.addView(pillSlider)

        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabTuner = TextView(this).apply {
            text = "Тюнер"; textSize = 15f; gravity = Gravity.CENTER; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); setPadding(0, 26, 0, 26)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { if (tunerContainer.visibility != View.VISIBLE) { vibrate(false); switchTab(true) } }
        }
        tabPresets = TextView(this).apply {
            text = "Пресеты"; textSize = 15f; gravity = Gravity.CENTER; setTextColor(Color.parseColor("#AAFFFFFF"))
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); setPadding(0, 26, 0, 26)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { if (presetsContainer.visibility != View.VISIBLE) { vibrate(false); switchTab(false) } }
        }
        tabRow.addView(tabTuner); tabRow.addView(tabPresets)
        pillContainer.addView(tabRow)
        navWrapper.addView(pillContainer, FrameLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        mainCol.addView(navWrapper)
        root.addView(mainCol)
        setContentView(root)
        pillContainer.post {
            pillSlider.layoutParams = FrameLayout.LayoutParams(pillContainer.width / 2 - 10, tabRow.height)
        }
        uiHandler.post(object : Runnable {
            override fun run() {
                eqFreq.signalPulse = if (isRunning) currentLevel else 0f
                eqQ.signalPulse = if (isRunning) currentLevel * 0.85f else 0f
                eqGain.signalPulse = if (isRunning) currentLevel * 0.7f else 0f
                uiHandler.postDelayed(this, 45)
            }
        })
    }

    private fun switchTab(toTuner: Boolean) {
        val targetX = if (toTuner) 0f else pillSlider.width.toFloat()
        pillSlider.animate().translationX(targetX).setDuration(240).setInterpolator(DecelerateInterpolator()).start()
        tunerContainer.visibility = if (toTuner) View.VISIBLE else View.GONE
        presetsContainer.visibility = if (toTuner) View.GONE else View.VISIBLE
        tabTuner.setTextColor(if (toTuner) Color.WHITE else Color.parseColor("#99FFFFFF"))
        tabPresets.setTextColor(if (toTuner) Color.parseColor("#99FFFFFF") else Color.WHITE)
    }

    private fun glassBg(r: Float) = GradientDrawable().apply {
        setColor(Color.parseColor("#7A120408")); cornerRadius = r; setStroke(2, Color.parseColor("#2BFF4D66"))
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
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize)
            val play = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(bufSize).setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).build()
            val buf = ShortArray(bufSize / 2); var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0; rec.startRecording(); play.play()
            while (isRunning) {
                val read = rec.read(buf, 0, buf.size)
                if (read > 0) {
                    val w0 = 2.0 * PI * centerFreq / sampleRate; val alpha = sin(w0) / (2.0 * qFactor); val a0 = 1.0 + alpha
                    val nb0 = alpha / a0; val nb2 = -alpha / a0; val na1 = (-2.0 * cos(w0)) / a0; val na2 = (1.0 - alpha) / a0; var peak = 0
                    for (i in 0 until read) { val x0 = buf[i].toDouble(); val y0 = nb0 * x0 + nb2 * x2 - na1 * y1 - na2 * y2; x2 = x1; x1 = x0; y2 = y1; y1 = y0; val amp = (y0 * gain).toInt().coerceIn(-32768, 32767); if (abs(amp) > peak) peak = abs(amp); buf[i] = amp.toShort() }
                    currentLevel = (peak / 18000f).coerceIn(0f, 1f); play.write(buf, 0, read)
                }
            }
            rec.stop(); rec.release(); play.stop(); play.release()
        }.apply { start() }
    }

    private fun stopAudio() { isRunning = false; currentLevel = 0f; audioThread?.join(500) }
    override fun onDestroy() { super.onDestroy(); stopAudio() }

    inner class FlowingBgView(ctx: Context) : View(ctx) {
        private var phase = 0f
        private val p = Paint()
        init {
            ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
                duration = 3200; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
                addUpdateListener { phase = it.animatedValue as Float; invalidate() }
            }.start()
        }
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            val cx = w * (0.5f + 0.35f * sin(phase)); val cy = h * (0.4f + 0.3f * cos(phase * 1.3f))
            p.shader = RadialGradient(cx, cy, max(w, h) * 0.95f, intArrayOf(Color.parseColor("#B8001F"), Color.parseColor("#3D000A"), Color.parseColor("#080002")), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p)
        }
    }

    inner class SegmentBarView(ctx: Context, private val title: String, initTxt: String, initVal: Float, private val onChg: (Float) -> String) : View(ctx) {
        private var progress = initVal; private var valText = initTxt
        var signalPulse = 0f; set(v) { field = v; invalidate() }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val txtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }

        fun setVal(v: Float) { progress = v.coerceIn(0f, 1f); valText = onChg(progress); invalidate() }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (e.action == MotionEvent.ACTION_DOWN || e.action == MotionEvent.ACTION_MOVE) {
                parent.requestDisallowInterceptTouchEvent(true)
                val norm = 1f - ((e.y - 70f) / (height - 160f)).coerceIn(0f, 1f)
                setVal(norm)
                val step = (norm * 18).toInt()
                if (step != lastHaptic) { lastHaptic = step; vibrate(false) }
                return true
            }
            return super.onTouchEvent(e)
        }

        override fun onDraw(c: Canvas) {
            val segments = 18; val cx = width / 2f; val barW = width * 0.56f
            val topY = 65f; val botY = height - 85f; val stepH = (botY - topY) / segments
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
