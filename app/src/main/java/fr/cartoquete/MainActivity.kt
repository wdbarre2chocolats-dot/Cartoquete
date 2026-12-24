package fr.cartoquete

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.*
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity(), LocationListener {
    private lateinit var mapView: MapView
    private var map: MapLibreMap? = null
    private lateinit var banner: TextView
    private lateinit var speed: TextView
    private lateinit var voice: TextToSpeech

    private var world = WORLDS[0]
    private var here: Location? = null
    private var route: Route? = null
    private var destination: LatLng? = null
    private var next = 1
    private var warned = false
    private var loading = false
    private var lastReroute = 0L

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        MapLibre.getInstance(this)
        voice = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) voice.setLanguage(Locale.FRANCE) }
        buildUi(saved)
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION), 1)
    }

    private fun buildUi(saved: Bundle?) {
        val root = FrameLayout(this)
        root.fitsSystemWindows = true
        mapView = MapView(this)
        mapView.onCreate(saved)
        root.addView(mapView)

        val top = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val field = EditText(this).apply {
            hint = "Où allons-nous ?"
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setBackgroundColor(0xE0202030.toInt())
            setPadding(32, 32, 32, 32)
            setOnEditorActionListener { v, _, _ -> search(v.text.toString()); true }
        }
        banner = label(20f)
        top.addView(field)
        top.addView(banner)
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        speed = label(24f).apply { text = "0 km/h" }
        root.addView(speed, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START)
            .apply { setMargins(24, 24, 24, 72) })
        val change = Button(this).apply {
            text = "Changer d'univers"
            setOnClickListener {
                world = WORLDS[(WORLDS.indexOf(world) + 1) % WORLDS.size]
                Toast.makeText(context, world.name, Toast.LENGTH_SHORT).show()
                applyWorld()
            }
        }
        root.addView(change, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END)
            .apply { setMargins(24, 24, 24, 72) })
        setContentView(root)

        mapView.getMapAsync {
            map = it
            it.cameraPosition = CameraPosition.Builder().target(LatLng(46.6, 2.4)).zoom(5.0).tilt(45.0).build()
            applyWorld()
        }
    }

    private fun label(size: Float) = TextView(this).apply {
        textSize = size
        setTextColor(Color.WHITE)
        setBackgroundColor(0xE0202030.toInt())
        setPadding(32, 16, 32, 16)
    }

    private fun applyWorld() {
        map?.setStyle(Style.Builder().fromJson(world.styleJson())) { style ->
            if (world.blocks) addBlockTextures(style)
            style.addSource(GeoJsonSource("route"))
            style.addLayer(LineLayer("route", "route").withProperties(
                lineColor(world.route), lineWidth(8f),
                lineCap(if (world.blocks) Property.LINE_CAP_SQUARE else Property.LINE_CAP_ROUND),
                lineJoin(if (world.blocks) Property.LINE_JOIN_MITER else Property.LINE_JOIN_ROUND)))
            drawRoute()
            showPosition(style)
        }
    }

    /** Textures originales en damier de nuances, générées par le code. */
    private fun addBlockTextures(style: Style) {
        fun texture(name: String, color: String) {
            val random = java.util.Random(name.hashCode().toLong())
            val base = Color.parseColor(color)
            val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint()
            for (x in 0 until 8) for (y in 0 until 8) {
                val f = 0.86f + random.nextInt(5) * 0.06f
                fun shade(c: Int) = (c * f).toInt().coerceAtMost(255)
                paint.color = Color.rgb(shade(Color.red(base)), shade(Color.green(base)), shade(Color.blue(base)))
                canvas.drawRect(x * 8f, y * 8f, x * 8f + 8, y * 8f + 8, paint)
            }
            style.addImage(name, bitmap)
        }
        texture("herbe", world.land)
        texture("feuillage", world.green)
        texture("eau", world.water)
        style.getLayer("bg")?.setProperties(backgroundPattern("herbe"))
        style.getLayer("green")?.setProperties(fillPattern("feuillage"))
        style.getLayer("park")?.setProperties(fillPattern("feuillage"))
        style.getLayer("water")?.setProperties(fillPattern("eau"))
    }

    @SuppressLint("MissingPermission")
    private fun showPosition(style: Style) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        map?.locationComponent?.apply {
            activateLocationComponent(
                LocationComponentActivationOptions.builder(this@MainActivity, style).build())
            isLocationComponentEnabled = true
            renderMode = RenderMode.GPS
            cameraMode = CameraMode.TRACKING_GPS
        }
    }

    @SuppressLint("MissingPermission")
    private fun startGps() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        val lm = getSystemService(LocationManager::class.java)
        if (LocationManager.GPS_PROVIDER in lm.allProviders)
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 2f, this)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        startGps()
        map?.style?.let { showPosition(it) }
    }

    private fun search(query: String) {
        if (query.isBlank()) return
        thread {
            val found = runCatching { Net.search(query) }
            runOnUiThread {
                val places = found.getOrNull()
                if (places.isNullOrEmpty()) {
                    toast(if (found.isFailure) "Recherche impossible" else "Aucun résultat")
                } else {
                    AlertDialog.Builder(this)
                        .setItems(places.map { it.label }.toTypedArray()) { _, i ->
                            destination = places[i].at
                            computeRoute(true)
                        }.show()
                }
            }
        }
    }

    private fun computeRoute(first: Boolean) {
        val from = here ?: return toast("Position GPS pas encore trouvée")
        val to = destination ?: return
        if (loading) return
        loading = true
        thread {
            val result = runCatching { Net.route(LatLng(from.latitude, from.longitude), to) }
            runOnUiThread {
                loading = false
                val r = result.getOrNull() ?: return@runOnUiThread toast("Itinéraire introuvable")
                route = r
                next = 1
                warned = false
                drawRoute()
                map?.locationComponent?.takeIf { it.isLocationComponentActivated }?.cameraMode = CameraMode.TRACKING_GPS
                map?.animateCamera(CameraUpdateFactory.zoomTo(16.5))
                map?.locationComponent?.takeIf { it.isLocationComponentActivated }?.tiltWhileTracking(50.0)
                banner.text = "%.1f km · %d min".format(r.km, r.minutes)
                say(if (first) world.departure else "Nouvel itinéraire.")
            }
        }
    }

    private fun drawRoute() {
        val points = route?.points?.map { Point.fromLngLat(it.longitude, it.latitude) } ?: return
        map?.style?.getSourceAs<GeoJsonSource>("route")?.setGeoJson(LineString.fromLngLats(points))
    }

    override fun onLocationChanged(location: Location) {
        here = location
        speed.text = "${(location.speed * 3.6).toInt()} km/h"
        val r = route ?: return
        val position = LatLng(location.latitude, location.longitude)

        // Hors itinéraire : recalcul, au plus toutes les 15 secondes.
        if (distanceToRoute(position, r.points) > 60 && System.currentTimeMillis() - lastReroute > 15000) {
            lastReroute = System.currentTimeMillis()
            computeRoute(false)
            return
        }
        val step = r.steps.getOrNull(next) ?: return
        val d = position.distanceTo(step.at)
        banner.text = "Dans ${d.toInt()} m : ${step.instruction}"
        if (d < 200 && !warned) {
            warned = true
            say("Bientôt. ${step.instruction}")
        }
        if (d < 30) {
            if (next == r.steps.lastIndex) {
                say(world.arrival)
                banner.text = world.arrival
                route = null
                destination = null
            } else {
                say(step.instruction)
                next++
                warned = false
            }
        }
    }

    /** Distance en mètres à la ligne de l'itinéraire (projection plane locale). */
    private fun distanceToRoute(p: LatLng, line: List<LatLng>): Double {
        val kx = 111320 * Math.cos(Math.toRadians(p.latitude))
        val ky = 110540.0
        return line.zipWithNext().minOfOrNull { (a, b) ->
            val ax = (a.longitude - p.longitude) * kx
            val ay = (a.latitude - p.latitude) * ky
            val dx = (b.longitude - a.longitude) * kx
            val dy = (b.latitude - a.latitude) * ky
            val len = dx * dx + dy * dy
            val t = if (len == 0.0) 0.0 else (-(ax * dx + ay * dy) / len).coerceIn(0.0, 1.0)
            Math.hypot(ax + t * dx, ay + t * dy)
        } ?: 0.0
    }

    private fun say(text: String) { voice.speak(text, TextToSpeech.QUEUE_ADD, null, text) }
    private fun toast(text: String) { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }

    @Deprecated("Requis avant Android 11")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    override fun onStart() { super.onStart(); mapView.onStart(); startGps() }
    override fun onResume() { super.onResume(); mapView.onResume() }
    override fun onPause() { mapView.onPause(); super.onPause() }
    override fun onStop() {
        getSystemService(LocationManager::class.java).removeUpdates(this)
        mapView.onStop()
        super.onStop()
    }
    override fun onLowMemory() { super.onLowMemory(); mapView.onLowMemory() }
    override fun onDestroy() { voice.shutdown(); mapView.onDestroy(); super.onDestroy() }
}
