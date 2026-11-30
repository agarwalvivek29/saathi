package com.saathi.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object Net {
    @Volatile var base = "http://127.0.0.1:8765"

    fun post(path: String, body: JSONObject, timeoutMs: Int = 90_000): JSONObject {
        val c = URL(base + path).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 5_000
        c.readTimeout = timeoutMs
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val txt = (if (code < 400) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
        if (code >= 400) throw RuntimeException("HTTP $code: $txt")
        return JSONObject(txt)
    }

    fun event(kind: String, vararg kv: Pair<String, Any?>) {
        Thread {
            try {
                val o = JSONObject().put("kind", kind).put("t_phone", System.currentTimeMillis())
                kv.forEach { o.put(it.first, it.second) }
                post("/event", o, 5_000)
            } catch (_: Exception) {}
        }.start()
    }
}
