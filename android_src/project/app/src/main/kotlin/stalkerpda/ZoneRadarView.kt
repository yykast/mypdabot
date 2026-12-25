package com.example.stalkerpda

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.view.MotionEvent
import android.view.View
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class ZoneRadarView(context: Context) : View(context), SensorEventListener {

    data class RadarBlip(
        val id: String,
        val label: String,
        val lat: Double,
        val lon: Double,
        val colorHex: String,
        val isPin: Boolean,
        val subInfo: String
    )

    private val rangeSteps = listOf(1000f, 5000f, 15000f, 50000f)
    private var rangeIdx = 1
    val maxRangeMeters: Float
        get() = rangeSteps[rangeIdx]

    var myLat: Double? = null
    var myLon: Double? = null
    var rotateWithCompass: Boolean = true
        private set
    var selectedBlipId: String? = null
        set(value) {
            field = value
            invalidate()
        }
    var emissionPhase: EmissionPhase = EmissionPhase.CALM

    var onHeadingChanged: ((Int, String) -> Unit)? = null
    var onBlipSelected: ((RadarBlip) -> Unit)? = null

    private var headingDeg: Float = 0f
    private var sweepAngle: Float = 0f
    private val blips = mutableListOf<RadarBlip>()
    private val hitPoints = mutableListOf<Triple<Float, Float, RadarBlip>>()

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val rotSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val rotMatrix = FloatArray(9)
    private val orientAngles = FloatArray(3)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#121615") }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2B3632")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4B5B55")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val lubberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CFAF70") }
    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DCE3DF")
        textSize = 23f
        typeface = Typeface.MONOSPACE
    }
    private val northPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E57373")
        textSize = 26f
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val blipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val vectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CFAF70")
        style = Paint.Style.STROKE
        strokeWidth = 3f
        pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }
    private val selfPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#7FB069") }

    private fun formatDist(meters: Float): String =
        if (meters >= 1000f) String.format(Locale.US, "%.1f км", meters / 1000f)
        else "${meters.toInt()} м"

    fun cycleRange(): String {
        rangeIdx = (rangeIdx + 1) % rangeSteps.size
        invalidate()
        val m = maxRangeMeters
        return if (m < 1000f) "${m.toInt()} м" else "${(m / 1000f).toInt()} км"
    }

    fun zoomIn(): String {
        if (rangeIdx > 0) rangeIdx--
        invalidate()
        val m = maxRangeMeters
        return if (m < 1000f) "${m.toInt()} м" else "${(m / 1000f).toInt()} км"
    }

    fun zoomOut(): String {
        if (rangeIdx < rangeSteps.lastIndex) rangeIdx++
        invalidate()
        val m = maxRangeMeters
        return if (m < 1000f) "${m.toInt()} м" else "${(m / 1000f).toInt()} км"
    }

    fun toggleCompass(): Boolean {
        rotateWithCompass = !rotateWithCompass
        if (!rotateWithCompass) headingDeg = 0f
        invalidate()
        return rotateWithCompass
    }

    fun updateData(lat: Double?, lon: Double?, items: List<RadarBlip>) {
        myLat = lat
        myLon = lon
        blips.clear()
        blips.addAll(items)
        invalidate()
    }

    fun startSensor() {
        rotSensor?.let {
            try { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) } catch (_: Exception) { }
        }
    }

    fun stopSensor() {
        try { sensorManager?.unregisterListener(this) } catch (_: Exception) { }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_ROTATION_VECTOR) {
            SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
            SensorManager.getOrientation(rotMatrix, orientAngles)
            val deg = ((Math.toDegrees(orientAngles[0].toDouble()) + 360.0) % 360.0).toFloat()
            if (abs(deg - headingDeg) >= 1.5f) {
                headingDeg = deg
                val dirs = arrayOf("С", "СВ", "В", "ЮВ", "Ю", "ЮЗ", "З", "СЗ")
                val dInt = deg.toInt()
                onHeadingChanged?.invoke(dInt, dirs[((dInt + 22) / 45) % 8])
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val maxR = (minOf(width, height) / 2f) - 28f
        if (maxR <= 16f) return

        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        sweepPaint.shader = SweepGradient(
            cx, cy,
            intArrayOf(Color.TRANSPARENT, Color.parseColor("#337FB069")),
            floatArrayOf(0.75f, 1.0f)
        )
        canvas.save()
        canvas.rotate(sweepAngle, cx, cy)
        canvas.drawCircle(cx, cy, maxR, sweepPaint)
        canvas.restore()
        sweepAngle = (sweepAngle + 2.5f) % 360f

        val mapRot = if (rotateWithCompass) -headingDeg else 0f
        canvas.save()
        canvas.rotate(mapRot, cx, cy)

        for (i in 1..3) {
            canvas.drawCircle(cx, cy, maxR * (i / 3f), gridPaint)
        }
        canvas.drawLine(cx - maxR, cy, cx + maxR, cy, gridPaint)
        canvas.drawLine(cx, cy - maxR, cx, cy + maxR, gridPaint)

        for (a in 0 until 360 step 30) {
            val rad = Math.toRadians(a.toDouble())
            val rIn = if (a % 90 == 0) maxR - 12f else maxR - 6f
            canvas.drawLine(
                cx + (rIn * sin(rad)).toFloat(),
                cy - (rIn * cos(rad)).toFloat(),
                cx + (maxR * sin(rad)).toFloat(),
                cy - (maxR * cos(rad)).toFloat(),
                tickPaint
            )
        }

        canvas.drawText("С", cx - 8f, cy - maxR - 6f, northPaint)
        canvas.drawText("Ю", cx - 8f, cy + maxR + 22f, textPaint)
        canvas.drawText("З", cx - maxR - 22f, cy + 8f, textPaint)
        canvas.drawText("В", cx + maxR + 7f, cy + 8f, textPaint)

        hitPoints.clear()
        val lat0 = myLat
        val lon0 = myLon
        if (lat0 != null && lon0 != null) {
            val res = FloatArray(2)
            val rotRad = Math.toRadians(mapRot.toDouble())
            val cosR = cos(rotRad).toFloat()
            val sinR = sin(rotRad).toFloat()
            val placedLabels = mutableListOf<RectF>()
            for (b in blips) {
                Location.distanceBetween(lat0, lon0, b.lat, b.lon, res)
                val distM = res[0]
                val bearing = res[1]
                val ratio = (distM / maxRangeMeters).coerceIn(0.06f, 0.96f)
                val rad = Math.toRadians(bearing.toDouble())
                val px = cx + (maxR * ratio * sin(rad)).toFloat()
                val py = cy - (maxR * ratio * cos(rad)).toFloat()

                val isSel = (b.id == selectedBlipId)
                if (isSel) {
                    canvas.drawLine(cx, cy, px, py, vectorPaint)
                }
                blipPaint.color = Color.parseColor(if (isSel) "#FFFFFF" else b.colorHex)
                if (b.isPin) {
                    val sz = if (isSel) 10f else 7f
                    canvas.drawRect(px - sz, py - sz, px + sz, py + sz, blipPaint)
                } else {
                    canvas.drawCircle(px, py, if (isSel) 11f else 8f, blipPaint)
                }

                val dx = px - cx
                val dy = py - cy
                val screenPx = cx + (dx * cosR - dy * sinR)
                val screenPy = cy + (dx * sinR + dy * cosR)

                val nearRight = screenPx > cx + maxR * 0.42f
                val labelWithDist = "${b.label} (${formatDist(distM)})"
                val textW = textPaint.measureText(labelWithDist)
                var offsetY = 0f
                var rect = RectF()
                for (attempt in 0..7) {
                    val left = if (nearRight) screenPx - 12f - textW else screenPx + 12f
                    val top = screenPy + offsetY - 18f
                    rect = RectF(left, top, left + textW, top + 24f)
                    if (placedLabels.none { RectF.intersects(it, rect) }) break
                    offsetY += 25f
                }
                placedLabels.add(rect)

                canvas.save()
                canvas.rotate(-mapRot, px, py)
                textPaint.textAlign = if (nearRight) Paint.Align.RIGHT else Paint.Align.LEFT
                val tx = if (nearRight) px - 12f else px + 12f
                canvas.drawText(labelWithDist, tx, py + 6f + offsetY, textPaint)
                textPaint.textAlign = Paint.Align.LEFT
                canvas.restore()

                hitPoints.add(Triple(screenPx, screenPy, b))
            }
        }
        canvas.restore()

        canvas.drawCircle(cx, cy, 7f, selfPaint)
        canvas.drawRect(cx - 3f, cy - maxR - 4f, cx + 3f, cy - maxR + 10f, lubberPaint)

        if (emissionPhase == EmissionPhase.WARNING || emissionPhase == EmissionPhase.ACTIVE) {
            val isPeak = emissionPhase == EmissionPhase.ACTIVE
            val pulse = (sin(System.currentTimeMillis() / (if (isPeak) 130.0 else 280.0)) + 1.0).toFloat() * 0.5f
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
            if (isPeak) {
                val rnd = java.util.Random(System.currentTimeMillis() / 60L)
                val barPaint = Paint().apply { color = Color.argb(110, 255, 90, 90) }
                for (i in 0 until 6) {
                    val by = rnd.nextFloat() * height
                    canvas.drawRect(0f, by, width.toFloat(), by + 3f + rnd.nextFloat() * 6f, barPaint)
                }
            }
        }
        postInvalidateDelayed(45L)
    }

@SuppressLint("ClickableViewAccessibility")
override fun onTouchEvent(event: MotionEvent): Boolean {
if (event.action == MotionEvent.ACTION_DOWN) {
for ((sx, sy, blip) in hitPoints) {
if (hypot(event.x - sx, event.y - sy) <= 44f) {
selectedBlipId = blip.id
onBlipSelected?.invoke(blip)
return true
}
}
}
return super.onTouchEvent(event)
}
}