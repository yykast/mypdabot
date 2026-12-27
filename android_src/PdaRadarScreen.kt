package com.example.stalkerpda

import android.app.AlertDialog
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import org.osmdroid.tileprovider.modules.SqlTileWriter
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import org.osmdroid.views.overlay.Polygon
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.tan

private var mapFollowMe = false
private var pinDistFilterMeters = 0f
private var pinGroupFilterMode = "ALL"

private fun pdaDarkMapFilter(): ColorMatrixColorFilter {
    val inv = floatArrayOf(
        -0.88f, 0f, 0f, 0f, 232f,
        0f, -0.85f, 0f, 0f, 238f,
        0f, 0f, -0.90f, 0f, 230f,
        0f, 0f, 0f, 1f, 0f
    )
    return ColorMatrixColorFilter(ColorMatrix(inv))
}

internal fun MainActivity.switchPdaTab(idx: Int) {
    currentTab = idx.coerceIn(0, 5)
    pageViews.forEachIndexed { i, v ->
        v.visibility = if (i == currentTab) View.VISIBLE else View.GONE
    }
    tabButtons.forEachIndexed { i, tv ->
        val act = (i == currentTab)
        tv.background = pdaSlantedTab(
            if (act) "#CFAF70" else "#181E1C",
            if (act) "#CFAF70" else "#3C4844",
            act
        )
        tv.setTextColor(Color.parseColor(if (act) "#101413" else "#DCE3DF"))
    }
    refreshAllPdaUi()
}

internal fun MainActivity.refreshAllPdaUi() {
    val z = zone ?: return
    val n = nostr
    val fac = Faction.fromId(z.myFactionId)
    val st = StalkerStatus.fromId(z.myStatusId)

    tvHeaderCall.text = "[ ${z.myCallsign} ]"
    tvHeaderSub.text = "${fac.title} • ${z.myRankTitle()} • ${st.label}"

    val muted = pdaService?.sound?.isMuted() == true
    btnMuteToggle.text = if (muted) "🔇" else "🔊"
    val totalUnread = z.contacts.values.sumOf { it.unreadCount } + z.channelUnread.values.sum()
    if (tabButtons.size > 1) {
        tabButtons[1].text = if (totalUnread > 0) "СЕТЬ ($totalUnread)" else "СЕТЬ"
    }

    val netOn = n?.isConnected == true
    val netWait = n?.isConnecting == true
    val meshOn = mesh?.isMeshActive == true
    val meshPeers = mesh?.nearbyPeersCount ?: 0
    btnNetToggle.text = when {
        netOn -> "🌐 СЕТЬ${if (meshPeers > 0) " +$meshPeers" else ""}"
        netWait -> "🌐 ..."
        meshOn -> "📡 MESH ($meshPeers)"
        else -> "🌐 ОФЛАЙН"
    }
    btnNetToggle.background = pdaParallelogram(
        when {
            netOn -> "#7FB069"
            netWait -> "#D49B35"
            meshOn -> "#2E5A44"
            else -> "#252E2B"
        },
        if (meshOn && !netOn) "#7FB069" else "#3C4844",
        netOn || netWait || meshOn,
        6
    )
    btnNetToggle.setTextColor(Color.parseColor(if (netOn || netWait) "#101413" else "#DCE3DF"))

    val blinkPhase = ((System.currentTimeMillis() / 1000L) % 2L) == 0L
    ledNet.background = pdaBox(
        when {
            netOn -> "#7FB069"
            meshOn -> "#4FC3F7"
            netWait -> if (blinkPhase) "#D49B35" else "#2B3632"
            else -> "#2B3632"
        },
        "#3C4844",
        2
    )
    ledZone.background = pdaBox(
        if (z.hasGps) "#7FB069" else if (blinkPhase) "#CFAF70" else "#2B3632",
        "#3C4844",
        2
    )
    ledAlert.background = pdaBox(
        if (z.emissionPhase != EmissionPhase.CALM || z.activeHack != null) {
            if (blinkPhase) "#C62828" else "#4A1818"
        } else "#2B3632",
        "#3C4844",
        2
    )

    if (tabButtons.size > 5) {
        tabButtons[5].visibility = if (n?.isLocalUserAdmin() == true) View.VISIBLE else View.GONE
    }

    if (z.emissionPhase != EmissionPhase.CALM) {
        tvEmissionBanner.visibility = View.VISIBLE
        val isPeak = z.emissionPhase == EmissionPhase.ACTIVE
        val flash = ((System.currentTimeMillis() / 400L) % 2L) == 0L
        val bgHex = when {
            isPeak && flash -> "#D32F2F"
            isPeak -> "#7B1818"
            z.emissionPhase == EmissionPhase.WARNING && flash -> "#D49B35"
            z.emissionPhase == EmissionPhase.WARNING -> "#6E5019"
            else -> "#2E5A44"
        }
        tvEmissionBanner.background = pdaBox(bgHex, if (isPeak) "#FF8A80" else "#CFAF70", 4)
        tvEmissionBanner.setTextColor(if (z.emissionPhase == EmissionPhase.WARNING && flash) Color.parseColor("#101413") else Color.WHITE)
        tvEmissionBanner.text = "☢ ${z.emissionPhase.title} (${z.emissionSecondsLeft}с)"
    } else {
        tvEmissionBanner.visibility = View.GONE
    }

    val hack = z.activeHack
    if (hack != null) {
        tvHackBanner.visibility = View.VISIBLE
        btnAbortHack.visibility = View.VISIBLE
        tvHackBanner.text = if (hack.isAttacker) {
            "⚡ ВЗЛОМ КПК ${hack.peerCall}: ${hack.secondsLeft}с..."
        } else {
            "⚠️ ВАШ КПК ВЗЛАМЫВАЕТ ${hack.peerCall}: ${hack.secondsLeft}с!"
        }
    } else {
        tvHackBanner.visibility = View.GONE
        btnAbortHack.visibility = View.GONE
    }

    when (currentTab) {
        0 -> refreshRadarAndMapTab()
        1 -> refreshNetworkTab()
        2 -> refreshQuestsTab()
        3 -> refreshWikiTab()
        4 -> refreshProfileTab()
        5 -> refreshAdminTab()
    }
}
internal fun MainActivity.buildRadarAndMapPage(): LinearLayout {
    val root = LinearLayout(this).apply {
        orientation = if (isLandscapePda) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        setPadding(dp(6), dp(6), dp(6), dp(6))
    }

    val leftCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    val topCtrl = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = pdaBox("#181E1C", "#3C4844", 4)
        setPadding(dp(6), dp(4), dp(6), dp(4))
    }
    tvRadarStatus = TextView(this).apply {
        text = "РАДАР: 5 км • 000° С"
        setTextColor(Color.parseColor("#CFAF70"))
        textSize = 10f
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    val btnSwitchLayer = Button(this).apply {
        text = "🗺 КАРТА"
        textSize = 9.5f
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#101413"))
        background = pdaParallelogram("#CFAF70", "#CFAF70", true, 7)
        setPadding(dp(11), dp(6), dp(11), dp(6))
    }

    val btnRangeOrSat = Button(this).apply {
        text = "5 км"
        textSize = 9.5f
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE
        setTextColor(Color.parseColor("#DCE3DF"))
        background = pdaParallelogram("#252E2B", "#3C4844", false, 7)
        setPadding(dp(11), dp(6), dp(11), dp(6))
    }

    var isSat = false
    val btnDownloadMap = Button(this).apply {
        text = "📥"
        textSize = 10f
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setTextColor(Color.parseColor("#DCE3DF"))
        background = pdaBox("#252E2B", "#3C4844", 4)
        setPadding(dp(7), dp(4), dp(7), dp(4))
        visibility = View.GONE
        setOnClickListener {
            osmMap?.let { m -> showOfflineTilesDialog(m, isSat) }
        }
    }

    topCtrl.addView(tvRadarStatus, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    topCtrl.addView(btnSwitchLayer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(3) })
    topCtrl.addView(btnRangeOrSat, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(3) })
    topCtrl.addView(btnDownloadMap)
    leftCol.addView(topCtrl, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(5) })
    val stack = FrameLayout(this)
    radarView = ZoneRadarView(this).apply {
        onHeadingChanged = { deg, dir ->
            if (!isMapLayerMode) {
                val rStr = if (maxRangeMeters < 1000f) "${maxRangeMeters.toInt()} м" else "${(maxRangeMeters / 1000f).toInt()} км"
                tvRadarStatus.text = "РАДАР: $rStr • $deg° $dir"
            }
        }
        onBlipSelected = { blip ->
            showBlipActionDialog(blip)
        }
    }

    val satBase = "https://" + listOf(
        "server",
        "arcgisonline",
        "com"
    ).joinToString(".") + "/ArcGIS/rest/services/World_Imagery/MapServer/tile/"

    val esriSat = object : OnlineTileSourceBase("EsriSat", 1, 18, 256, ".jpg", arrayOf(satBase)) {
        override fun getTileURLString(idx: Long): String =
            satBase + MapTileIndex.getZoom(idx) + "/" + MapTileIndex.getY(idx) + "/" + MapTileIndex.getX(idx)
    }

    val floatingZoomCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
    val btnFollowMe = Button(this).apply {
        text = if (mapFollowMe) "◎ СЛЕЖУ" else "◎ Я"; textSize = 9.5f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#101413"))
        background = pdaBox(if (mapFollowMe) "#7FB069" else "#CFAF70", if (mapFollowMe) "#7FB069" else "#CFAF70", 4)
        setPadding(dp(8), dp(5), dp(8), dp(5)); visibility = View.GONE
        setOnClickListener {
            val z = zone ?: return@setOnClickListener
            if (!z.hasGps) { Toast.makeText(this@buildRadarAndMapPage, "Ожидание GPS...", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            mapFollowMe = !mapFollowMe; text = if (mapFollowMe) "◎ СЛЕЖУ" else "◎ Я"
            background = pdaBox(if (mapFollowMe) "#7FB069" else "#CFAF70", if (mapFollowMe) "#7FB069" else "#CFAF70", 4)
            osmMap?.controller?.animateTo(GeoPoint(z.myLat, z.myLon))
            if ((osmMap?.zoomLevelDouble ?: 14.0) < 15.0) osmMap?.controller?.setZoom(16.0)
        }
    }
    val btnZoomPlus = Button(this).apply {
        text = "+"; textSize = 14f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#DCE3DF"))
        background = pdaBox("#181E1C", "#3C4844", 4); setPadding(dp(11), dp(3), dp(11), dp(3))
        setOnClickListener { if (isMapLayerMode) osmMap?.controller?.zoomIn() else btnRangeOrSat.text = radarView.zoomIn() }
    }
    val btnZoomMinus = Button(this).apply {
        text = "−"; textSize = 14f; minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#DCE3DF"))
        background = pdaBox("#181E1C", "#3C4844", 4); setPadding(dp(11), dp(3), dp(11), dp(3))
        setOnClickListener { if (isMapLayerMode) osmMap?.controller?.zoomOut() else btnRangeOrSat.text = radarView.zoomOut() }
    }
    floatingZoomCol.addView(btnFollowMe, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
    floatingZoomCol.addView(btnZoomPlus, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
    floatingZoomCol.addView(btnZoomMinus)

    val map = MapView(this).apply {
        visibility = View.GONE
        setTileSource(TileSourceFactory.MAPNIK)
        overlayManager.tilesOverlay.setColorFilter(pdaDarkMapFilter())
        setMultiTouchControls(true)
        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        controller.setZoom(14.0)
        controller.setCenter(GeoPoint(55.0120, 36.4650))
        @Suppress("ClickableViewAccessibility")
        setOnTouchListener { _, ev -> if (ev.action == MotionEvent.ACTION_MOVE && mapFollowMe) { mapFollowMe = false; btnFollowMe.text = "◎ Я"; btnFollowMe.background = pdaBox("#CFAF70", "#CFAF70", 4) }; false }
    }
    osmMap = map

    val crosshairView = object : View(this) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CFAF70")
            strokeWidth = 3f
            style = Paint.Style.STROKE
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val arm = dp(12).toFloat()
            val gap = dp(4).toFloat()
            canvas.drawLine(cx - arm, cy, cx - gap, cy, p)
            canvas.drawLine(cx + gap, cy, cx + arm, cy, p)
            canvas.drawLine(cx, cy - arm, cx, cy - gap, p)
            canvas.drawLine(cx, cy + gap, cx, cy + arm, p)
            canvas.drawCircle(cx, cy, dp(10).toFloat(), p)
        }
    }.apply {
        visibility = View.GONE
        isClickable = false
        isFocusable = false
    }

    btnSwitchLayer.setOnClickListener {
        isMapLayerMode = !isMapLayerMode
        btnDownloadMap.visibility = if (isMapLayerMode) View.VISIBLE else View.GONE
        btnFollowMe.visibility = if (isMapLayerMode) View.VISIBLE else View.GONE
        crosshairView.visibility = if (isMapLayerMode) View.VISIBLE else View.GONE
        if (isMapLayerMode) {
            radarView.visibility = View.GONE
            map.visibility = View.VISIBLE
            btnSwitchLayer.text = "📡 РАДАР"
            btnRangeOrSat.text = if (isSat) "СХЕМА" else "СПУТНИК"
            zone?.let { map.controller.animateTo(GeoPoint(it.myLat, it.myLon)) }
        } else {
            map.visibility = View.GONE
            radarView.visibility = View.VISIBLE
            btnSwitchLayer.text = "🗺 КАРТА"
            val m = radarView.maxRangeMeters
            btnRangeOrSat.text = if (m < 1000f) "${m.toInt()} м" else "${(m / 1000f).toInt()} км"
        }
        refreshRadarAndMapTab()
    }

    btnRangeOrSat.setOnClickListener {
        if (isMapLayerMode) {
            isSat = !isSat
            if (isSat) {
                map.setTileSource(esriSat)
                map.overlayManager.tilesOverlay.setColorFilter(null)
            } else {
                map.setTileSource(TileSourceFactory.MAPNIK)
                map.overlayManager.tilesOverlay.setColorFilter(pdaDarkMapFilter())
            }
            btnRangeOrSat.text = if (isSat) "СХЕМА" else "СПУТНИК"
        } else {
            btnRangeOrSat.text = radarView.cycleRange()
        }
    }

    val emissionNoiseView = object : View(this) {
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val ph = zone?.emissionPhase ?: EmissionPhase.CALM
            if (ph != EmissionPhase.WARNING && ph != EmissionPhase.ACTIVE) return
            val isPeak = ph == EmissionPhase.ACTIVE
            val pulse = (kotlin.math.sin(System.currentTimeMillis() / (if (isPeak) 130.0 else 280.0)) + 1.0).toFloat() * 0.5f
            val tintPaint = Paint().apply {
                color = if (isPeak) {
                    Color.argb((45 + pulse * 55).toInt(), 210, 25, 25)
                } else {
                    Color.argb((25 + pulse * 30).toInt(), 212, 155, 53)
                }
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), tintPaint)
            val scanPaint = Paint().apply {
                color = if (isPeak) Color.argb(95, 255, 70, 70) else Color.argb(55, 255, 195, 70)
                strokeWidth = 2f
            }
            val shift = ((System.currentTimeMillis() / 35L) % 10L).toFloat()
            var y = shift
            while (y < height) {
                canvas.drawLine(0f, y, width.toFloat(), y, scanPaint)
                y += 10f
            }
            postInvalidateDelayed(50L)
        }
    }.apply {
        tag = "EMISSION_NOISE"
        visibility = View.GONE
        isClickable = false
        isFocusable = false
    }

    stack.addView(radarView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    stack.addView(map, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    stack.addView(crosshairView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    stack.addView(emissionNoiseView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    stack.addView(floatingZoomCol, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply { topMargin = dp(8); marginEnd = dp(8) })
    leftCol.addView(stack, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

    val rightCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val btnBeacon = Button(this).apply {
        text = "📍 МАЯК В СЕТЬ"
        textSize = 10f
        minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#101413"))
        background = pdaParallelogram("#7FB069", "#7FB069", true, 7)
        setPadding(dp(11), dp(6), dp(11), dp(6))
        setOnClickListener { zone?.sendChatMessage("Координаты маяка", "ALL", attachGps = true) }
    }
    val btnAddPin = Button(this).apply {
        text = "📌 МЕТКА НА КАРТУ"
        textSize = 10f
        minHeight = 0; minimumHeight = 0
        typeface = Typeface.MONOSPACE
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#101413"))
        background = pdaParallelogram("#CFAF70", "#CFAF70", true, 7)
        setPadding(dp(11), dp(6), dp(11), dp(6))
        setOnClickListener { showAddMapPinDialog() }
    }
    btnRow.addView(btnBeacon, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(4) })
    btnRow.addView(btnAddPin, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    rightCol.addView(btnRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
    val fScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
    val fRow = LinearLayout(this).apply { tag = "pin_filter_row"; orientation = LinearLayout.HORIZONTAL }
    fScroll.addView(fRow)
    rightCol.addView(fScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })

    val sc = ScrollView(this)
    radarTargetsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    sc.addView(radarTargetsBox)
    rightCol.addView(sc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

    if (isLandscapePda) {
        root.addView(leftCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f).apply { marginEnd = dp(6) })
        root.addView(rightCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
    } else {
        root.addView(leftCol, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.25f).apply { bottomMargin = dp(6) })
        root.addView(rightCol, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.85f))
    }
    return root
}

internal fun MainActivity.showBlipActionDialog(blip: ZoneRadarView.RadarBlip) {
    val z = zone ?: return
    val n = nostr
    val pin = if (blip.isPin) z.pins.firstOrNull { it.id == blip.id } else null
    val canDelete = pin != null && (
        n?.isLocalUserAdmin() == true ||
        pin.authorPubHex.equals(n?.pubKeyHex, true) ||
        pin.authorCall.equals(z.myCallsign, true)
    )
    val ttlInfo = if (pin != null) {
        if (pin.expiresAtMs <= 0L) "\nСрок: бессрочно"
        else {
            val remSec = ((pin.expiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
            val h = remSec / 3600L
            val m = (remSec % 3600L) / 60L
            "\nСрок: " + if (h >= 24L) "${h / 24L}д ${h % 24L}ч" else if (h > 0L) "${h}ч ${m}м" else "${m}м"
        }
    } else ""
    val dlg = AlertDialog.Builder(this)
        .setTitle(blip.label)
        .setMessage("${blip.subInfo}$ttlInfo\nКоординаты: ${String.format(Locale.US, "%.5f, %.5f", blip.lat, blip.lon)}")
        .setPositiveButton("Закрыть", null)
    if (canDelete && pin != null) {
        dlg.setNegativeButton("🗑 Удалить метку") { _, _ ->
            z.deleteMapPin(pin.id)
        }
    }
    dlg.show()
}
private fun MainActivity.makePinMarkerDrawable(icon: String, colorHex: String): BitmapDrawable {
    val sz = dp(32)
    val bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#181E1C") }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor(colorHex)
        style = Paint.Style.STROKE
        strokeWidth = dp(2).toFloat()
    }
    val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor(colorHex)
        textSize = dp(15).toFloat()
        textAlign = Paint.Align.CENTER
    }
    val r = sz / 2f
    c.drawCircle(r, r, r - dp(2), fill)
    c.drawCircle(r, r, r - dp(2), stroke)
    val yOff = r - (txt.descent() + txt.ascent()) / 2f
    c.drawText(icon, r, yOff, txt)
    return BitmapDrawable(resources, bmp)
}

internal fun MainActivity.renderGameGateOverlay(container: LinearLayout) {
    val z = zone ?: return
    val n = nostr ?: return
    container.removeAllViews()
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = pdaBox("#181E1C", "#CFAF70", 6)
        setPadding(dp(14), dp(12), dp(14), dp(12))
    }
    card.addView(TextView(this).apply {
        text = "🔒 ТАКТИЧЕСКИЙ КОНТУР ЗАБЛОКИРОВАН"
        setTextColor(Color.parseColor("#CFAF70"))
        textSize = 13f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
    })
    card.addView(TextView(this).apply {
        text = "Карта, GPS, метки, задачи и закрытые каналы изолированы. Введите Код допуска игры от организатора.\n\nОткрытое Радио Базы (ZONE-PUBLIC) и ВИКИ доступны без кода."
        setTextColor(Color.parseColor("#86948E"))
        textSize = 11f; typeface = Typeface.MONOSPACE; setPadding(0, dp(6), 0, dp(10))
    })
    val etCode = EditText(this).apply {
        hint = "Код допуска игры (напр. КОРДОН-26)"
        setTextColor(Color.parseColor("#DCE3DF"))
        setHintTextColor(Color.parseColor("#86948E"))
        typeface = Typeface.MONOSPACE
    }
    card.addView(etCode)
    val durLabels = listOf("⏱ Длительность: 6 часов", "⏱ Длительность: 12 часов", "⏱ Длительность: 24 часа", "⏱ Длительность: 48 часов", "♾ Без таймера (до Стоп-игры)")
    val durValues = listOf(21_600_000L, 43_200_000L, 86_400_000L, 172_800_000L, 0L)
    val spDur = Spinner(this).apply {
        adapter = ArrayAdapter(this@renderGameGateOverlay, android.R.layout.simple_spinner_dropdown_item, durLabels)
        setSelection(1)
    }
    if (n.isLocalUserAdmin()) card.addView(spDur, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(6) })

    card.addView(Button(this).apply {
        text = "🔑 ВОЙТИ В ИГРУ ПО КОДУ"
        textSize = 11f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.parseColor("#101413")); background = pdaBox("#7FB069", "#7FB069", 4)
        setOnClickListener {
            isEnabled = false; text = "⏳ ПРОВЕРКА ПОДПИСИ..."
            n.verifyAndJoinGame(etCode.text.toString()) { ok, msg ->
                runOnUiThread {
                    isEnabled = true; text = "🔑 ВОЙТИ В ИГРУ ПО КОДУ"
                    Toast.makeText(this@renderGameGateOverlay, msg, Toast.LENGTH_SHORT).show()
                    if (ok) { activeChannelCode = "GAME_MAIN"; activeDmPeerHex = "ALL"; z.sendPresencePing(); refreshAllPdaUi() }
                }
            }
        }
    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(8) })
    if (n.isLocalUserAdmin()) {
        card.addView(Button(this).apply {
            text = "👑 СОЗДАТЬ НОВУЮ ИГРУ (ОРГАНИЗАТОР)"
            textSize = 11f; typeface = Typeface.MONOSPACE; setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#101413")); background = pdaBox("#CFAF70", "#CFAF70", 4)
            setOnClickListener {
                val k = etCode.text.toString().trim().uppercase(Locale.US).take(32).ifEmpty { "ZONE-${(1000..9999).random()}" }
                val dMs = durValues.getOrElse(spDur.selectedItemPosition) { 0L }
                val exp = if (dMs > 0L) System.currentTimeMillis() + dMs else 0L
                n.enterGame(k, asCreator = true, expiresAtMs = exp)
                n.publishPacket(ZonePacket(type = "GAME_OPEN", senderCall = z.myCallsign, room = "GAME_MAIN", text = "Игра $k открыта", extra = exp.toString()))
                activeChannelCode = "GAME_MAIN"; activeDmPeerHex = "ALL"
                z.sendPresencePing(); refreshAllPdaUi()
                Toast.makeText(this@renderGameGateOverlay, "👑 Игра «$k» создана! Открыт общий чат.", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(6) })
    }
    container.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(24) })
}

internal fun MainActivity.refreshRadarAndMapTab() {
    val z = zone ?: return
    val n = nostr
    val p0 = pageViews.getOrNull(0) as? LinearLayout
    if (n?.hasActiveGame() != true) {
        p0?.let { if (it.tag != "GAME_GATE") { it.tag = "GAME_GATE"; renderGameGateOverlay(it) } }
        return
    } else if (p0?.tag == "GAME_GATE") {
        p0.tag = null; p0.removeAllViews()
        val rebuilt = buildRadarAndMapPage()
        while (rebuilt.childCount > 0) { val ch = rebuilt.getChildAt(0); rebuilt.removeViewAt(0); p0.addView(ch) }
    }
    val myPub = n?.pubKeyHex.orEmpty()
    pageViews.getOrNull(0)?.findViewWithTag<LinearLayout>("pin_filter_row")?.let { row ->
        row.removeAllViews()
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(4) }
        for ((dv, lbl) in listOf(0f to "🌐 ВСЕ", 50000f to "<50КМ", 5000f to "<5КМ", 1000f to "<1КМ")) {
            val act = (pinDistFilterMeters == dv)
            row.addView(TextView(this).apply {
                text = lbl; textSize = 9.5f; typeface = Typeface.MONOSPACE; if (act) setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor(if (act) "#101413" else "#DCE3DF"))
                background = pdaBox(if (act) "#CFAF70" else "#181E1C", if (act) "#CFAF70" else "#3C4844", 4)
                setPadding(dp(7), dp(4), dp(7), dp(4)); setOnClickListener { pinDistFilterMeters = dv; refreshRadarAndMapTab() }
            }, lp)
        }
        for ((gc, lbl) in listOf("ALL" to "👥 ВСЕ", "SQUAD" to "🔒 ОТРЯД", "MINE" to "⭐ МОИ", "FAC" to "🛡 ФРАКЦИЯ", "STAFF" to "👑 ШТАБ")) {
            val act = (pinGroupFilterMode == gc)
            row.addView(TextView(this).apply {
                text = lbl; textSize = 9.5f; typeface = Typeface.MONOSPACE; if (act) setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.parseColor(if (act) "#101413" else "#DCE3DF"))
                background = pdaBox(if (act) "#7FB069" else "#181E1C", if (act) "#7FB069" else "#3C4844", 4)
                setPadding(dp(7), dp(4), dp(7), dp(4)); setOnClickListener { pinGroupFilterMode = gc; refreshRadarAndMapTab() }
            }, lp)
        }
    }
    if (mapFollowMe && isMapLayerMode && z.hasGps) osmMap?.controller?.animateTo(GeoPoint(z.myLat, z.myLon))
    val visiblePins = z.pins.filter { p ->
        if (!z.isPinVisible(p)) return@filter false
        val distOk = pinDistFilterMeters <= 0f || !z.hasGps || z.distanceMeters(z.myLat, z.myLon, p.lat, p.lon) <= pinDistFilterMeters
        val grpOk = when (pinGroupFilterMode) {
            "SQUAD" -> p.room.isNotEmpty() && !p.room.equals("GAME_MAIN", true)
            "MINE" -> p.authorPubHex.equals(myPub, true) || p.authorCall.equals(z.myCallsign, true)
            "FAC" -> (if (p.authorPubHex.equals(myPub, true)) z.myFactionId else (z.contacts[p.authorPubHex.lowercase(Locale.US)]?.factionId ?: -1)) == z.myFactionId
            "STAFF" -> p.isOfficial || n?.isAdminPubKey(p.authorPubHex) == true
            else -> true
        }
        distOk && grpOk
    }
    val blips = mutableListOf<ZoneRadarView.RadarBlip>()
    for (c in z.contacts.values) {
        if (z.isPeerVisible(c) && c.lat != null && c.lon != null) {
            val distOk = pinDistFilterMeters <= 0f || !z.hasGps || z.distanceMeters(z.myLat, z.myLon, c.lat!!, c.lon!!) <= pinDistFilterMeters
            val grpOk = when (pinGroupFilterMode) { "MINE" -> false; "FAC" -> c.factionId == z.myFactionId; "STAFF" -> n?.isAdminPubKey(c.pubHex) == true; else -> true }
            if (distOk && grpOk) {
                val f = Faction.fromId(c.factionId)
                blips.add(ZoneRadarView.RadarBlip(c.pubHex, c.callsign, c.lat!!, c.lon!!, f.colorHex, false, "\${f.title} • \${c.rankTitle()} • \${StalkerStatus.fromId(c.statusId).label}"))
            }
        }
    }
    for (p in visiblePins) {
        blips.add(ZoneRadarView.RadarBlip(p.id, "${p.type.icon}${p.title}", p.lat, p.lon, p.type.colorHex, true, "${p.type.title} (от ${p.authorCall})\n${p.description}"))
    }
    radarView.updateData(if (z.hasGps) z.myLat else null, if (z.hasGps) z.myLon else null, blips)
    radarView.emissionPhase = z.emissionPhase
    (radarView.parent as? FrameLayout)?.findViewWithTag<View>("EMISSION_NOISE")?.apply {
        val active = isMapLayerMode && (z.emissionPhase == EmissionPhase.WARNING || z.emissionPhase == EmissionPhase.ACTIVE)
        visibility = if (active) View.VISIBLE else View.GONE
        if (active) {
            bringToFront()
            invalidate()
        }
    }
    osmMap?.let { map ->
        map.overlays.clear()
        for (p in visiblePins) {
            val baseColor = Color.parseColor(p.type.colorHex)
            val circle = Polygon(map).apply {
                points = Polygon.pointsAsCircle(GeoPoint(p.lat, p.lon), p.radiusM.toDouble())
                fillPaint.color = Color.argb(38, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
                outlinePaint.color = Color.argb(170, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
                outlinePaint.strokeWidth = 2.5f
            }
            map.overlays.add(circle)
        }
        if (z.hasGps) {
            map.overlays.add(Marker(map).apply {
                position = GeoPoint(z.myLat, z.myLon)
                title = "Я (${z.myCallsign})"
                icon = makePinMarkerDrawable("🧭", "#7FB069")
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            })
        }
        for (p in visiblePins) {
            val blip = blips.firstOrNull { it.isPin && it.id == p.id }
            map.overlays.add(Marker(map).apply {
                position = GeoPoint(p.lat, p.lon)
                title = "${p.type.icon} ${p.title} (${p.radiusM} м)"
                snippet = p.description
                icon = makePinMarkerDrawable(p.type.icon, p.type.colorHex)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                setOnMarkerClickListener { _, _ ->
                    if (blip != null) showBlipActionDialog(blip)
                    true
                }
            })
        }
        for (b in blips.filter { !it.isPin }) {
            map.overlays.add(Marker(map).apply {
                position = GeoPoint(b.lat, b.lon)
                title = b.label
                snippet = b.subInfo
                icon = makePinMarkerDrawable("👤", b.colorHex)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                setOnMarkerClickListener { _, _ ->
                    showBlipActionDialog(b)
                    true
                }
            })
        }
        map.invalidate()
    }
    if (isMapLayerMode) {
        val c = osmMap?.mapCenter
        if (c != null) {
            tvRadarStatus.text = String.format(Locale.US, "ПРИЦЕЛ: %.4f, %.4f • Целей: %d", c.latitude, c.longitude, blips.size)
        } else {
            tvRadarStatus.text = String.format(Locale.US, "GPS: %.4f, %.4f • Целей: %d", z.myLat, z.myLon, blips.size)
        }
    }

    radarTargetsBox.removeAllViews()
    for (b in blips) {
        val distTxt = if (z.hasGps) {
            val d = z.distanceMeters(z.myLat, z.myLon, b.lat, b.lon)
            if (d >= 1000f) String.format(Locale.US, "%.1f км", d / 1000f) else "${d.toInt()} м"
        } else ""
        val row = TextView(this).apply {
            text = "${b.label}  [$distTxt]"
            setTextColor(Color.parseColor(b.colorHex))
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            background = pdaBox("#181E1C", "#3C4844", 4)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setOnClickListener {
                radarView.selectedBlipId = b.id
                osmMap?.controller?.animateTo(GeoPoint(b.lat, b.lon))
            }
            setOnLongClickListener {
                showBlipActionDialog(b)
                true
            }
        }
        radarTargetsBox.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(4) })
    }
}

private fun MainActivity.showAddMapPinDialog() {
    val z = zone ?: return
    val isAdm = nostr?.isLocalUserAdmin() == true
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(4)) }
    val types = MapPinType.entries.filter { it != MapPinType.QUEST && (it != MapPinType.BASE || isAdm) }
    val sp = Spinner(this).apply {
        adapter = ArrayAdapter(this@showAddMapPinDialog, android.R.layout.simple_spinner_dropdown_item, types.map { "${it.icon} ${it.title}" })
    }
    val center = osmMap?.mapCenter
    val hasCrosshair = isMapLayerMode && center != null
    val rg = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
    val rbGps = RadioButton(this).apply {
        id = android.view.View.generateViewId()
        text = String.format(Locale.US, "📍 По моим GPS (%.4f, %.4f)", z.myLat, z.myLon)
    }
    val rbAim = RadioButton(this).apply {
        id = android.view.View.generateViewId()
        val aLat = center?.latitude ?: z.myLat; val aLon = center?.longitude ?: z.myLon
        text = String.format(Locale.US, "🎯 По прицелу карты (%.4f, %.4f)", aLat, aLon)
    }
    rg.addView(rbGps); rg.addView(rbAim)
    rg.check(if (hasCrosshair) rbAim.id else rbGps.id)
    val scopeCodes = mutableListOf("GAME_MAIN")
    val scopeLabels = mutableListOf("🌐 Общая метка (видят все в игре)")
    for (ch in nostr?.privateChannels.orEmpty()) {
        scopeCodes.add(ch.code)
        scopeLabels.add("🔒 Только отряд: ${ch.displayTitle()}")
    }
    val spScope = Spinner(this).apply {
        adapter = ArrayAdapter(this@showAddMapPinDialog, android.R.layout.simple_spinner_dropdown_item, scopeLabels)
        val idx = scopeCodes.indexOf(activeChannelCode)
        if (idx > 0) setSelection(idx)
    }
    val etTitle = EditText(this).apply { hint = "Название точки (напр. Схрон у дерева)" }
    val etDesc = EditText(this).apply { hint = "Примечание" }
    val etRad = EditText(this).apply { hint = "Радиус зоны в метрах (по умолч. 40)"; inputType = InputType.TYPE_CLASS_NUMBER }

    val ttlLabels = listOf("⏳ Срок: 1 час", "⏳ Срок: Сутки (24 ч)", "⏳ Срок: Неделя (7 дн.)", "♾ Бессрочно")
    val ttlValues = listOf(3_600_000L, 86_400_000L, 604_800_000L, 0L)
    val spTtl = Spinner(this).apply {
        adapter = ArrayAdapter(this@showAddMapPinDialog, android.R.layout.simple_spinner_dropdown_item, ttlLabels)
        setSelection(1)
    }
    sp.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
        override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
            if (types.getOrNull(pos) == MapPinType.BASE) spTtl.setSelection(3)
        }
        override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
    }

    box.addView(sp); box.addView(spScope); box.addView(rg); box.addView(etTitle); box.addView(etDesc); box.addView(etRad); box.addView(spTtl)
    AlertDialog.Builder(this)
        .setTitle("📌 Новая метка на карту")
        .setView(box)
        .setPositiveButton("Установить") { _, _ ->
            val picked = types[sp.selectedItemPosition]
            val rad = etRad.text.toString().toIntOrNull()?.coerceIn(10, 500) ?: 40
            val useAim = rbAim.isChecked && center != null
            val tLat = if (useAim) center!!.latitude else z.myLat
            val tLon = if (useAim) center!!.longitude else z.myLon
            val durMs = ttlValues[spTtl.selectedItemPosition]
            val targetRm = scopeCodes.getOrElse(spScope.selectedItemPosition) { "GAME_MAIN" }
            z.publishMapPin(picked, etTitle.text.toString().trim(), etDesc.text.toString().trim(), tLat, tLon, rad, durMs, targetRm)
        }
        .setNegativeButton("Отмена", null)
        .show()
}
private fun MainActivity.showOfflineTilesDialog(mapView: MapView, isSat: Boolean) {
    val options = arrayOf(
        "Радиус 3 км (зум 13–16)",
        "Радиус 5 км (зум 13–16)",
        "Радиус 10 км (зум 12–15)"
    )
    AlertDialog.Builder(this)
        .setTitle("📥 Скачать сектор (${if (isSat) "Спутник" else "Схема"})")
        .setItems(options) { _, which ->
            val c = mapView.mapCenter
            val (radKm, minZ, maxZ) = when (which) {
                0 -> Triple(3.0, 13, 16)
                1 -> Triple(5.0, 13, 16)
                else -> Triple(10.0, 12, 15)
            }
            downloadTilesViaSqlWriter(mapView.tileProvider.tileSource, c.latitude, c.longitude, radKm, minZ, maxZ)
        }
        .setNegativeButton("Отмена", null)
        .show()
}

private fun MainActivity.downloadTilesViaSqlWriter(
    tileSource: ITileSource,
    centerLat: Double,
    centerLon: Double,
    radiusKm: Double,
    minZoom: Int,
    maxZoom: Int
) {
    val cancelled = AtomicBoolean(false)
    val tvStat = TextView(this).apply {
        text = "Расчёт сетки тайлов..."
        typeface = Typeface.MONOSPACE
        textSize = 11.5f
        setPadding(0, 0, 0, dp(8))
    }
    val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(8))
        addView(tvStat)
        addView(pb)
    }
    val dlg = AlertDialog.Builder(this)
        .setTitle("Офлайн-загрузка карты")
        .setView(box)
        .setCancelable(false)
        .setNegativeButton("Стоп") { _, _ -> cancelled.set(true) }
        .show()

    Thread {
        val writer = SqlTileWriter()
        val dLat = radiusKm / 111.32
        val dLon = radiusKm / (111.32 * cos(Math.toRadians(centerLat)).coerceAtLeast(0.1))
        val north = centerLat + dLat
        val south = centerLat - dLat
        val east = centerLon + dLon
        val west = centerLon - dLon

        val queue = ArrayList<Long>()
        for (z in minZoom..maxZoom) {
            val n = 1 shl z
            val x0 = (((west + 180.0) / 360.0) * n).toInt().coerceIn(0, n - 1)
            val x1 = (((east + 180.0) / 360.0) * n).toInt().coerceIn(0, n - 1)
            val y0 = ((1.0 - ln(tan(Math.toRadians(north)) + 1.0 / cos(Math.toRadians(north))) / Math.PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
            val y1 = ((1.0 - ln(tan(Math.toRadians(south)) + 1.0 / cos(Math.toRadians(south))) / Math.PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
            for (x in x0..x1) {
                for (y in y0..y1) {
                    queue.add(MapTileIndex.getTileIndex(z, x, y))
                }
            }
        }

        val total = queue.size.coerceAtLeast(1)
        var done = 0
        var saved = 0
        val onlineSrc = tileSource as? OnlineTileSourceBase
        for (idx in queue) {
            if (cancelled.get()) break
            done++
            try {
                if (onlineSrc != null && !writer.exists(tileSource, idx)) {
                    val conn = URL(onlineSrc.getTileURLString(idx)).openConnection() as HttpURLConnection
                    conn.setRequestProperty("User-Agent", "StalkerPDA/${ZoneConfig.appVersion(this@downloadTilesViaSqlWriter).removePrefix("v")}")
                    conn.connectTimeout = 5000
                    conn.readTimeout = 5000
                    if (conn.responseCode == 200) {
                        conn.inputStream.use { ins ->
                            writer.saveFile(tileSource, idx, ins, null)
                            saved++
                        }
                    }
                    conn.disconnect()
                }
            } catch (_: Exception) { }

            if (done % 5 == 0 || done == total) {
                val dNow = done
                val sNow = saved
                runOnUiThread {
                    pb.progress = (dNow * 100) / total
                    tvStat.text = "Тайлов: $dNow / $total (новых: $sNow)"
                }
            }
        }
        writer.onDetach()
        runOnUiThread {
            if (dlg.isShowing) dlg.dismiss()
            Toast.makeText(this, "Кэш карты готов: новых тайлов $saved", Toast.LENGTH_SHORT).show()
        }
    }.start()
}
