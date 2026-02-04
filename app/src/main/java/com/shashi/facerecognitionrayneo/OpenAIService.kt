package com.shashi.facerecognitionrayneo

import android.util.Log
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class OpenAIService {
    private val OPENAI_KEY = Secrets.OPENAI_API_KEY

    private val client = OkHttpClient.Builder()
        .connectTimeout(45, TimeUnit.SECONDS) // Increased timeout for GPT-4
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    interface AIResponseCallback {
        fun onSuccess(text: String)
        fun onFailure(error: String)
    }

    // 1. WHISPER (Audio -> Text)
    fun transcribeAudio(audioFile: File, callback: AIResponseCallback) {
        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", audioFile.name, audioFile.asRequestBody("audio/mp3".toMediaTypeOrNull()))
            .addFormDataPart("model", "whisper-1")
            .build()

        val request = Request.Builder()
            .url("https://api.openai.com/v1/audio/transcriptions")
            .addHeader("Authorization", "Bearer $OPENAI_KEY")
            .post(requestBody)
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback.onFailure("Whisper Failed: ${e.message}")
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string() ?: ""
                if (response.isSuccessful) {
                    val text = JSONObject(body).optString("text", "")
                    callback.onSuccess(text)
                } else {
                    callback.onFailure("Whisper Error: $body")
                }
            }
        })
    }

    // 2. GPT (Text + Context -> Answer)
    // 2. GPT (Text + Context -> Answer)
    fun askGPT(query: String, personContext: JSONObject, callback: AIResponseCallback) {

        // DYNAMIC CONTEXT BUILDER
        val contextString = StringBuilder()
        val keys = personContext.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = personContext.opt(key)
            contextString.append("- $key: $value\n")
        }

        // --- SIMPLIFIED INTELLIGENT PROMPT ---
        val systemPrompt = """
        You are a security assistant for facial recognition.
        
        DETECTED PERSON PROFILE:
        $contextString
        
        INSTRUCTIONS:
        - Answer any question about this person using the data provided above
        - Use your intelligence to interpret the data and answer naturally
        - If the question is completely unrelated to this person's profile, politely say you can only discuss the detected person
        - If data for a specific field is missing, say it's not available
        - Keep responses concise and professional (under 30 words unless detail is needed)
        - always give response in english irrespective of users question language
        
        Answer the user's question now.
    """.trimIndent()

        val jsonBody = JSONObject()
        // FASTER MODEL OPTIONS (choose one):

        // Option 1: GPT-4o-mini - FASTEST & CHEAPEST, still very capable
        jsonBody.put("model", "gpt-4o-mini")

        // Option 2: GPT-4o - Fast and powerful (better than gpt-4-turbo)
        // jsonBody.put("model", "gpt-4o")

        // Option 3: GPT-3.5-turbo - Very fast, good for simple queries
        // jsonBody.put("model", "gpt-3.5-turbo")

        val messages = JSONArray()
        messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
        messages.put(JSONObject().put("role", "user").put("content", query))

        jsonBody.put("messages", messages)

        val request = Request.Builder()
            .url("https://api.openai.com/v1/chat/completions")
            .addHeader("Authorization", "Bearer $OPENAI_KEY")
            .addHeader("Content-Type", "application/json")
            .post(jsonBody.toString().toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                callback.onFailure("GPT Failed: ${e.message}")
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.body?.string() ?: ""
                if (response.isSuccessful) {
                    try {
                        val choices = JSONObject(body).getJSONArray("choices")
                        val answer = choices.getJSONObject(0).getJSONObject("message").getString("content")
                        callback.onSuccess(answer)
                    } catch (e: Exception) {
                        callback.onFailure("GPT Parse Error")
                    }
                } else {
                    callback.onFailure("GPT Error: $body")
                }
            }
        })
    }
}