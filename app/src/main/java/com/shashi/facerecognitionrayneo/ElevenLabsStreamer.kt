package com.shashi.facerecognitionrayneo

import android.content.Context
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.util.Log
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

class ElevenLabsStreamer {

    private val client = OkHttpClient()
    private var mediaPlayer: MediaPlayer? = null

    // --- YOUR CREDENTIALS ---
    private val API_KEY = "sk_91519753531a45f59be2d192c3c5bafea7b09901eb5716cc"
    private val VOICE_ID = "ixW16lrB2mGXfoaYggBt"

    fun stream(text: String) {
        if (text.isBlank()) return

        // Sanitize text: Remove weird symbols that might confuse the AI
        val cleanText = text.replace(Regex("[^a-zA-Z0-9 .,?!']"), " ")

        val json = JSONObject()
        json.put("text", cleanText)

        // FIX 1: Use "eleven_turbo_v2" (Faster & No random language switching)
        json.put("model_id", "eleven_turbo_v2")

        // FIX 2: Add Voice Settings to force stability
        val voiceSettings = JSONObject()
        voiceSettings.put("stability", 0.5)       // Higher = More stable tone
        voiceSettings.put("similarity_boost", 0.7) // Higher = Stick to the voice
        json.put("voice_settings", voiceSettings)

        val body = json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())

        // Request MP3 (Works on Free Tier with Turbo model)
        val request = Request.Builder()
            .url("https://api.elevenlabs.io/v1/text-to-speech/$VOICE_ID/stream?output_format=mp3_44100_128")
            .addHeader("xi-api-key", API_KEY)
            .post(body)
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                Log.e("ElevenLabs", "Network Failed", e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (response.isSuccessful) {
                    val audioBytes = response.body?.bytes()
                    if (audioBytes != null) {
                        playMp3FromMemory(audioBytes)
                    }
                } else {
                    Log.e("ElevenLabs", "API Error: ${response.code} - ${response.body?.string()}")
                }
            }
        })
    }

    private fun playMp3FromMemory(mp3Data: ByteArray) {
        try {
            // Stop any previous speech immediately
            try {
                if (mediaPlayer?.isPlaying == true) {
                    mediaPlayer?.stop()
                }
                mediaPlayer?.release()
            } catch (e: Exception) { }

            mediaPlayer = MediaPlayer()

            // Read directly from RAM (Fastest method)
            val memorySource = object : MediaDataSource() {
                override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                    if (position >= mp3Data.size) return -1
                    val remaining = mp3Data.size - position
                    val count = if (remaining < size) remaining.toInt() else size
                    System.arraycopy(mp3Data, position.toInt(), buffer, offset, count)
                    return count
                }

                override fun getSize(): Long = mp3Data.size.toLong()
                override fun close() {}
            }

            mediaPlayer?.setDataSource(memorySource)
            mediaPlayer?.prepare()
            mediaPlayer?.start()

        } catch (e: Exception) {
            Log.e("ElevenLabs", "Playback Error", e)
        }
    }

    fun shutdown() {
        try {
            mediaPlayer?.release()
        } catch (e: Exception) {}
    }
}