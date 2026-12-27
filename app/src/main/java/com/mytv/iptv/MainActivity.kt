package com.mytv.iptv

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var txtWeather: TextView
    private val refresh = Runnable { loadWeather() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        txtWeather = findViewById(R.id.txtWeather)
        txtWeather.setOnClickListener { loadWeather() }

        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<Button>(R.id.btnPlay).setOnClickListener {
            if (Prefs.hasSource(this)) {
                startActivity(Intent(this, PlayerActivity::class.java))
            } else {
                Toast.makeText(this, R.string.no_source, Toast.LENGTH_LONG).show()
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        }
    }

    override fun onResume() {
        super.onResume()
        findViewById<View>(R.id.root).setBackgroundColor(Prefs.background(this))
        loadWeather()
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    private fun loadWeather() {
        handler.removeCallbacks(refresh)
        handler.postDelayed(refresh, 30 * 60 * 1000L)
        val city = Prefs.get(this).getString(Prefs.CITY, "").orEmpty()
        executor.execute {
            val text = runCatching { fetchWeather(city) }.getOrNull()
            handler.post {
                if (!isDestroyed) txtWeather.text = text ?: getString(R.string.weather_error)
            }
        }
    }

    private fun fetchWeather(city: String): String {
        val lat: Double
        val lon: Double
        val name: String
        if (city.isBlank()) {
            // Approximate location from the public IP address (no permission needed).
            val json = JSONObject(Net.text("https://ipwho.is/"))
            lat = json.getDouble("latitude")
            lon = json.getDouble("longitude")
            name = json.optString("city")
        } else {
            val query = URLEncoder.encode(city, "UTF-8")
            val json = JSONObject(
                Net.text("https://geocoding-api.open-meteo.com/v1/search?name=$query&count=1&language=ar")
            )
            val first = json.getJSONArray("results").getJSONObject(0)
            lat = first.getDouble("latitude")
            lon = first.getDouble("longitude")
            name = first.optString("name", city)
        }
        val current = JSONObject(
            Net.text(
                "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                    "&current=temperature_2m,weather_code,is_day"
            )
        ).getJSONObject("current")
        val temp = current.getDouble("temperature_2m").roundToInt()
        val day = current.optInt("is_day", 1) == 1
        val (icon, label) = describe(current.getInt("weather_code"), day)
        return "$icon $temp°C\n$label - $name"
    }

    private fun describe(code: Int, day: Boolean): Pair<String, String> = when (code) {
        0 -> (if (day) "☀️" else "🌙") to "صافٍ"
        1, 2 -> (if (day) "⛅" else "☁️") to "غائم جزئياً"
        3 -> "☁️" to "غائم"
        45, 48 -> "🌫️" to "ضباب"
        in 51..57 -> "🌦️" to "رذاذ"
        in 61..67, in 80..82 -> "🌧️" to "أمطار"
        in 71..77, 85, 86 -> "❄️" to "ثلوج"
        in 95..99 -> "⛈️" to "عواصف رعدية"
        else -> "🌡️" to "طقس"
    }
}
