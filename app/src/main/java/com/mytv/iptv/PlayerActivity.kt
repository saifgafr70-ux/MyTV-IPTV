package com.mytv.iptv

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import java.util.concurrent.Executors

class PlayerActivity : AppCompatActivity() {

    private val executor = Executors.newSingleThreadExecutor()
    private var player: ExoPlayer? = null

    private lateinit var playerView: PlayerView
    private lateinit var panel: View
    private lateinit var btnList: Button
    private lateinit var list: ListView
    private lateinit var progress: ProgressBar
    private lateinit var status: TextView
    private lateinit var adapter: ArrayAdapter<Channel>

    private var allChannels: List<Channel> = emptyList()
    private var current: Channel? = null
    private var usingFallback = false
    private var retries = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_player)

        playerView = findViewById(R.id.playerView)
        panel = findViewById(R.id.panel)
        btnList = findViewById(R.id.btnList)
        list = findViewById(R.id.listChannels)
        progress = findViewById(R.id.progress)
        status = findViewById(R.id.txtStatus)
        val search = findViewById<EditText>(R.id.edtSearch)

        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, ArrayList<Channel>())
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            adapter.getItem(position)?.let {
                // Picking the channel already on screen just closes the list.
                if (it == current && player?.playerError == null) hidePanel() else play(it)
            }
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = showChannels(s?.toString().orEmpty())
        })

        playerView.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { visibility ->
                btnList.visibility = if (panel.visibility == View.VISIBLE) View.GONE else visibility
            }
        )
        btnList.setOnClickListener { showPanel() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (current != null && panel.visibility != View.VISIBLE) showPanel() else finish()
            }
        })

        loadChannels()
    }

    private fun loadChannels() {
        progress.visibility = View.VISIBLE
        showStatus(getString(R.string.loading_channels))
        val appContext = applicationContext
        executor.execute {
            val result = runCatching { Playlist.load(appContext) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                progress.visibility = View.GONE
                result.onSuccess {
                    allChannels = it
                    showChannels("")
                    if (it.isEmpty()) showStatus(getString(R.string.no_channels)) else showStatus(null)
                    list.requestFocus()
                }.onFailure {
                    // Error messages may contain the URL with the password, so hide it.
                    val reason = it.message?.takeIf { m -> m.startsWith("HTTP") } ?: it.javaClass.simpleName
                    showStatus(getString(R.string.load_error, reason))
                }
            }
        }
    }

    private fun showChannels(query: String) {
        adapter.clear()
        adapter.addAll(allChannels.filter { it.name.contains(query.trim(), ignoreCase = true) })
    }

    private fun showStatus(text: String?) {
        status.text = text
        status.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    private fun showPanel() {
        playerView.hideController()
        panel.visibility = View.VISIBLE
        btnList.visibility = View.GONE
        list.requestFocus()
    }

    private fun hidePanel() {
        panel.visibility = View.GONE
        playerView.requestFocus()
    }

    private fun play(channel: Channel) {
        current = channel
        usingFallback = false
        retries = 0
        hidePanel()
        showStatus(null)
        start(channel.url, null)
    }

    private fun start(url: String, mimeType: String?) {
        val exo = player ?: return
        val item = MediaItem.Builder().setUri(url)
        if (mimeType != null) item.setMimeType(mimeType)
        exo.setMediaItem(item.build())
        exo.prepare()
        exo.playWhenReady = true
    }

    private fun createPlayer() {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15000, // minBuffer
                50000, // maxBuffer
                2500,  // bufferForPlayback
                5000   // bufferForPlaybackAfterRebuffer
            )
            .build()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(Net.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)

        val exo = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(http))
            .build()

        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    retries = 0
                    showStatus(null)
                }
            }

            override fun onPlayerError(error: PlaybackException) = handleError(error)
        })
        playerView.player = exo
        player = exo
    }

    private fun handleError(error: PlaybackException) {
        val exo = player ?: return
        val channel = current ?: return
        when {
            error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                exo.seekToDefaultPosition()
                exo.prepare()
            }
            !usingFallback -> {
                usingFallback = true
                // Xtream: try .ts. M3U links without an extension: try HLS.
                val fallback = channel.fallbackUrl
                if (fallback != null) start(fallback, null) else start(channel.url, MimeTypes.APPLICATION_M3U8)
            }
            retries < 3 -> {
                retries++
                usingFallback = false
                playerView.postDelayed({
                    if (current == channel) start(channel.url, null)
                }, 2000L * retries)
            }
            else -> {
                showStatus(getString(R.string.play_error, error.errorCodeName))
                showPanel()
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // TV remote: the Menu key opens the channel list while watching.
        if (keyCode == KeyEvent.KEYCODE_MENU && panel.visibility != View.VISIBLE) {
            showPanel()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStart() {
        super.onStart()
        createPlayer()
        current?.let {
            usingFallback = false
            retries = 0
            start(it.url, null)
        }
    }

    override fun onStop() {
        playerView.player = null
        player?.release()
        player = null
        super.onStop()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
