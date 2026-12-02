package com.example.ui.screens.auth

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.ui.theme.CairoFontFamily
import com.example.ui.theme.WorkshopBrandGreen
import com.example.ui.theme.WorkshopBrandOrange
import com.example.ui.theme.WorkshopCreamCanvas
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

object MetallicPalette {
    val BgBase = Color(0xFF0B0D10)
    val BgTopGlow = Color(0xFF20252C)
    val SteelLight = Color(0xFFE9EDF1)
    val Steel = Color(0xFFB9C0C8)
    val SteelDark = Color(0xFF6D747C)
    val TextPrimary = Color(0xFFEEF1F4)
    val TextMuted = Color(0xFF8C949D)
    val OrangeBright = Color(0xFFFFB04D)
    val Orange = Color(0xFFF08A1C)
    val OrangeDark = Color(0xFFC46A08)
    val OrangeGlowGold = Color(0xFFFFC069)
    val PanelBorder = Color(0x17FFFFFF)
    val CardTop = Color(0xD9282D34)
    val CardBottom = Color(0xE0121418)
    val InputBg = Color(0xA608090B)
    val ButtonTextDark = Color(0xFF1B1204)
}

/**
 * Pure PCM metallic audio synthesizer (no external sound files required).
 * Generates clink, heavy thud, ratchet ticks, whoosh, UI tick, and success chime via AudioTrack.
 */
object MetallicSoundEngine {
    private const val SAMPLE_RATE = 44100
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    var isMuted: Boolean = false

    fun clink(delayMs: Long = 0L, baseFreq: Double = 1400.0, volume: Double = 0.5, durationSec: Double = 1.1) {
        if (isMuted) return
        scope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (isMuted) return@launch
            val totalSamples = (SAMPLE_RATE * durationSec).toInt().coerceAtLeast(1)
            val pcm = ShortArray(totalSamples)
            val partials = doubleArrayOf(1.0, 2.76, 5.40, 8.93, 13.3)
            val rng = Random(System.nanoTime())
            val noiseSamples = (SAMPLE_RATE * 0.045).toInt()

            for (n in 0 until totalSamples) {
                val t = n.toDouble() / SAMPLE_RATE
                var sum = 0.0
                for (i in partials.indices) {
                    val decayDur = durationSec / (i * 0.5 + 1.0)
                    val env = exp(-4.5 * t / decayDur) * (if (t < 0.002) t / 0.002 else 1.0)
                    val amp = volume / (i * 1.6 + 1.0)
                    sum += sin(2.0 * PI * baseFreq * partials[i] * t) * amp * env
                }
                if (n < noiseSamples) {
                    val nEnv = 1.0 - (n.toDouble() / noiseSamples)
                    sum += (rng.nextDouble() * 2.0 - 1.0) * volume * 0.25 * nEnv
                }
                pcm[n] = (sum.coerceIn(-0.95, 0.95) * Short.MAX_VALUE).roundToInt().toShort()
            }
            playPcm(pcm)
        }
    }

    fun thud(delayMs: Long = 0L, volume: Double = 0.9) {
        if (isMuted) return
        scope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (isMuted) return@launch
            val durationSec = 0.36
            val totalSamples = (SAMPLE_RATE * durationSec).toInt()
            val pcm = ShortArray(totalSamples)
            val rng = Random(System.nanoTime())
            var phase = 0.0
            var lpState = 0.0
            for (n in 0 until totalSamples) {
                val t = n.toDouble() / SAMPLE_RATE
                val freq = 38.0 + (150.0 - 38.0) * exp(-t / 0.08)
                phase += 2.0 * PI * freq / SAMPLE_RATE
                val body = sin(phase) * volume * exp(-t / 0.11)
                var noise = 0.0
                if (t < 0.11) {
                    val raw = rng.nextDouble() * 2.0 - 1.0
                    lpState += 0.14 * (raw - lpState)
                    noise = lpState * volume * 0.6 * exp(-t / 0.035)
                }
                pcm[n] = ((body + noise).coerceIn(-0.95, 0.95) * Short.MAX_VALUE).roundToInt().toShort()
            }
            playPcm(pcm)
        }
    }

    fun ratchet(delayMs: Long = 0L, count: Int = 14, gapMs: Double = 60.0, volume: Double = 0.28) {
        if (isMuted) return
        scope.launch {
            if (delayMs > 0L) delay(delayMs)
            val rng = Random(System.nanoTime())
            for (i in 0 until count) {
                if (isMuted) return@launch
                val clickSamples = (SAMPLE_RATE * 0.028).toInt()
                val pcm = ShortArray(clickSamples)
                val centerFreq = 2600.0 + rng.nextDouble() * 900.0
                for (n in 0 until clickSamples) {
                    val t = n.toDouble() / SAMPLE_RATE
                    val env = exp(-t / 0.008)
                    val tone = sin(2.0 * PI * centerFreq * t)
                    val grit = (rng.nextDouble() * 2.0 - 1.0) * 0.45
                    pcm[n] = (((tone * 0.65 + grit) * volume * env).coerceIn(-0.95, 0.95) * Short.MAX_VALUE)
                        .roundToInt()
                        .toShort()
                }
                playPcm(pcm)
                delay((gapMs * (1.0 + i * 0.015)).toLong())
            }
        }
    }

    fun whoosh(delayMs: Long = 0L, durationSec: Double = 0.9, volume: Double = 0.25) {
        if (isMuted) return
        scope.launch {
            if (delayMs > 0L) delay(delayMs)
            if (isMuted) return@launch
            val totalSamples = (SAMPLE_RATE * durationSec).toInt()
            val pcm = ShortArray(totalSamples)
            val rng = Random(System.nanoTime())
            var lp = 0.0
            for (n in 0 until totalSamples) {
                val t = n.toDouble() / SAMPLE_RATE
                val p = t / durationSec
                val env = if (p < 0.4) p / 0.4 else (1.0 - p) / 0.6
                val alpha = (0.04 + 0.38 * p).coerceIn(0.02, 0.5)
                val raw = rng.nextDouble() * 2.0 - 1.0
                lp += alpha * (raw - lp)
                val sample = (raw - lp * 0.55) * volume * env.coerceAtLeast(0.0)
                pcm[n] = (sample.coerceIn(-0.95, 0.95) * Short.MAX_VALUE).roundToInt().toShort()
            }
            playPcm(pcm)
        }
    }

    fun tick() = clink(delayMs = 0L, baseFreq = 2400.0, volume = 0.14, durationSec = 0.18)

    fun success() {
        clink(delayMs = 0L, baseFreq = 1500.0, volume = 0.35, durationSec = 0.8)
        clink(delayMs = 120L, baseFreq = 2000.0, volume = 0.30, durationSec = 1.0)
    }

    /**
     * Plays a warm ascending welcome chime and offline Arabic TTS voice greeting
     * ("أهلاً بكم في متجر خردوات المامو") when the Login screen opens.
     */
    fun playWelcomeGreeting(context: Context) {
        if (isMuted) return
        val appCtx = context.applicationContext
        // Warm welcome chime (C5 -> E5 -> G5 -> C6)
        scope.launch {
            val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
            notes.forEachIndexed { idx, freq ->
                if (isMuted) return@launch
                val durSec = if (idx == notes.lastIndex) 0.55 else 0.24
                val samples = (SAMPLE_RATE * durSec).toInt()
                val pcm = ShortArray(samples)
                for (n in 0 until samples) {
                    val t = n.toDouble() / SAMPLE_RATE
                    val env = exp(-5.0 * t / durSec) * (if (t < 0.008) t / 0.008 else 1.0)
                    val tone = sin(2.0 * PI * freq * t) * 0.7 + sin(2.0 * PI * (freq * 2.0) * t) * 0.18
                    pcm[n] = ((tone * 0.28 * env).coerceIn(-0.9, 0.9) * Short.MAX_VALUE).roundToInt().toShort()
                }
                playPcm(pcm)
                delay(115L)
            }
        }

        // Offline Arabic TTS welcome voice (safe fallback if device has no TTS voice pack)
        scope.launch(Dispatchers.Main) {
            delay(280L)
            if (isMuted) return@launch
            runCatching {
                var ttsRef: TextToSpeech? = null
                ttsRef = TextToSpeech(appCtx) { status ->
                    if (status == TextToSpeech.SUCCESS && !isMuted) {
                        runCatching {
                            val tts = ttsRef ?: return@runCatching
                            val arLocale = Locale("ar")
                            val langRes = tts.setLanguage(arLocale)
                            if (langRes != TextToSpeech.LANG_MISSING_DATA && langRes != TextToSpeech.LANG_NOT_SUPPORTED) {
                                tts.setSpeechRate(1.0f)
                                tts.setPitch(1.03f)
                                tts.speak(
                                    "أهلاً بكم في متجر خردوات المامو",
                                    TextToSpeech.QUEUE_FLUSH,
                                    null,
                                    "mamo_welcome"
                                )
                            }
                        }
                    }
                    scope.launch(Dispatchers.Main) {
                        delay(4200L)
                        runCatching { ttsRef?.shutdown() }
                    }
                }
            }
        }
    }

    private fun playPcm(pcm: ShortArray) {
        runCatching {
            val byteSize = pcm.size * 2
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(byteSize.coerceAtLeast(4096))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(pcm, 0, pcm.size)
            track.play()
            val durMs = (pcm.size * 1000L) / SAMPLE_RATE + 80L
            scope.launch {
                delay(durMs)
                runCatching {
                    track.stop()
                    track.release()
                }
            }
        }
    }
}

@Composable
fun MetallicSteelBackdrop(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = MetallicPalette.BgBase)

        // Top cool metallic radial light
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(MetallicPalette.BgTopGlow, Color.Transparent),
                center = Offset(size.width * 0.5f, 0f),
                radius = size.maxDimension * 0.78f
            )
        )

        // Bottom warm furnace orange radial glow
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(MetallicPalette.Orange.copy(alpha = 0.16f), Color.Transparent),
                center = Offset(size.width * 0.5f, size.height * 1.05f),
                radius = size.maxDimension * 0.65f
            )
        )

        // Subtle brushed vertical steel texture lines
        val stepPx = 4.dp.toPx().coerceAtLeast(3f)
        var x = 0f
        while (x < size.width) {
            drawLine(
                color = Color.White.copy(alpha = 0.018f),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = 1f
            )
            x += stepPx
        }

        // Edge vignette
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)),
                center = Offset(size.width * 0.5f, size.height * 0.5f),
                radius = size.maxDimension * 0.68f
            )
        )
    }
}

private fun buildHexagonPath(left: Float, top: Float, width: Float, height: Float): Path {
    return Path().apply {
        moveTo(left + width * 0.25f, top + height * 0.03f)
        lineTo(left + width * 0.75f, top + height * 0.03f)
        lineTo(left + width * 1.00f, top + height * 0.50f)
        lineTo(left + width * 0.75f, top + height * 0.97f)
        lineTo(left + width * 0.25f, top + height * 0.97f)
        lineTo(left + width * 0.00f, top + height * 0.50f)
        close()
    }
}

@Composable
fun MiniHexNutBadge(size: Dp = 46.dp) {
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val outer = buildHexagonPath(0f, 0f, this.size.width, this.size.height)
            drawPath(
                path = outer,
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color(0xFF6E757D), Color(0xFFE9EDF1), Color(0xFF8B929A),
                        Color(0xFFF6F8FA), Color(0xFF5D646B), Color(0xFFCFD5DB), Color(0xFF6E757D)
                    )
                )
            )
            val midPad = 2.dp.toPx()
            val mid = buildHexagonPath(midPad, midPad, this.size.width - midPad * 2, this.size.height - midPad * 2)
            drawPath(
                path = mid,
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color(0xFFA9B0B7), Color(0xFF5A6168), Color(0xFFD9DEE3),
                        Color(0xFF7D848B), Color(0xFFE7EBEF), Color(0xFFA9B0B7)
                    )
                )
            )
            val facePad = 5.dp.toPx()
            val face = buildHexagonPath(facePad, facePad, this.size.width - facePad * 2, this.size.height - facePad * 2)
            drawPath(
                path = face,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFC3C9CF), Color(0xFF8A9199), Color(0xFFAEB5BC)),
                    start = Offset.Zero,
                    end = Offset(this.size.width, this.size.height)
                )
            )
        }
        Text(
            text = "م",
            style = TextStyle(
                fontFamily = CairoFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 22.sp,
                color = MetallicPalette.OrangeDark,
                shadow = Shadow(color = Color.White.copy(alpha = 0.45f), offset = Offset(0f, 1f), blurRadius = 1f)
            )
        )
    }
}

private data class SparkParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var life: Float,
    val decay: Float
)

/**
 * First animated splash screen powered by the store's sunlit workshop illustration:
 * continuous smooth Ken-Burns zoom & drift, golden sunbeam shimmer sweep, floating warm glints,
 * subtle workshop chime, and smooth transition into the Login Screen.
 */
@Composable
fun BrandedSplashOverlay(
    onFinished: () -> Unit
) {
    var muted by remember { mutableStateOf(MetallicSoundEngine.isMuted) }
    val bgScale = remember { Animatable(1.14f) }
    val bgPanX = remember { Animatable(24f) }
    val bgPanY = remember { Animatable(-12f) }
    val sunbeamSweep = remember { Animatable(-0.5f) }
    val gaugeProgress = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    val exitScale = remember { Animatable(1f) }

    val infiniteTransition = rememberInfiniteTransition(label = "splash_motion")
    val pulseGlow by infiniteTransition.animateFloat(
        initialValue = 0.16f,
        targetValue = 0.42f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_glow"
    )
    val floatDrift by infiniteTransition.animateFloat(
        initialValue = -8f,
        targetValue = 8f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "float_drift"
    )

    val sparks = remember {
        mutableStateListOf<SparkParticle>().apply {
            repeat(18) { idx ->
                add(
                    SparkParticle(
                        x = (idx / 18f),
                        y = 0.35f + Random.nextFloat() * 0.55f,
                        vx = (Random.nextFloat() - 0.5f) * 0.002f,
                        vy = -(0.0015f + Random.nextFloat() * 0.003f),
                        life = 0.35f + Random.nextFloat() * 0.65f,
                        decay = 0.004f + Random.nextFloat() * 0.006f
                    )
                )
            }
        }
    }

    LaunchedEffect(Unit) {
        delay(45L)
        launch {
            MetallicSoundEngine.whoosh(delayMs = 180L, durationSec = 0.75, volume = 0.18)
            MetallicSoundEngine.clink(delayMs = 650L, baseFreq = 1320.0, volume = 0.28, durationSec = 0.9)
            MetallicSoundEngine.clink(delayMs = 2600L, baseFreq = 1760.0, volume = 0.24, durationSec = 0.8)
        }

        // Smooth continuous Ken-Burns zoom + parallax motion across the workshop scene
        launch { bgScale.animateTo(1.01f, animationSpec = tween(3100, easing = FastOutSlowInEasing)) }
        launch { bgPanX.animateTo(-14f, animationSpec = tween(3100, easing = LinearEasing)) }
        launch { bgPanY.animateTo(8f, animationSpec = tween(3100, easing = FastOutSlowInEasing)) }

        // Sunbeam diagonal shimmer across logo & workbench
        launch {
            delay(450L)
            sunbeamSweep.animateTo(1.5f, animationSpec = tween(1900, easing = FastOutSlowInEasing))
        }

        // Loading progress bar
        launch {
            gaugeProgress.animateTo(1f, animationSpec = tween(2950, easing = FastOutSlowInEasing))
        }

        // Floating golden workshop glints
        launch {
            while (isActive) {
                for (i in sparks.indices) {
                    val s = sparks[i]
                    var nx = s.x + s.vx
                    var ny = s.y + s.vy
                    var nLife = s.life - s.decay
                    if (nLife <= 0f || ny < 0.08f) {
                        nx = Random.nextFloat()
                        ny = 0.78f + Random.nextFloat() * 0.18f
                        nLife = 0.85f + Random.nextFloat() * 0.15f
                    }
                    sparks[i] = s.copy(x = nx, y = ny, life = nLife)
                }
                delay(24L)
            }
        }

        delay(3050L)
        launch { exitAlpha.animateTo(0f, animationSpec = tween(420)) }
        launch { exitScale.animateTo(1.05f, animationSpec = tween(420)) }
        delay(430L)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(WorkshopCreamCanvas)
            .alpha(exitAlpha.value)
            .graphicsLayer {
                scaleX = exitScale.value
                scaleY = exitScale.value
            }
            .testTag("branded_splash_overlay")
    ) {
        // Animated full-bleed workshop artwork
        Image(
            painter = painterResource(id = R.drawable.splash_workshop_bg),
            contentDescription = "متجر خردوات المامو — كل ما تحتاجه للصيانة والبناء",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = bgScale.value
                    scaleY = bgScale.value
                    translationX = bgPanX.value
                    translationY = bgPanY.value + floatDrift
                }
        )

        // Subtle dynamic sunbeam glow + golden floating workshop particles
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        WorkshopBrandOrange.copy(alpha = pulseGlow * 0.55f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.20f),
                    radius = size.minDimension * 0.48f
                )
            )

            // Diagonal light beam shimmer
            val beamX = sunbeamSweep.value * size.width
            val beamW = size.width * 0.28f
            rotate(degrees = -18f, pivot = Offset(beamX, size.height * 0.5f)) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.28f),
                            Color.Transparent
                        ),
                        startX = beamX,
                        endX = beamX + beamW
                    ),
                    topLeft = Offset(beamX, -size.height * 0.2f),
                    size = Size(beamW, size.height * 1.4f),
                    blendMode = BlendMode.Screen
                )
            }

            // Warm golden glints over the tools
            sparks.forEach { p ->
                val cx = p.x * size.width
                val cy = p.y * size.height
                drawCircle(
                    color = WorkshopBrandOrange.copy(alpha = (p.life * 0.72f).coerceIn(0f, 1f)),
                    radius = (2.2f + p.life * 2.5f).dp.toPx(),
                    center = Offset(cx, cy),
                    blendMode = BlendMode.Plus
                )
            }
        }

        // Top controls: Sound Mute Toggle + Skip pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, WorkshopBrandGreen.copy(alpha = 0.25f)),
                shadowElevation = 4.dp,
                modifier = Modifier.size(44.dp)
            ) {
                IconButton(
                    onClick = {
                        muted = !muted
                        MetallicSoundEngine.isMuted = muted
                    },
                    modifier = Modifier.testTag("splash_sound_toggle")
                ) {
                    Icon(
                        imageVector = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = if (muted) "تشغيل الصوت" else "كتم الصوت",
                        tint = WorkshopBrandGreen,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color.White.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, WorkshopBrandOrange.copy(alpha = 0.35f)),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable { onFinished() }
                    .testTag("splash_skip_button")
            ) {
                Text(
                    text = "تخطي",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = WorkshopBrandGreen,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        // Bottom Frosted Progress Card
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = WorkshopCreamCanvas.copy(alpha = 0.90f),
            border = BorderStroke(1.dp, WorkshopBrandOrange.copy(alpha = 0.28f)),
            shadowElevation = 8.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 28.dp, vertical = 28.dp)
                .widthIn(max = 320.dp)
                .fillMaxWidth()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(WorkshopBrandGreen.copy(alpha = 0.14f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(gaugeProgress.value.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(WorkshopBrandOrange, WorkshopBrandGreen)
                                )
                            )
                    )
                }
                Text(
                    text = "جارٍ تجهيز متجر خردوات المامو…",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = WorkshopBrandGreen
                )
            }
        }
    }
}

