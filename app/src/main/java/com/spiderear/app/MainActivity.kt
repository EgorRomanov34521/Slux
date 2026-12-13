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
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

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

    // Элементы интерфейса для плавной смены тем
    private lateinit var rootLayout: LinearLayout
    private lateinit var headerTitle: TextView
    private lateinit var themeBtn: TextView
    private lateinit var tunerContainer: LinearLayout
    private lateinit var presetsContainer: LinearLayout
    private lateinit var navBar: LinearLayout
    private lateinit var tabTuner: TextView
    private lateinit var tabPresets: TextView
    private lateinit var powerBtn: TextView
    private lateinit var levelBarFill: View

    private val cardViews = mutableListOf<LinearLayout>()
    private val primaryTexts = mutableListOf<TextView>()
    private val secondaryTexts = mutableListOf<TextView>()
    private val accentTexts = mutableListOf<TextView>()
    private val seekBars = mutableListOf<SeekBar>()

    private lateinit var freqValText: TextView
    private lateinit var qValText: TextView
    private lateinit var gainValText: TextView
    private lateinit var freqSeek: SeekBar
    private lateinit var qSeek: SeekBar
    private lateinit var gainSeek: SeekBar

    private var lastHapticStep = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.parseColor("#121214")

        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        // Верхняя панель в стиле iOS
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(56, 72, 56, 32)
            gravity = Gravity.CENTER_VERTICAL
        }

        headerTitle = TextView(this).apply {
            text = "ЛичныйСлух"
            textSize = 30f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        topBar.addView(headerTitle)

        themeBtn = TextView(this).apply {
            text = "Красная тема"
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.parseColor("#FF3B30"))
            setPadding(32, 16, 32, 16)
            background = createRoundedBg(Color.parseColor("#1C1C1E"), 50f)
            setOnClickListener {
                vibrateTick(heavy = true)
                toggleTheme()
            }
        }
        topBar.addView(themeBtn)
        rootLayout.addView(topBar)

        // Контейнер контента
        val contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        // === ВКЛАДКА 1: ТЮНЕР ===
        tunerContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 12, 48, 24)
        }

        // Карточка индикатора сигнала
        val levelCard = createIosCard()
        val levelHeader = TextView(this).apply {
            text = "АКТИВНОСТЬ ЭФИРА"
            textSize = 12f
            letterSpacing = 0.08f
            setTextColor(Color.parseColor("#8E8E93"))
        }
        secondaryTexts.add(levelHeader)
        levelCard.addView(levelHeader)

        val levelTrack = FrameLayout(this).apply {
            background = createRoundedBg(Color.parseColor("#2C2C2E"), 12f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 16
            ).apply { topMargin = 20 }
        }
        levelBarFill = View(this).apply {
            background = createRoundedBg(Color.parseColor("#FF3B30"), 12f)
            layoutParams = FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        levelTrack.addView(levelBarFill)
        levelCard.addView(levelTrack)
        tunerContainer.addView(levelCard)

        // Карточка настроек частот (iOS Grouped Card)
        val controlsCard = createIosCard()

        // 1. Частота
        val (fVal, fSeek) = addSliderRow(
            controlsCard, "Частота фокуса", "1200 Гц", 4800, 1000
        ) { p ->
            centerFreq = (p + 200).toDouble()
            "${centerFreq.toInt()} Гц"
        }
        freqValText = fVal; freqSeek = fSeek

        addDivider(controlsCard)

        // 2. Резкость (Q)
        val (qVal, qSk) = addSliderRow(
            controlsCard, "Ширина луча (Q)", "2.0", 95, 15
        ) { p ->
            qFactor = (p + 5) / 10.0
            "$qFactor"
        }
        qValText = qVal; qSeek = qSk

        addDivider(controlsCard)

        // 3. Усиление
        val (gVal, gSk) = addSliderRow(
            controlsCard, "Усиление голоса", "2.5x", 90, 15
        ) { p ->
            gain = (p + 10) / 10.0
            "${gain}x"
        }
        gainValText = gVal; gainSeek = gSk

        tunerContainer.addView(controlsCard)

        // Кнопка запуска в стиле iOS Pill Button
        powerBtn = TextView(this).apply {
            text = "Включить прослушку"
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 42, 0, 42)
            background = createRoundedBg(Color.parseColor("#FF3B30"), 36f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 24 }

            setOnClickListener {
                vibrateTick(heavy = true)
                if (!isRunning) {
                    if (checkPermission()) {
                        startAudio()
                        text = "Остановить эфир"
                    }
                } else {
                    stopAudio()
                    text = "Включить прослушку"
                }
            }
        }
        tunerContainer.addView(powerBtn)

        val hintText = TextView(this).apply {
            text = "Используйте проводные наушники для минимальной задержки"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#8E8E93"))
            setPadding(16, 24, 16, 0)
        }
        secondaryTexts.add(hintText)
        tunerContainer.addView(hintText)

        contentFrame.addView(tunerContainer)

        // === ВКЛАДКА 2: ПРЕСЕТЫ ===
        presetsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 12, 48, 24)
            visibility = View.GONE
        }

        val presets = listOf(
            PresetItem("Голос в шумной толпе", "Чёткое выделение речи и согласных", 1450, 25, 30),
            PresetItem("Тихий шёпот рядом", "Акцент на высокие частоты дыхания", 3200, 18, 45),
            PresetItem("Низкий мужской тембр", "Отсекает звон посуды и визг", 450, 20, 25),
            PresetItem("Широкий обзор", "Мягкая фильтрация без узкого луча", 1100, 3, 15)
        )

        for (item in presets) {
            val card = createIosCard()
            val pTitle = TextView(this).apply {
                text = item.title
                textSize = 17f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(Color.WHITE)
            }
            primaryTexts.add(pTitle)
            card.addView(pTitle)

            val pDesc = TextView(this).apply {
                text = "${item.desc} • ${item.freq + 200} Гц"
                textSize = 13f
                setTextColor(Color.parseColor("#8E8E93"))
                setPadding(0, 8, 0, 0)
            }
            secondaryTexts.add(pDesc)
            card.addView(pDesc)

            card.setOnClickListener {
                vibrateTick(heavy = true)
                freqSeek.progress = item.freq
                qSeek.progress = item.q
                gainSeek.progress = item.gain
                switchTab(toTuner = true)
                Toast.makeText(this, "Пресет «${item.title}» применён", Toast.LENGTH_SHORT).show()
            }
            presetsContainer.addView(card)
        }

        contentFrame.addView(presetsContainer)
        rootLayout.addView(contentFrame)

        // === НИЖНЯЯ НАВИГАЦИЯ (iOS Tab Bar) ===
        navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#121214"))
            setPadding(24, 24, 24, 36)
        }

Manifest.permission.RECORD_AUDIO)
!= PackageManager.PERMISSION_GRANTED
) return@Thread
val recorder = AudioRecord(
MediaRecorder.AudioSource.VOICE_RECOGNITION,
sampleRate,
AudioFormat.CHANNEL_IN_MONO,
AudioFormat.ENCODING_PCM_16BIT,
bufferSize
)
val player = AudioTrack.Builder()
.setAudioAttributes(
AudioAttributes.Builder()
.setUsage(AudioAttributes.USAGE_MEDIA)
.setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
.build()
)
.setAudioFormat(
AudioFormat.Builder()
.setEncoding(AudioFormat.ENCODING_PCM_16BIT)
.setSampleRate(sampleRate)
.setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
.build()
)
.setBufferSizeInBytes(bufferSize)
.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
.build()
val buffer = ShortArray(bufferSize / 2)
var x1 = 0.0; var x2 = 0.0
var y1 = 0.0; var y2 = 0.0
recorder.startRecording()
player.play()
while (isRunning) {
val read = recorder.read(buffer, 0, buffer.size)
if (read > 0) {
val w0 = 2.0 * PI * centerFreq / sampleRate
val alpha = sin(w0) / (2.0 * qFactor)
val b0 = alpha
val b2 = -alpha
val a0 = 1.0 + alpha
val a1 = -2.0 * cos(w0)
val a2 = 1.0 - alpha
val nb0 = b0 / a0; val nb2 = b2 / a0
val na1 = a1 / a0; val na2 = a2 / a0
var peak = 0
for (i in 0 until read) {
val x0 = buffer[i].toDouble()
val y0 = nb0 * x0 + nb2 * x2 - na1 * y1 - na2 * y2
x2 = x1; x1 = x0
y2 = y1; y1 = y0
val amplified = (y0 * gain).toInt().coerceIn(-32768, 32767)
if (abs(amplified) > peak) peak = abs(amplified)
buffer[i] = amplified.toShort()
}
currentLevel = (peak / 20000f).coerceIn(0f, 1f)
player.write(buffer, 0, read)
}
}
recorder.stop()
recorder.release()
player.stop()
player.release()
}
audioThread?.start()
}
private fun stopAudio() {
isRunning = false
currentLevel = 0f
audioThread?.join(500)
}
override fun onDestroy() {
super.onDestroy()
stopAudio()
}
}
