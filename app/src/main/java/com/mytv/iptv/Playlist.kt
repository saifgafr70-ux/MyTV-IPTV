package com.mytv.iptv

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

object Net {
    const val USER_AGENT = "MyTV-IPTV/1.0 (Android)"

    fun <T> open(url: String, block: (InputStream) -> T): T {
        var current = URL(url)
        // HttpURLConnection does not follow http <-> https redirects by itself.
        repeat(6) {
            val connection = current.openConnection() as HttpURLConnection
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", USER_AGENT)
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location") ?: error("HTTP $code")
                    current = URL(current, location)
                } else {
                    if (code !in 200..299) error("HTTP $code")
                    return connection.inputStream.use(block)
                }
            } finally {
                connection.disconnect()
            }
        }
        error("Too many redirects")
    }

    fun text(url: String): String = open(url) { it.bufferedReader().readText() }
}

data class Channel(val name: String, val url: String, val fallbackUrl: String? = null) {
    override fun toString() = name
}

object Playlist {

    fun load(context: Context): List<Channel> {
        val prefs = Prefs.get(context)
        return if (prefs.getString(Prefs.TYPE, Prefs.TYPE_M3U) == Prefs.TYPE_XTREAM) {
            loadXtream(
                prefs.getString(Prefs.HOST, "").orEmpty(),
                prefs.getString(Prefs.USER, "").orEmpty(),
                prefs.getString(Prefs.PASS, "").orEmpty()
            )
        } else {
            loadM3u(withScheme(prefs.getString(Prefs.M3U, "").orEmpty()))
        }
    }

    private fun withScheme(url: String) = if (url.contains("://")) url else "http://$url"

    private fun loadM3u(url: String): List<Channel> = Net.open(url) { stream ->
        val channels = ArrayList<Channel>()
        var name: String? = null
        var group = ""
        var isHlsStream = false
        stream.bufferedReader().useLines { lines ->
            for (raw in lines) {
                val line = raw.trim().removePrefix("\uFEFF")
                when {
                    line.startsWith("#EXT-X-") -> {
                        // The link is a single HLS stream, not a channel list.
                        isHlsStream = true
                        break
                    }
                    line.startsWith("#EXTINF") -> {
                        group = Regex("group-title=\"([^\"]*)\"").find(line)?.groupValues?.get(1).orEmpty()
                        val comma = line.indexOf(',', line.lastIndexOf('"') + 1)
                        name = if (comma >= 0) line.substring(comma + 1).trim() else null
                    }
                    line.isEmpty() || line.startsWith("#") -> Unit
                    line.contains("://") -> {
                        val title = name?.ifBlank { null } ?: "قناة ${channels.size + 1}"
                        channels.add(Channel(if (group.isBlank()) title else "$title  •  $group", line))
                        name = null
                        group = ""
                    }
                }
            }
        }
        if (isHlsStream) listOf(Channel("البث المباشر", url)) else channels
    }

    private fun loadXtream(hostInput: String, user: String, pass: String): List<Channel> {
        val host = withScheme(hostInput.trim())
            .substringBefore("/player_api.php")
            .substringBefore("/get.php")
            .trimEnd('/')
        val api = "$host/player_api.php?username=${Uri.encode(user)}&password=${Uri.encode(pass)}"
        val array = JSONArray(Net.text("$api&action=get_live_streams"))
        val base = "$host/live/${Uri.encode(user)}/${Uri.encode(pass)}"
        val channels = ArrayList<Channel>(array.length())
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val id = item.optString("stream_id")
            if (id.isEmpty()) continue
            // HLS first, MPEG-TS if the server does not offer HLS.
            channels.add(Channel(item.optString("name", id), "$base/$id.m3u8", "$base/$id.ts"))
        }
        return channels
    }
}
