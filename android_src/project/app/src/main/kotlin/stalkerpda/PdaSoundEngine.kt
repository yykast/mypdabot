package com.example.stalkerpda

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class PdaSoundEngine(private val context: Context) {

    private val prefs = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)

    // 0 = КПК Сталкера (громко), 1 = Тихий тактический, 2 = Без звука
    var scheme: Int
        get() = prefs.getInt("sound_scheme", 0)
        set(v) = prefs.edit().putInt("sound_scheme", v.coerceIn(0, 2)).apply()

    var respectSystemSilent: Boolean
        get() = prefs.getBoolean("respect_sys_silent", true)
        set(v) = prefs.edit().putBoolean("respect_sys_silent", v).apply()

    // true = пуши только на ЛС, Выбросы, Переводы и Взлом; false = на всё
    var alertsOnlyImportant: Boolean
        get() = prefs.getBoolean("alerts_only_important", true)
        set(v) = prefs.edit().putBoolean("alerts_only_important", v).apply()

    fun isMuted(): Boolean {
        if (scheme == 2) return true
        if (respectSystemSilent) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (am != null && am.ringerMode != AudioManager.RINGER_MODE_NORMAL) return true
        }
        return false
    }

    fun toggleQuickMute(): Boolean {
        scheme = if (scheme == 2) 0 else 2
        return scheme != 2
    }

    fun playIncoming(isDirectOrAlert: Boolean) {
        if (isMuted()) return
        val g = if (scheme == 1) 0.28 else 0.62
        if (isDirectOrAlert) {
            playPcmAsync { buildStalkerPdaPrivateSamples(g) }
        } else {
            playPcmAsync { buildToneBurst(listOf(1480.0 to 50, 0.0 to 25, 1975.5 to 95), decay = 12.0, gain = g * 0.85, harmonic = 0.22) }
        }
    }

    fun playOutgoingClick() {
        if (isMuted()) return
        val g = if (scheme == 1) 0.18 else 0.36
        playPcmAsync { buildToneBurst(listOf(1250.0 to 40), decay = 18.0, gain = g) }
    }

    fun playMoneyTransfer() {
        if (isMuted()) return
        val g = if (scheme == 1) 0.28 else 0.58
        playPcmAsync {
            buildToneBurst(listOf(1318.5 to 55, 0.0 to 20, 1760.0 to 70, 0.0 to 20, 2349.3 to 130), decay = 10.0, gain = g, harmonic = 0.25)
        }
    }

    fun playHackAlarm() {
        if (isMuted()) return
        val g = if (scheme == 1) 0.35 else 0.72
        playPcmAsync {
            buildToneBurst(listOf(980.0 to 80, 520.0 to 80, 980.0 to 80, 520.0 to 110), decay = 8.0, gain = g, harmonic = 0.30)
        }
    }

    fun playEmissionSiren() {
        if (isMuted()) return
        val g = if (scheme == 1) 0.40 else 0.78
        playPcmAsync {
            val sr = 22050
            val total = (sr * 1.1).toInt()
            val out = ShortArray(total)
            var phase = 0.0
            for (i in 0 until total) {
                val t = i.toDouble() / total
                val freq = 380.0 + 480.0 * sin(PI * t)
                val env = sin(PI * t) * g
                phase += 2.0 * PI * freq / sr
                val s = (sin(phase) + 0.35 * sin(phase * 2.0)) * env * 28000.0
                out[i] = s.toInt().coerceIn(-32767, 32767).toShort()
            }
            out
        }
    }

    fun playGeigerClick() {
        if (isMuted()) return
        val g = if (scheme == 1) 0.48 else 0.98
        playPcmAsync {
            val sr = 22050
            val len = (sr * 0.014).toInt()
            val out = ShortArray(len)
            val f1 = 4200.0 + Random.nextDouble(-300.0, 300.0)
            val f2 = 7600.0 + Random.nextDouble(-450.0, 450.0)
            for (i in 0 until len) {
                val t = i.toDouble() / sr
                val punch = when {
                    i in 0..5 -> 1.0
                    i in 6..11 -> -1.0
                    i in 12..15 -> 0.65
                    else -> 0.0
                }
                val chirp = sin(2.0 * PI * (f1 * t + 900.0 * t * t))
                val ping = (0.60 * chirp + 0.40 * sin(2.0 * PI * f2 * t)) * exp(-t / 0.0021)
                val s = (punch * 0.95 + ping * 0.85) * g * 32767.0
                out[i] = s.toInt().coerceIn(-32767, 32767).toShort()
            }
            out
        }
    }
    private fun buildStalkerPdaPrivateSamples(gain: Double): ShortArray {
        val notes = listOf(1760.0 to 58, 1318.5 to 58, 1568.0 to 58, 1174.7 to 65, 1975.5 to 170)
        val dry = buildToneBurst(notes, decay = 9.5, gain = gain, harmonic = 0.25)
        val delaySamples = (22050 * 0.095).toInt()
        val withEcho = ShortArray(dry.size + delaySamples)
        for (i in dry.indices) withEcho[i] = dry[i]
        for (i in dry.indices) {
            val mixed = withEcho[i + delaySamples].toInt() + (dry[i].toInt() * 0.35).toInt()
            withEcho[i + delaySamples] = mixed.coerceIn(-32767, 32767).toShort()
        }
        return withEcho
    }

    private fun buildToneBurst(steps: List<Pair<Double, Int>>, decay: Double, gain: Double, harmonic: Double = 0.15): ShortArray {
        val sr = 22050
        val out = ShortArray(steps.sumOf { (sr * it.second) / 1000 })
        var cursor = 0; var phase = 0.0; var phaseH = 0.0
        for ((freq, durMs) in steps) {
            val count = (sr * durMs) / 1000
            for (i in 0 until count) {
                if (cursor >= out.size) break
                if (freq > 1.0) {
                    val t = i.toDouble() / sr
                    val env = (i.toDouble() / (sr * 0.006)).coerceAtMost(1.0) * exp(-decay * t)
                    phase += 2.0 * PI * freq / sr
                    phaseH += 2.0 * PI * (freq * 2.0) / sr
                    out[cursor] = ((sin(phase) + harmonic * sin(phaseH)) * env * gain * 28000.0).toInt().coerceIn(-32767, 32767).toShort()
                }
                cursor++
            }
        }
        return out
    }

    private fun playPcmAsync(generator: () -> ShortArray) {
        Thread {
            try {
                val samples = generator()
                if (samples.isEmpty()) return@Thread
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(22050).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(samples.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(samples, 0, samples.size)
                track.play()
                Thread.sleep((samples.size * 1000L / 22050) + 120L)
                try { track.stop(); track.release() } catch (_: Exception) { }
            } catch (_: Exception) { }
        }.start()
    }
}
