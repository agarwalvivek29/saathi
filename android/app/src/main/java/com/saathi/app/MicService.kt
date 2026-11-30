package com.saathi.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.IBinder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** Keeps "while-in-use" microphone access alive while Saathi runs over other apps. */
class MicService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("saathi", "Saathi", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "saathi")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Saathi is ready")
            .setContentText("Tap the orange button and speak")
            .setOngoing(true)
            .build()
        startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        running = true
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        @Volatile var running = false
    }
}

/** 16 kHz mono recorder with simple energy-based end-of-speech detection. */
object Recorder {
    private const val RATE = 16_000
    @Volatile private var stopFlag = false
    @Volatile var level = 0f  // 0..1, for the bubble animation

    fun stopNow() { stopFlag = true }

    @SuppressLint("MissingPermission")
    fun record(maxMs: Int = 15_000, noSpeechMs: Int = 7_000, tailMs: Int = 1_100): ByteArray? {
        stopFlag = false
        val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, RATE))
        if (rec.state != AudioRecord.STATE_INITIALIZED) return null
        val pcm = ByteArrayOutputStream()
        val frame = ShortArray(RATE / 50) // 20 ms
        val bytes = ByteBuffer.allocate(frame.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        var elapsed = 0
        var floor = -1.0
        var spoke = false
        var silentFor = 0
        rec.startRecording()
        try {
            while (!stopFlag && elapsed < maxMs) {
                val n = rec.read(frame, 0, frame.size)
                if (n <= 0) continue
                elapsed += n * 1000 / RATE
                var sum = 0.0
                bytes.clear()
                for (i in 0 until n) { sum += frame[i] * frame[i].toDouble(); bytes.putShort(frame[i]) }
                pcm.write(bytes.array(), 0, n * 2)
                val rms = sqrt(sum / n)
                level = (rms / 3000.0).coerceIn(0.0, 1.0).toFloat()
                if (elapsed <= 300) { floor = if (floor < 0) rms else (floor * 0.8 + rms * 0.2); continue }
                val thr = maxOf(floor * 2.8, 450.0)
                if (rms > thr) { spoke = true; silentFor = 0 } else silentFor += 20
                if (spoke && silentFor >= tailMs) break
                if (!spoke && elapsed >= noSpeechMs) break
            }
        } finally {
            rec.stop(); rec.release(); level = 0f
        }
        if (!spoke && !stopFlag) return null
        return wav(pcm.toByteArray())
    }

    private fun wav(pcm: ByteArray): ByteArray {
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2)
            .putShort(2).putShort(16)
        h.put("data".toByteArray()).putInt(pcm.size)
        return h.array() + pcm
    }
}
