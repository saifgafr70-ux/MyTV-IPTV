package com.mytv.iptv

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

object Prefs {
    const val TYPE = "source_type"
    const val TYPE_M3U = "m3u"
    const val TYPE_XTREAM = "xtream"
    const val M3U = "m3u_url"
    const val HOST = "xt_host"
    const val USER = "xt_user"
    const val PASS = "xt_pass"
    const val BG = "bg_index"
    const val CITY = "city"

    private val COLORS = arrayOf("#121212", "#0D1B2A", "#2B2D31", "#000000")

    fun get(context: Context): SharedPreferences =
        context.getSharedPreferences("mytv_prefs", Context.MODE_PRIVATE)

    fun color(index: Int): Int = Color.parseColor(COLORS.getOrElse(index) { COLORS[0] })

    fun background(context: Context): Int = color(get(context).getInt(BG, 0))

    fun hasSource(context: Context): Boolean {
        val p = get(context)
        fun filled(key: String) = !p.getString(key, "").isNullOrBlank()
        return if (p.getString(TYPE, TYPE_M3U) == TYPE_XTREAM) {
            filled(HOST) && filled(USER) && filled(PASS)
        } else {
            filled(M3U)
        }
    }
}

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        val prefs = Prefs.get(this)
        val root = findViewById<View>(R.id.root)
        val group = findViewById<RadioGroup>(R.id.groupType)
        val panelM3u = findViewById<View>(R.id.panelM3u)
        val panelXtream = findViewById<View>(R.id.panelXtream)
        val m3u = findViewById<EditText>(R.id.edtM3u)
        val host = findViewById<EditText>(R.id.edtHost)
        val user = findViewById<EditText>(R.id.edtUser)
        val pass = findViewById<EditText>(R.id.edtPass)
        val city = findViewById<EditText>(R.id.edtCity)
        val spinner = findViewById<Spinner>(R.id.spinnerBg)

        fun showPanel(checkedId: Int) {
            val xtream = checkedId == R.id.radioXtream
            panelM3u.visibility = if (xtream) View.GONE else View.VISIBLE
            panelXtream.visibility = if (xtream) View.VISIBLE else View.GONE
        }
        group.setOnCheckedChangeListener { _, id -> showPanel(id) }

        spinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            resources.getStringArray(R.array.bg_names)
        )
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                root.setBackgroundColor(Prefs.color(position))
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        if (savedInstanceState == null) {
            m3u.setText(prefs.getString(Prefs.M3U, ""))
            host.setText(prefs.getString(Prefs.HOST, ""))
            user.setText(prefs.getString(Prefs.USER, ""))
            pass.setText(prefs.getString(Prefs.PASS, ""))
            city.setText(prefs.getString(Prefs.CITY, ""))
            spinner.setSelection(prefs.getInt(Prefs.BG, 0))
            group.check(
                if (prefs.getString(Prefs.TYPE, Prefs.TYPE_M3U) == Prefs.TYPE_XTREAM) R.id.radioXtream
                else R.id.radioM3u
            )
        }
        showPanel(group.checkedRadioButtonId)

        findViewById<Button>(R.id.btnSave).setOnClickListener {
            val xtream = group.checkedRadioButtonId == R.id.radioXtream
            prefs.edit()
                .putString(Prefs.TYPE, if (xtream) Prefs.TYPE_XTREAM else Prefs.TYPE_M3U)
                .putString(Prefs.M3U, m3u.text.toString().trim())
                .putString(Prefs.HOST, host.text.toString().trim())
                .putString(Prefs.USER, user.text.toString().trim())
                .putString(Prefs.PASS, pass.text.toString().trim())
                .putString(Prefs.CITY, city.text.toString().trim())
                .putInt(Prefs.BG, spinner.selectedItemPosition)
                .apply()
            // Background and city can be saved on their own, so only warn about the subscription.
            val message = if (Prefs.hasSource(this)) R.string.saved else R.string.fill_required
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
