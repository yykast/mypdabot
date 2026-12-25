package com.example.stalkerpda

import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

internal fun MainActivity.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

internal fun MainActivity.pdaBox(fillHex: String, borderHex: String = "#3C4844", radiusDp: Int = 5): Drawable =
    GradientDrawable().apply {
        setColor(Color.parseColor(fillHex))
        setStroke(dp(1), Color.parseColor(borderHex))
        cornerRadius = dp(radiusDp).toFloat()
    }

internal fun MainActivity.pdaParallelogram(fillHex: String, borderHex: String, active: Boolean, slantDp: Int = 8): Drawable {
    return object : Drawable() {
        private val fillP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(fillHex) }
        private val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = if (active) dp(2).toFloat() else dp(1).toFloat()
            color = Color.parseColor(borderHex)
        }
        private val path = Path()
        override fun draw(canvas: Canvas) {
            val b = bounds
            val sl = dp(slantDp).toFloat()
            val pad = dp(1).toFloat()
            path.reset()
            path.moveTo(b.left + pad + sl, b.top + pad)
            path.lineTo(b.right - pad, b.top + pad)
            path.lineTo(b.right - pad - sl, b.bottom - pad)
            path.lineTo(b.left + pad, b.bottom - pad)
            path.close()
            canvas.drawPath(path, fillP)
            canvas.drawPath(path, strokeP)
        }
        override fun setAlpha(alpha: Int) { fillP.alpha = alpha; strokeP.alpha = alpha }
        override fun setColorFilter(cf: ColorFilter?) { fillP.colorFilter = cf; strokeP.colorFilter = cf }
        @Suppress("DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}

internal fun MainActivity.pdaSlantedTab(fillHex: String, borderHex: String, active: Boolean): Drawable =
    pdaParallelogram(fillHex, borderHex, active, slantDp = 7)

internal fun MainActivity.buildPdaShellUi() {
    rootContainer = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.parseColor("#121615"))
    }

    val navBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setBackgroundColor(Color.parseColor("#0E1211"))
        setPadding(dp(4), dp(4), dp(4), dp(4))
    }

    rootContainer.setOnApplyWindowInsetsListener { v, insets ->
        val top = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.statusBars()).top
        else @Suppress("DEPRECATION") insets.systemWindowInsetTop
        val navB = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.navigationBars()).bottom
        else @Suppress("DEPRECATION") insets.systemWindowInsetBottom
        val imeB = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.ime()).bottom
        else @Suppress("DEPRECATION") insets.systemWindowInsetBottom
        val imeOpen = imeB > navB + dp(40)
        if (isLandscapePda) {
            v.setPadding(0, top, 0, if (imeOpen) imeB else navB)
        } else {
            v.setPadding(0, top, 0, if (imeOpen) imeB else 0)
            navBar.visibility = if (imeOpen) View.GONE else View.VISIBLE
            navBar.setPadding(dp(4), dp(4), dp(4), navB + dp(4))
        }
        insets
    }

    val header = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.parseColor("#181E1C"))
        setPadding(dp(8), dp(5), dp(8), dp(5))
    }

    val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    tvHeaderCall = TextView(this).apply {
        text = "[ СТАЛКЕР ]"
        setTextColor(Color.parseColor("#DCE3DF"))
        textSize = 12.5f
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    tvHeaderSub = TextView(this).apply {
        text = "Одиночки • Новичок"
        setTextColor(Color.parseColor("#86948E"))
        textSize = 9.5f
        typeface = Typeface.MONOSPACE
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    titleCol.addView(tvHeaderCall)
    titleCol.addView(tvHeaderSub)
    header.addView(titleCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

    btnNetToggle = Button(this).apply {
        text = "🌐 СЕТЬ"
        textSize = 9.5f
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#101413"))
        background = pdaParallelogram("#7FB069", "#7FB069", true, 6)
        setPadding(dp(10), dp(4), dp(10), dp(4))
        setOnClickListener { nostr?.toggle() }
        setOnLongClickListener {
            showNetworkAndMeshDialog()
            true
        }
    }
    header.addView(btnNetToggle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
        marginEnd = dp(4)
    })
    btnMuteToggle = TextView(this).apply {
        text = "🔊"
        textSize = 14f
        background = pdaBox("#252E2B", "#3C4844", 4)
        setPadding(dp(6), dp(3), dp(6), dp(3))
        setOnClickListener {
            val on = pdaService?.sound?.toggleQuickMute() ?: true
            text = if (on) "🔊" else "🔇"
            refreshAllPdaUi()
        }
    }
    header.addView(btnMuteToggle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
        marginEnd = dp(4)
    })

    val btnSettings = TextView(this).apply {
        text = "⚙"
        textSize = 15f
        background = pdaBox("#252E2B", "#3C4844", 4)
        setPadding(dp(6), dp(3), dp(6), dp(3))
        setOnClickListener { showTerminalSettingsDialog() }
    }
    header.addView(btnSettings, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
        marginEnd = dp(4)
    })

    val btnRotate = TextView(this).apply {
        text = "🔄"
        textSize = 15f
        background = pdaBox("#252E2B", "#3C4844", 4)
        setPadding(dp(6), dp(3), dp(6), dp(3))
        setOnClickListener { toggleOrientation() }
    }
    header.addView(btnRotate)
    rootContainer.addView(header)

    tabButtons.clear()
    val titles = listOf("РАДАР", "СЕТЬ", "ЗАДАЧИ", "ВИКИ", "ДОСЬЕ", "АДМИН")
    titles.forEachIndexed { idx, label ->
        val tv = TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(4), dp(8), dp(4), dp(8))
            if (idx == 5) visibility = View.GONE
            setOnClickListener { switchPdaTab(idx) }
        }
        tabButtons.add(tv)
        navBar.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    if (isLandscapePda) {
        rootContainer.addView(navBar)
    }

    tvEmissionBanner = TextView(this).apply {
        visibility = View.GONE
        textSize = 11f
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setBackgroundColor(Color.parseColor("#B71C1C"))
        setPadding(dp(8), dp(5), dp(8), dp(5))
    }
    rootContainer.addView(tvEmissionBanner)

    val hackBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.parseColor("#3E2723"))
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }
    tvHackBanner = TextView(this).apply {
        visibility = View.GONE
        textSize = 10.5f
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#FFCC80"))
    }
    btnAbortHack = Button(this).apply {
        visibility = View.GONE
        text = "СБРОС"
        textSize = 10f
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setTextColor(Color.WHITE)
        background = pdaParallelogram("#C62828", "#FF5252", true, 6)
        setPadding(dp(12), dp(3), dp(12), dp(3))
        setOnClickListener { zone?.abortActiveHack(true) }
    }
    hackBar.addView(tvHackBanner, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    hackBar.addView(btnAbortHack)
    rootContainer.addView(hackBar)

    pageViews.clear()
    pageViews.add(buildRadarAndMapPage())
    pageViews.add(buildNetworkPage())
    pageViews.add(buildQuestsPage())
    pageViews.add(buildWikiPage())
    pageViews.add(buildProfileAndWalletPage())
    pageViews.add(buildAdminPage())

    val centerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val ledStrip = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(Color.parseColor("#161B1A"))
        setPadding(dp(4), dp(12), dp(4), dp(12))
    }
    ledNet = View(this).apply { background = pdaBox("#2B3632", "#3C4844", 2) }
    ledZone = View(this).apply { background = pdaBox("#2B3632", "#3C4844", 2) }
    ledAlert = View(this).apply { background = pdaBox("#2B3632", "#3C4844", 2) }
    ledStrip.addView(ledNet, LinearLayout.LayoutParams(dp(7), dp(32)).apply { bottomMargin = dp(8) })
    ledStrip.addView(ledZone, LinearLayout.LayoutParams(dp(7), dp(32)).apply { bottomMargin = dp(8) })
    ledStrip.addView(ledAlert, LinearLayout.LayoutParams(dp(7), dp(32)))
    centerRow.addView(ledStrip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))

    val pagesHost = FrameLayout(this)
    for (p in pageViews) {
        p.visibility = View.GONE
        pagesHost.addView(p, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }
    centerRow.addView(pagesHost, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
    rootContainer.addView(centerRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

    if (!isLandscapePda) {
        rootContainer.addView(navBar)
    }

    setContentView(rootContainer)
    switchPdaTab(0)
}
internal fun MainActivity.showNetworkAndMeshDialog() {
    val m = mesh
    val status = if (m?.isMeshActive == true) {
        "🟢 Локальный Wi-Fi Mesh: ВКЛ (узлов рядом: ${m.nearbyPeersCount})"
    } else {
        "🔴 Локальный Wi-Fi Mesh: ВЫКЛ"
    }
    AlertDialog.Builder(this)
        .setTitle("Локальная радиосеть (Wi-Fi Mesh)")
        .setMessage("$status\n\nРелеи Nostr:\n${nostr?.connectedUrlsList()?.joinToString("\n") ?: ""}\n\nРаботает без интернета через любой Wi-Fi роутер...")        .setPositiveButton(if (m?.isMeshActive == true) "Отключить Mesh" else "Включить Mesh") { _, _ ->
            if (m?.isMeshActive == true) m.stop() else m?.start()
            refreshAllPdaUi()
        }
        .setNegativeButton("Закрыть", null)
        .show()
}
