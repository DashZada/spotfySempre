package br.davi.spotifysempre

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.text.Spannable
import android.text.SpannableString
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.math.sin

class MainActivity : Activity() {

    private val spotifyPkg = "com.spotify.music"
    private lateinit var prefs: SharedPreferences
    private val ui = Handler(Looper.getMainLooper())
    private var tab = 0

    private var seeking = false
    private var lastArt: Bitmap? = null
    private var artInit = false

    // views que atualizam sozinhas
    private var homeArt: ImageView? = null
    private var homeTitle: TextView? = null
    private var homeArtist: TextView? = null
    private var homePlay: TextView? = null
    private var pArt: ImageView? = null
    private var pTitle: TextView? = null
    private var pArtist: TextView? = null
    private var pSeek: SeekBar? = null
    private var pPos: TextView? = null
    private var pDur: TextView? = null
    private var pPlay: TextView? = null
    private val statusViews = mutableListOf<Pair<TextView, () -> Boolean>>()

    private val accents = intArrayOf(
        0xFF1ED760.toInt(), 0xFF2CD9C5.toInt(), 0xFF1E88E5.toInt(), 0xFF7C4DFF.toInt(),
        0xFFC03AC0.toInt(), 0xFFF44336.toInt(), 0xFFFF9800.toInt(), 0xFFFFC107.toInt()
    )

    // ---------- cores ----------
    private val isDark get() = prefs.getBoolean("dark", true)
    private val ac get() = prefs.getInt("accent", 0xFF1ED760.toInt())
    private val bgc get() = if (isDark) 0xFF0A0D0B.toInt() else 0xFFF4F7F4.toInt()
    private val cardc get() = if (isDark) 0xFF151B17.toInt() else 0xFFFFFFFF.toInt()
    private val fg get() = if (isDark) 0xFFFFFFFF.toInt() else 0xFF101411.toInt()
    private val sub get() = if (isDark) 0xFF9BA59E.toInt() else 0xFF5A665E.toInt()
    private val onAccent = 0xFF04110A.toInt()

    private val poll = object : Runnable {
        override fun run() {
            refreshPlayer()
            refreshStatus()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("cfg", Context.MODE_PRIVATE)
        rebuild()
    }

    override fun onResume() {
        super.onResume()
        ui.removeCallbacks(poll)
        ui.post(poll)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(poll)
    }

    // ---------- utilidades ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun blend(a: Int, b: Int, t: Float): Int {
        val r = (Color.red(a) * (1 - t) + Color.red(b) * t).toInt()
        val g = (Color.green(a) * (1 - t) + Color.green(b) * t).toInt()
        val bl = (Color.blue(a) * (1 - t) + Color.blue(b) * t).toInt()
        return Color.rgb(r, g, bl)
    }

    private fun roundBg(color: Int, radiusDp: Int, stroke: Int? = null, strokeDp: Int = 0): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) d.setStroke(dp(strokeDp), stroke)
        return d
    }

    private fun hbox() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun vbox() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun tv(text: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    private fun oneLine(t: TextView): TextView {
        t.maxLines = 1
        t.ellipsize = TextUtils.TruncateAt.END
        return t
    }

    private fun LinearLayout.put(
        v: View, w: Int = -1, h: Int = -2, topDp: Int = 0, gravity: Int = Gravity.NO_GRAVITY
    ) {
        val lp = LinearLayout.LayoutParams(w, h)
        lp.topMargin = dp(topDp)
        lp.gravity = gravity
        addView(v, lp)
    }

    private fun page(block: LinearLayout.() -> Unit): View {
        val col = vbox()
        col.setPadding(dp(20), dp(16), dp(20), dp(24))
        col.block()
        val sv = ScrollView(this)
        sv.isFillViewport = true
        sv.addView(col, ViewGroup.LayoutParams(-1, -2))
        return sv
    }

    private fun roundedImage(radiusDp: Int): ImageView {
        val iv = ImageView(this)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        val r = dp(radiusDp).toFloat()
        iv.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, r)
            }
        }
        iv.clipToOutline = true
        return iv
    }

    private fun circleButton(label: String, sp: Float, onClick: () -> Unit): TextView {
        val t = tv(label, sp, onAccent)
        t.gravity = Gravity.CENTER
        val d = GradientDrawable()
        d.shape = GradientDrawable.OVAL
        d.setColor(ac)
        t.background = d
        t.setOnClickListener { onClick() }
        return t
    }

    private fun iconBtn(label: String, onClick: () -> Unit): TextView {
        val t = tv(label, 28f, fg)
        t.gravity = Gravity.CENTER
        t.setOnClickListener { onClick() }
        return t
    }

    private fun filledButton(label: String, onClick: () -> Unit): TextView {
        val t = tv(label, 16f, onAccent, true)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(16), dp(14), dp(16), dp(14))
        t.background = roundBg(ac, 28)
        t.setOnClickListener { onClick() }
        return t
    }

    private fun choice(label: String, selected: Boolean, onClick: () -> Unit): TextView {
        val t = tv(label, 14f, if (selected) ac else fg)
        t.gravity = Gravity.CENTER
        t.background = roundBg(
            if (selected) blend(cardc, ac, 0.18f) else cardc, 14,
            if (selected) ac else null, 2
        )
        t.setOnClickListener { onClick() }
        return t
    }

    private fun tint(sw: Switch) {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = ColorStateList(states, intArrayOf(ac, sub))
        sw.trackTintList = ColorStateList(
            states, intArrayOf(blend(cardc, ac, 0.45f), blend(cardc, sub, 0.35f))
        )
    }

    private fun switchRow(label: String, key: String, def: Boolean): View {
        val row = hbox()
        row.setPadding(dp(16), dp(12), dp(16), dp(12))
        row.background = roundBg(cardc, 14)
        row.addView(tv(label, 15f, fg), LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Switch(this)
        sw.isChecked = prefs.getBoolean(key, def)
        tint(sw)
        sw.setOnCheckedChangeListener { _, c -> prefs.edit().putBoolean(key, c).apply() }
        row.addView(sw)
        return row
    }

    private fun statusRow(label: String, check: () -> Boolean, onClick: () -> Unit): View {
        val row = hbox()
        row.setPadding(dp(16), dp(14), dp(16), dp(14))
        row.background = roundBg(cardc, 14)
        row.setOnClickListener { onClick() }
        row.addView(tv(label, 15f, fg), LinearLayout.LayoutParams(0, -2, 1f))
        val mark = tv("", 16f, fg)
        row.addView(mark)
        statusViews.add(Pair(mark, check))
        return row
    }

    private fun fmt(ms: Long): String {
        val s = if (ms < 0) 0 else ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }

    // ---------- Spotify ----------

    private fun controller(): MediaController? = try {
        val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        msm.getActiveSessions(ComponentName(this, KeepAliveListener::class.java))
            .firstOrNull { it.packageName == spotifyPkg }
    } catch (e: SecurityException) {
        null
    }

    private fun needSpotify() {
        Toast.makeText(this, "Abra o Spotify e toque uma música", Toast.LENGTH_SHORT).show()
    }

    private fun togglePlay() {
        val c = controller()
        if (c == null) {
            needSpotify()
            return
        }
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) {
            c.transportControls.pause()
        } else {
            c.transportControls.play()
        }
        ui.postDelayed({ refreshPlayer() }, 400)
    }

    private fun skip(next: Boolean) {
        val c = controller()
        if (c == null) {
            needSpotify()
            return
        }
        if (next) c.transportControls.skipToNext() else c.transportControls.skipToPrevious()
        ui.postDelayed({ refreshPlayer() }, 500)
    }

    private fun openSpotify() {
        val i = packageManager.getLaunchIntentForPackage(spotifyPkg)
        if (i != null) startActivity(i)
        else Toast.makeText(this, "Spotify não encontrado", Toast.LENGTH_SHORT).show()
    }

    private fun notifEnabled() =
        Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
            ?.contains(packageName) == true

    private fun batteryOk() =
        (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)

    private fun openNotifSettings() {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    private fun openBattery() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    // ---------- atualização ao vivo ----------

    private fun refreshStatus() {
        for ((v, check) in statusViews) v.text = if (check()) "✅" else "❌"
    }

    private fun refreshPlayer() {
        val c = controller()
        val md = c?.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "Nada tocando"
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: (if (c == null) "Abra o Spotify e toque uma música" else "")
        val art: Bitmap? = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val st = c?.playbackState
        val playing = st?.state == PlaybackState.STATE_PLAYING
        val dur = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        var pos = st?.position ?: 0L
        if (playing && st != null) {
            pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        }
        if (dur > 0 && pos > dur) pos = dur
        if (pos < 0) pos = 0

        homeTitle?.text = title
        homeArtist?.text = artist
        pTitle?.text = title
        pArtist?.text = artist

        val icon = if (playing) "⏸" else "▶"
        homePlay?.text = icon
        pPlay?.text = icon

        if (art !== lastArt || !artInit) {
            artInit = true
            lastArt = art
            for (iv in listOf(homeArt, pArt)) {
                if (art != null) iv?.setImageBitmap(art) else iv?.setImageResource(R.drawable.logo)
            }
        }

        val s = pSeek
        if (s != null) {
            s.max = if (dur > 0) dur.toInt() else 1
            s.isEnabled = dur > 0
            if (!seeking) {
                s.progress = if (dur > 0) pos.toInt() else 0
                pPos?.text = fmt(pos)
            }
        }
        pDur?.text = fmt(dur)
    }

    // ---------- montagem da tela ----------

    private fun applySystemBars() {
        window.statusBarColor = bgc
        window.navigationBarColor = cardc
        var f = window.decorView.systemUiVisibility
        val light = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        f = if (isDark) (f and light.inv()) else (f or light)
        window.decorView.systemUiVisibility = f
    }

    private fun bgDrawable(): Drawable = when (prefs.getInt("bg", 1)) {
        1 -> GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(blend(bgc, ac, if (isDark) 0.28f else 0.22f), bgc)
        )
        else -> ColorDrawable(bgc)
    }

    private fun rebuild() {
        homeArt = null; homeTitle = null; homeArtist = null; homePlay = null
        pArt = null; pTitle = null; pArtist = null; pSeek = null
        pPos = null; pDur = null; pPlay = null
        statusViews.clear()
        lastArt = null
        artInit = false
        applySystemBars()

        val root = FrameLayout(this)
        root.background = bgDrawable()
        if (prefs.getInt("bg", 1) == 2) {
            val lp = FrameLayout.LayoutParams(-1, dp(240), Gravity.BOTTOM)
            lp.bottomMargin = dp(64)
            root.addView(WaveView(this, ac), lp)
        }

        val col = vbox()
        val content = FrameLayout(this)
        col.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        col.addView(buildNav(), LinearLayout.LayoutParams(-1, dp(64)))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        val pageView = when (tab) {
            0 -> buildHome()
            1 -> buildPlayer()
            else -> buildSettings()
        }
        content.addView(pageView, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        refreshPlayer()
        refreshStatus()
    }

    private fun buildNav(): View {
        val nav = hbox()
        nav.setBackgroundColor(cardc)
        val items = listOf("⌂" to "Início", "♪" to "Tocando", "⚙" to "Config.")
        items.forEachIndexed { i, item ->
            val box = vbox()
            box.gravity = Gravity.CENTER
            box.setOnClickListener {
                if (tab != i) {
                    tab = i
                    rebuild()
                }
            }
            val color = if (tab == i) ac else sub
            val sym = tv(item.first, 20f, color)
            sym.gravity = Gravity.CENTER
            val lbl = tv(item.second, 11f, color)
            lbl.gravity = Gravity.CENTER
            box.addView(sym)
            box.addView(lbl)
            nav.addView(box, LinearLayout.LayoutParams(0, -1, 1f))
        }
        return nav
    }

    private fun buildHome(): View = page {
        val head = hbox()
        val logo = ImageView(this@MainActivity)
        logo.setImageResource(R.drawable.logo)
        head.addView(logo, LinearLayout.LayoutParams(dp(52), dp(52)))
        val brand = TextView(this@MainActivity)
        val s = SpannableString("Spotify Sempre ∞")
        s.setSpan(ForegroundColorSpan(ac), s.length - 1, s.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        brand.text = s
        brand.textSize = 22f
        brand.setTextColor(fg)
        brand.typeface = Typeface.DEFAULT_BOLD
        val blp = LinearLayout.LayoutParams(-2, -2)
        blp.leftMargin = dp(12)
        head.addView(brand, blp)
        put(head)

        put(tv("Continue ouvindo", 18f, fg, true), topDp = 24)

        val cardRow = hbox()
        cardRow.setPadding(dp(12), dp(12), dp(12), dp(12))
        cardRow.background = roundBg(cardc, 16)
        homeArt = roundedImage(12)
        cardRow.addView(homeArt, LinearLayout.LayoutParams(dp(56), dp(56)))
        val info = vbox()
        homeTitle = oneLine(tv("Nada tocando", 16f, fg, true))
        homeArtist = oneLine(tv("", 13f, sub))
        info.addView(homeTitle)
        info.addView(homeArtist)
        val ilp = LinearLayout.LayoutParams(0, -2, 1f)
        ilp.leftMargin = dp(12)
        ilp.rightMargin = dp(8)
        cardRow.addView(info, ilp)
        homePlay = circleButton("▶", 18f) { togglePlay() }
        cardRow.addView(homePlay, LinearLayout.LayoutParams(dp(44), dp(44)))
        cardRow.setOnClickListener {
            tab = 1
            rebuild()
        }
        put(cardRow, topDp = 10)

        put(tv("Situação", 18f, fg, true), topDp = 24)
        put(statusRow("Acesso às notificações", { notifEnabled() }) { openNotifSettings() }, topDp = 10)
        put(statusRow("Bateria liberada", { batteryOk() }) { openBattery() }, topDp = 8)
        put(filledButton("Abrir Spotify") { openSpotify() }, topDp = 20)

        put(
            tv(
                "Como funciona:\n" +
                    "• Tirou o fone (ou a bateria dele acabou): o volume vai a 0 e o Spotify volta a tocar.\n" +
                    "• Abriu TikTok, áudio do WhatsApp etc.: quando o outro áudio acabar, o Spotify volta sozinho.\n" +
                    "• Se você pausar o Spotify manualmente, o app não mexe.",
                13f, sub
            ),
            topDp = 20
        )
    }

    private fun buildPlayer(): View = page {
        val top = tv("Tocando do Spotify", 14f, sub)
        top.gravity = Gravity.CENTER
        put(top)

        val side = minOf(resources.displayMetrics.widthPixels - dp(64), dp(320))
        pArt = roundedImage(24)
        put(pArt!!, w = side, h = side, topDp = 20, gravity = Gravity.CENTER_HORIZONTAL)

        pTitle = oneLine(tv("Nada tocando", 22f, fg, true))
        pArtist = oneLine(tv("", 16f, sub))
        put(pTitle!!, topDp = 24)
        put(pArtist!!, topDp = 2)

        val seek = SeekBar(this@MainActivity)
        seek.progressTintList = ColorStateList.valueOf(ac)
        seek.thumbTintList = ColorStateList.valueOf(ac)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) pPos?.text = fmt(p.toLong())
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                seeking = true
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                seeking = false
                controller()?.transportControls?.seekTo((sb?.progress ?: 0).toLong())
            }
        })
        pSeek = seek
        put(seek, topDp = 16)

        val times = hbox()
        pPos = tv("0:00", 12f, sub)
        pDur = tv("0:00", 12f, sub)
        times.addView(pPos, LinearLayout.LayoutParams(0, -2, 1f))
        times.addView(pDur)
        put(times)

        val controls = hbox()
        controls.gravity = Gravity.CENTER
        val inf = tv("∞", 30f, if (prefs.getBoolean("on", true)) ac else sub, true)
        inf.gravity = Gravity.CENTER
        inf.setOnClickListener {
            val n = !prefs.getBoolean("on", true)
            prefs.edit().putBoolean("on", n).apply()
            inf.setTextColor(if (n) ac else sub)
            Toast.makeText(
                this@MainActivity,
                if (n) "Sempre tocando: ligado" else "Sempre tocando: desligado",
                Toast.LENGTH_SHORT
            ).show()
        }
        controls.addView(inf, LinearLayout.LayoutParams(0, dp(72), 1f))
        controls.addView(iconBtn("⏮") { skip(false) }, LinearLayout.LayoutParams(0, dp(72), 1f))
        pPlay = circleButton("▶", 30f) { togglePlay() }
        controls.addView(pPlay, LinearLayout.LayoutParams(dp(72), dp(72)))
        controls.addView(iconBtn("⏭") { skip(true) }, LinearLayout.LayoutParams(0, dp(72), 1f))
        controls.addView(iconBtn("↗") { openSpotify() }, LinearLayout.LayoutParams(0, dp(72), 1f))
        put(controls, topDp = 16)
    }

    private fun buildSettings(): View = page {
        put(tv("Aparência", 24f, fg, true))

        put(tv("Tema", 16f, fg, true), topDp = 20)
        val themeRow = hbox()
        val l1 = LinearLayout.LayoutParams(0, dp(48), 1f)
        l1.rightMargin = dp(8)
        themeRow.addView(choice("☀  Claro", !isDark) {
            prefs.edit().putBoolean("dark", false).apply()
            rebuild()
        }, l1)
        themeRow.addView(choice("☾  Escuro", isDark) {
            prefs.edit().putBoolean("dark", true).apply()
            rebuild()
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        put(themeRow, topDp = 8)

        put(tv("Cor de destaque", 16f, fg, true), topDp = 20)
        val colorsRow = hbox()
        for (c in accents) {
            val dot = View(this@MainActivity)
            val d = GradientDrawable()
            d.shape = GradientDrawable.OVAL
            d.setColor(c)
            if (c == ac) d.setStroke(dp(3), fg)
            dot.background = d
            dot.setOnClickListener {
                prefs.edit().putInt("accent", c).apply()
                rebuild()
            }
            val dlp = LinearLayout.LayoutParams(dp(40), dp(40))
            dlp.rightMargin = dp(10)
            colorsRow.addView(dot, dlp)
        }
        val hs = HorizontalScrollView(this@MainActivity)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(colorsRow)
        put(hs, topDp = 10)

        put(tv("Estilo do fundo", 16f, fg, true), topDp = 20)
        val bgRow = hbox()
        val cur = prefs.getInt("bg", 1)
        val names = listOf("Sólido", "Degradê", "Ondas")
        for (i in names.indices) {
            val lp = LinearLayout.LayoutParams(0, dp(48), 1f)
            if (i < names.size - 1) lp.rightMargin = dp(8)
            bgRow.addView(choice(names[i], cur == i) {
                prefs.edit().putInt("bg", i).apply()
                rebuild()
            }, lp)
        }
        put(bgRow, topDp = 8)

        put(tv("Outras opções", 16f, fg, true), topDp = 20)
        put(switchRow("Reprodução infinita (sempre tocando)", "on", true), topDp = 8)
        put(switchRow("Sem fone: volume zero", "mute", true), topDp = 8)
        put(statusRow("Acesso às notificações", { notifEnabled() }) { openNotifSettings() }, topDp = 8)
        put(statusRow("Bateria liberada", { batteryOk() }) { openBattery() }, topDp = 8)
    }
}

/** Ondinhas decorativas do fundo "Ondas". */
class WaveView(ctx: Context, private val col: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        for (i in 0..1) {
            p.style = Paint.Style.FILL
            p.color = col
            p.alpha = if (i == 0) 60 else 35
            path.reset()
            val base = h * (0.55f + 0.18f * i)
            val amp = h * 0.10f
            path.moveTo(0f, h)
            path.lineTo(0f, base)
            var x = 0f
            while (x <= w) {
                val y = base + (amp * sin(x / w * 2.0 * Math.PI * (1.2 + i * 0.6) + i)).toFloat()
                path.lineTo(x, y)
                x += 8f
            }
            path.lineTo(w, h)
            path.close()
            canvas.drawPath(path, p)
        }
    }
}
