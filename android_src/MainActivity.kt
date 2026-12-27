package com.example.stalkerpda

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.osmdroid.config.Configuration
import org.osmdroid.views.MapView
import java.io.File
import java.io.FileOutputStream

class MainActivity : ComponentActivity(), LocationListener {

    internal var pdaService: ZonePdaService? = null
    internal var isBound: Boolean = false

    internal val zone: ZoneEngine?
        get() = pdaService?.zone
    internal val nostr: NostrZoneClient?
        get() = pdaService?.nostr
    internal val mesh: MeshZoneClient?
        get() = pdaService?.mesh
    internal val radio: PdaWalkieTalkie?
        get() = pdaService?.radio

    internal var isLandscapePda: Boolean = false
    internal var currentTab: Int = 0
    internal var activeChannelCode: String = NostrZoneClient.PUBLIC_ROOM
    internal var chatPeerPubOrAll: String = "ALL"
    internal var chatPeerTitle: String = "ZONE-PUBLIC"
    internal var networkSubTab: Int = 0
    internal var wikiFilterCat: String = "Все"
    internal var selectedWikiId: String? = null
    internal var selectedQuestId: String? = null
    internal var isMapLayerMode: Boolean = false

    internal lateinit var rootContainer: LinearLayout
    internal lateinit var tvHeaderCall: TextView
    internal lateinit var tvHeaderSub: TextView
    internal lateinit var btnNetToggle: Button
    internal lateinit var btnMuteToggle: TextView
    internal lateinit var tvEmissionBanner: TextView
    internal lateinit var tvHackBanner: TextView
    internal lateinit var btnAbortHack: Button
    internal lateinit var ledNet: View
    internal lateinit var ledZone: View
    internal lateinit var ledAlert: View

    internal val pageViews = mutableListOf<LinearLayout>()
    internal val tabButtons = mutableListOf<TextView>()

    internal lateinit var radarView: ZoneRadarView
    internal var osmMap: MapView? = null
    internal lateinit var tvRadarStatus: TextView
    internal lateinit var radarTargetsBox: LinearLayout

    internal lateinit var netBodyBox: LinearLayout
    internal lateinit var netChannelsBox: LinearLayout
    internal lateinit var chatScroll: ScrollView
    internal lateinit var chatListBox: LinearLayout
    internal lateinit var etChatInput: EditText
    internal lateinit var netInputBar: LinearLayout

    internal lateinit var questsListBox: LinearLayout
    internal var questDetailBox: LinearLayout? = null
    internal lateinit var wikiListBox: LinearLayout
    internal var wikiDetailBox: LinearLayout? = null
    internal lateinit var profileBodyBox: LinearLayout
    internal lateinit var adminBodyBox: LinearLayout

    private var locationManager: LocationManager? = null

    internal val pickAvatarLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            saveAvatarFromUri(uri)
            refreshProfileTab()
        }
    }

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val svc = (service as? ZonePdaService.LocalBinder)?.getService() ?: return
            pdaService = svc
            isBound = true
            svc.isAppInForeground = true
            svc.onUiRefreshRequested = {
                runOnUiThread { refreshAllPdaUi() }
            }
            if (!svc.nostr.isEnabled) svc.nostr.connect()
            if (!svc.mesh.isMeshActive) svc.mesh.start()
            refreshAllPdaUi()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            pdaService = null
            isBound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val prefs = getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
        isLandscapePda = prefs.getBoolean("pda_landscape", false)
        requestedOrientation = if (isLandscapePda) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }

        Configuration.getInstance().apply {
            userAgentValue = "StalkerPDA/${ZoneConfig.appVersion(this@MainActivity).removePrefix("v")}"
            osmdroidBasePath = File(cacheDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        }

        buildPdaShellUi()
        requestPermissionsSafe()
        startAndBindService()
        rootContainer.postDelayed({ checkAppUpdatesFromGithub(manual = false) }, 4500L)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentTab == 1 && (chatPeerPubOrAll != "ALL" || activeChannelCode != NostrZoneClient.PUBLIC_ROOM)) {
                    chatPeerPubOrAll = "ALL"
                    activeChannelCode = NostrZoneClient.PUBLIC_ROOM
                    refreshNetworkTab()
                } else if (currentTab != 0) {
                    switchPdaTab(0)
                } else {
                    moveTaskToBack(true)
                }
            }
        })
    }

    internal fun toggleOrientation() {
        val next = !isLandscapePda
        getSharedPreferences("stalker_pda_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean("pda_landscape", next).apply()
        recreate()
    }

    internal fun getAvatarFile(): File = File(filesDir, "my_pda_avatar.jpg")

    private fun saveAvatarFromUri(uri: Uri) {
        try {
            contentResolver.openInputStream(uri)?.use { ins ->
                val raw = BitmapFactory.decodeStream(ins) ?: return
                val side = minOf(raw.width, raw.height)
                val xOff = (raw.width - side) / 2
                val yOff = (raw.height - side) / 2
                val square = Bitmap.createBitmap(raw, xOff, yOff, side, side)
                val scaled = Bitmap.createScaledBitmap(square, 160, 160, true)
                FileOutputStream(getAvatarFile()).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
                }
                Toast.makeText(this, "Фото профиля обновлено", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Не удалось загрузить фото", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startAndBindService() {
        val intent = Intent(this, ZonePdaService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) try { startForegroundService(intent) } catch (_: Throwable) { try { startService(Intent(this, ZoneService::class.java)) } catch (_: Throwable) {} }
            else startService(intent)
            bindService(intent, conn, Context.BIND_AUTO_CREATE)
        } catch (_: Exception) { }
    }

    private fun requestPermissionsSafe() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.RECORD_AUDIO
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
            perms.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 201)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
            if (pm != null && !pm.isIgnoringBatteryOptimizations(packageName)) {
                try {
                    val intent = Intent(
                        android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                } catch (_: Exception) { }
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        } catch (_: Throwable) {}
        pdaService?.mesh?.let { it.stop(); it.start() }
    }

    private fun startGpsTracking() {
        val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        locationManager = lm
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 4000L, 5f, this)
            lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 10000L, 15f, this)
            val last = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            if (last != null) onLocationChanged(last)
        } catch (_: Exception) { }
    }

    override fun onLocationChanged(location: Location) {
        zone?.updateMyLocation(location.latitude, location.longitude)
    }

    override fun onResume() {
        super.onResume()
        osmMap?.onResume()
        pdaService?.isAppInForeground = true
        if (::radarView.isInitialized) radarView.startSensor()
        startGpsTracking()
        refreshAllPdaUi()
    }

override fun onPause() {
super.onPause()
osmMap?.onPause()
pdaService?.isAppInForeground = false
if (::radarView.isInitialized) radarView.stopSensor()
try { locationManager?.removeUpdates(this) } catch (_: Exception) { }
}
override fun onDestroy() {
super.onDestroy()
if (isBound) {
try { unbindService(conn) } catch (_: Exception) { }
isBound = false
}
}
}