package com.example.stalkerpda

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream

class PdaWalkieTalkie(
    private val context: Context,
    private val sound: PdaSoundEngine
) {
    private var recorder: MediaRecorder? = null
    private var recordFile: File? = null
    private var recordStartMs: Long = 0L
    private var maxReached: Boolean = false
    private var player: MediaPlayer? = null
    private var currentTmpFile: File? = null

    @Volatile var isRecording: Boolean = false
        private set

    @Volatile var playingMsgId: String = ""
        private set

    @Volatile var isPaused: Boolean = false
        private set

    var onPlaybackStateChanged: (() -> Unit)? = null

    var autoPlayRadio: Boolean
        get() = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
            .getBoolean("ptt_auto_play", true)
        set(v) {
            context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
                .edit().putBoolean("ptt_auto_play", v).apply()
        }

    var tapToTalkMode: Boolean
        get() = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
            .getBoolean("ptt_tap_mode", true)
        set(v) {
            context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
                .edit().putBoolean("ptt_tap_mode", v).apply()
        }

    fun isRoomSoundEnabled(room: String): Boolean =
        !context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
            .getBoolean("mute_snd_${room.uppercase()}", false)

    fun toggleRoomSound(room: String): Boolean {
        val k = "mute_snd_${room.uppercase()}"
        val prefs = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
        val nextMuted = !prefs.getBoolean(k, false)
        prefs.edit().putBoolean(k, nextMuted).apply()
        return !nextMuted
    }

    fun isRoomVoiceEnabled(room: String): Boolean =
        !context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
            .getBoolean("mute_voc_${room.uppercase()}", false)

    fun toggleRoomVoice(room: String): Boolean {
        val k = "mute_voc_${room.uppercase()}"
        val prefs = context.getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
        val nextMuted = !prefs.getBoolean(k, false)
        prefs.edit().putBoolean(k, nextMuted).apply()
        return !nextMuted
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @Synchronized
    fun startRecording(): Boolean {
        if (isRecording || !hasMicPermission()) return false
        stopPlayback()
        return try {
            val f = File(context.cacheDir, "ptt_tx_${System.currentTimeMillis()}.m4a")
            @Suppress("DEPRECATION")
            val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                MediaRecorder()
            }
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioSamplingRate(16000)
            mr.setAudioEncodingBitRate(16000)
            mr.setMaxDuration(6_000)
            mr.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) {
                    maxReached = true
                }
            }
            mr.setOutputFile(f.absolutePath)
            mr.prepare()
            mr.start()

            recorder = mr
            recordFile = f
            recordStartMs = System.currentTimeMillis()
            maxReached = false
            isRecording = true
            sound.playOutgoingClick()
            true
        } catch (_: Exception) {
            cleanupRecorder()
            false
        }
    }

    @Synchronized
    fun stopAndEncode(): Pair<String, Int>? {
        if (!isRecording) return null
        val elapsedMs = System.currentTimeMillis() - recordStartMs
        val durSec = ((elapsedMs + 500L) / 1000L).toInt().coerceIn(1, 6)
        val f = recordFile
        if (!maxReached) {
            try {
                recorder?.stop()
            } catch (_: Exception) {
                if (f == null || !f.exists() || f.length() < 600L) {
                    f?.delete()
                    cleanupRecorder()
                    return null
                }
            }
        }
        cleanupRecorder()
        sound.playOutgoingClick()

        if (elapsedMs < 400L || f == null || !f.exists() || f.length() < 600L) {
            f?.delete()
            return null
        }
        return try {
            val bytes = f.readBytes()
            f.delete()
            if (bytes.size > 18_500) return null
            Base64.encodeToString(bytes, Base64.NO_WRAP) to durSec
        } catch (_: Exception) {
            f.delete()
            null
        }
    }

    @Synchronized
    fun togglePlayBase64(msgId: String, b64: String) {
        if (playingMsgId == msgId && player != null) {
            try {
                if (player?.isPlaying == true) {
                    player?.pause()
                    isPaused = true
                } else {
                    player?.start()
                    isPaused = false
                }
                onPlaybackStateChanged?.invoke()
                return
            } catch (_: Exception) {
                stopPlayback()
            }
        }
        playBase64Audio(b64, isIncoming = false, msgId = msgId)
    }

    @Synchronized
    fun getPlaybackProgress(): Pair<Int, Int> {
        val p = player ?: return 0 to 0
        return try {
            p.currentPosition.coerceAtLeast(0) to p.duration.coerceAtLeast(1)
        } catch (_: Exception) {
            0 to 0
        }
    }

    @Synchronized
    fun seekTo(ms: Int) {
        try {
            player?.seekTo(ms.coerceAtLeast(0))
        } catch (_: Exception) { }
    }

    @Synchronized
    fun playBase64Audio(b64: String, isIncoming: Boolean = false, msgId: String = "") {
        if (b64.isEmpty()) return
        stopPlayback()
        try {
            val clean = b64.replace("\\s+".toRegex(), "")
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            if (bytes.size < 16) return
            val ext = when {
                bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() -> "wav"
                bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() -> "webm"
                bytes[0] == 0x4F.toByte() && bytes[1] == 0x67.toByte() -> "ogg"
                clean.startsWith("IyFB") -> "3gp"
                else -> "m4a"
            }
            val tmp = File(context.cacheDir, "ptt_rx_${System.currentTimeMillis()}.$ext")
            FileOutputStream(tmp).use { it.write(bytes) }
            currentTmpFile = tmp
            playingMsgId = msgId
            isPaused = false
            if (isIncoming) sound.playOutgoingClick()
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(tmp.absolutePath)
                setOnCompletionListener {
                    it.release()
                    if (player === it) {
                        player = null
                        playingMsgId = ""
                        isPaused = false
                    }
                    tmp.delete()
                    sound.playOutgoingClick()
                    onPlaybackStateChanged?.invoke()
                }
                setOnErrorListener { mp, _, _ ->
                    mp.release()
                    if (player === mp) {
                        player = null
                        playingMsgId = ""
                        isPaused = false
                    }
                    tmp.delete()
                    onPlaybackStateChanged?.invoke()
                    true
                }
                prepare()
                start()
            }
            onPlaybackStateChanged?.invoke()
        } catch (_: Exception) {
            stopPlayback()
        }
    }

    @Synchronized
    fun stopPlayback() {
        try { player?.stop() } catch (_: Exception) { }
        try { player?.release() } catch (_: Exception) { }
        player = null
        playingMsgId = ""
        isPaused = false
        try { currentTmpFile?.delete() } catch (_: Exception) { }
        currentTmpFile = null
        onPlaybackStateChanged?.invoke()
    }

    private fun cleanupRecorder() {
        try { recorder?.release() } catch (_: Exception) { }
        recorder = null
        recordFile = null
        maxReached = false
        isRecording = false
    }
}
