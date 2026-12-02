package com.v2ray.ang.ui.mobile.main.component

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.compose.V2pher
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v2pher: the sums of the globe, apart from the drawing, so that they can be tested without a screen. Angles are in
 * degrees: latitude north, longitude east.
 */
object GlobeMath {
    /** A place on the globe. */
    data class Place(val lat: Double, val lon: Double)

    /** A point of the sphere on the unit disc: x to the right, y up, z towards the viewer (above 0 it is in view). */
    data class Point(val x: Double, val y: Double, val z: Double)

    /** Where the globe looks while nothing is connected. */
    const val IDLE_LATITUDE = 20.0

    /**
     * Where the place at [lat], [lon] is seen when the globe faces [centerLat], [centerLon]: the same projection the
     * desktop globe uses (orthographic).
     */
    fun project(lat: Double, lon: Double, centerLat: Double, centerLon: Double): Point {
        val la = Math.toRadians(lat)
        val dl = Math.toRadians(lon - centerLon)
        val la0 = Math.toRadians(centerLat)
        val sinLat = sin(la)
        val cosLat = cos(la)
        val sin0 = sin(la0)
        val cos0 = cos(la0)
        val cosDl = cos(dl)
        return Point(
            x = cosLat * sin(dl),
            y = cos0 * sinLat - sin0 * cosLat * cosDl,
            z = sin0 * sinLat + cos0 * cosLat * cosDl,
        )
    }

    /** How far to turn from the longitude [from] to [to], the short way round: from -180 up to 180, east positive. */
    fun turn(from: Double, to: Double): Double {
        var d = (to - from) % 360.0
        if (d >= 180.0) d -= 360.0
        if (d < -180.0) d += 360.0
        return d
    }

    /**
     * The latitude the globe faces to show a place at [lat]: a little from above, and never from near a pole, where
     * the picture is hard to read.
     */
    fun viewLatitude(lat: Double): Double = (lat + 6.0).coerceIn(-50.0, 55.0)

    /** The share of the way to go in [seconds] when easing at [rate]: fast at first, slow at the end. */
    fun easeShare(seconds: Double, rate: Double): Double = (1.0 - exp(-seconds * rate)).coerceIn(0.0, 1.0)

    /** The angle between [a] and [b] seen from the middle of the globe, in radians: 0 for one place, pi for opposite ones. */
    fun apart(a: Place, b: Place): Double {
        val la = Math.toRadians(a.lat)
        val lb = Math.toRadians(b.lat)
        val dl = Math.toRadians(b.lon - a.lon)
        return acos((sin(la) * sin(lb) + cos(la) * cos(lb) * cos(dl)).coerceIn(-1.0, 1.0))
    }

    /**
     * The place the share [t] of the way from [a] to [b] along the shortest line over the globe: [a] at 0, [b] at 1.
     * Places too near each other, or opposite, to tell a line by give [a].
     */
    fun between(a: Place, b: Place, t: Double): Place {
        val omega = apart(a, b)
        val sinOmega = sin(omega)
        if (omega < 1e-6 || sinOmega < 1e-6) return a
        val s1 = sin((1.0 - t) * omega) / sinOmega
        val s2 = sin(t * omega) / sinOmega
        val la = Math.toRadians(a.lat)
        val lo = Math.toRadians(a.lon)
        val lb = Math.toRadians(b.lat)
        val lob = Math.toRadians(b.lon)
        val x = s1 * cos(la) * cos(lo) + s2 * cos(lb) * cos(lob)
        val y = s1 * cos(la) * sin(lo) + s2 * cos(lb) * sin(lob)
        val z = s1 * sin(la) + s2 * sin(lb)
        return Place(Math.toDegrees(Math.asin(z.coerceIn(-1.0, 1.0))), Math.toDegrees(atan2(y, x)))
    }

    /**
     * Where the globe turns to, to show the route from [you] to [exit], as the desktop globe does: halfway round
     * between the two in longitude and at the latitude between them, the exit alone when the two are nearly opposite
     * or only it is known, a little east of you when only you are known. Null when neither is known.
     */
    fun facing(exit: Place?, you: Place?): Place? {
        val lat: Double
        val lon: Double
        if (exit != null && you != null && apart(exit, you) < FAR_APART) {
            val le = Math.toRadians(exit.lat)
            val ly = Math.toRadians(you.lat)
            val x = cos(le) * cos(Math.toRadians(exit.lon)) + cos(ly) * cos(Math.toRadians(you.lon))
            val y = cos(le) * sin(Math.toRadians(exit.lon)) + cos(ly) * sin(Math.toRadians(you.lon))
            lat = (exit.lat + you.lat) / 2.0
            lon = Math.toDegrees(atan2(y, x))
        } else if (exit != null) {
            lat = exit.lat
            lon = exit.lon
        } else if (you != null) {
            lat = you.lat
            lon = you.lon - 25.0
        } else {
            return null
        }
        return Place(viewLatitude(lat), lon)
    }

    // Farther apart than this (about 148 degrees) the two ends of a route cannot both be seen
    private const val FAR_APART = 2.58

    /** The two letters of the country the flag [flag] is of; "" when it is no flag. */
    fun codeOfFlag(flag: String?): String {
        if (flag == null || flag.codePointCount(0, flag.length) != 2) return ""
        val first = flag.codePointAt(0)
        val second = flag.codePointAt(Character.charCount(first))
        if (first !in 0x1F1E6..0x1F1FF || second !in 0x1F1E6..0x1F1FF) return ""
        return String(charArrayOf('A' + (first - 0x1F1E6), 'A' + (second - 0x1F1E6)))
    }

    /** The numbers written in [text], separated by commas: the land of the globe, see [HomeGlobeData.LAND]. */
    fun landDots(text: String): ShortArray {
        val parts = text.split(',')
        val out = ShortArray(parts.size)
        var count = 0
        for (part in parts) {
            val value = part.trim().toIntOrNull() ?: continue
            out[count++] = value.toShort()
        }
        // Whole pairs only
        return out.copyOf(count - count % 2)
    }

    // About where the servers of a country are, or its middle: its two letters, latitude, longitude. Good enough for
    // a marker on a small globe; not for measuring.
    private const val PLACES = """
        US 39.8 -98.6
        CA 45.4 -75.7
        MX 23.6 -102.5
        BR -15.8 -47.9
        AR -34.6 -58.4
        CL -33.5 -70.7
        CO 4.6 -74.1
        PE -12.0 -77.0
        VE 10.5 -66.9
        EC -0.2 -78.5
        UY -34.9 -56.2
        PA 9.0 -79.5
        CR 9.9 -84.1
        GB 52.5 -1.5
        IE 53.3 -6.3
        FR 46.2 2.2
        DE 51.2 10.4
        NL 52.1 5.3
        BE 50.5 4.5
        LU 49.8 6.1
        CH 46.8 8.2
        AT 47.5 14.6
        IT 41.9 12.6
        ES 40.4 -3.7
        PT 39.4 -8.2
        SE 59.3 18.1
        NO 59.9 10.8
        FI 60.2 24.9
        DK 55.7 12.6
        IS 64.1 -21.9
        PL 51.9 19.1
        CZ 49.8 15.5
        SK 48.7 19.7
        HU 47.2 19.5
        RO 45.9 25.0
        BG 42.7 25.5
        GR 38.0 23.7
        RS 44.0 21.0
        HR 45.1 15.2
        SI 46.2 15.0
        BA 43.9 17.7
        AL 41.2 20.2
        MK 41.6 21.7
        ME 42.7 19.4
        MD 47.4 28.4
        UA 48.4 31.2
        BY 53.7 27.9
        LT 55.2 23.9
        LV 56.9 24.6
        EE 58.6 25.0
        RU 55.8 37.6
        TR 39.0 35.2
        CY 35.1 33.4
        MT 35.9 14.4
        GE 42.3 43.4
        AM 40.1 45.0
        AZ 40.1 47.6
        KZ 48.0 66.9
        UZ 41.4 64.6
        KG 41.2 74.8
        TJ 38.9 71.3
        TM 38.0 58.4
        AF 34.5 69.2
        IR 32.4 53.7
        IQ 33.2 43.7
        SY 34.8 39.0
        IL 31.5 34.9
        JO 31.0 36.2
        LB 33.9 35.9
        SA 23.9 45.1
        AE 24.5 54.4
        QA 25.4 51.2
        BH 26.0 50.6
        KW 29.3 47.5
        OM 21.5 55.9
        YE 15.6 48.5
        EG 30.0 31.2
        LY 27.0 17.2
        MA 31.8 -7.1
        DZ 28.0 1.7
        TN 33.9 9.5
        NG 9.1 8.7
        GH 7.9 -1.0
        SN 14.7 -17.4
        KE -1.3 36.8
        ET 9.1 40.5
        TZ -6.4 34.9
        ZA -29.0 25.0
        IN 20.6 79.0
        PK 30.4 69.3
        BD 23.7 90.4
        LK 7.9 80.8
        NP 28.4 84.1
        CN 35.9 104.2
        HK 22.3 114.2
        MO 22.2 113.5
        TW 23.7 121.0
        JP 36.2 138.3
        KR 36.5 127.8
        MN 46.9 103.8
        SG 1.35 103.8
        MY 4.2 102.0
        TH 15.9 101.0
        VN 16.0 107.8
        ID -6.2 106.8
        PH 12.9 121.8
        KH 12.6 105.0
        MM 19.8 96.1
        AU -33.9 151.2
        NZ -41.0 174.9
    """

    private val places: Map<String, Place> by lazy {
        val found = HashMap<String, Place>()
        for (line in PLACES.lines()) {
            val words = line.trim().split(' ').filter { it.isNotEmpty() }
            if (words.size != 3) continue
            val lat = words[1].toDoubleOrNull() ?: continue
            val lon = words[2].toDoubleOrNull() ?: continue
            found[words[0]] = Place(lat, lon)
        }
        found
    }

    /** The country codes the globe can mark. */
    fun knownCountries(): Set<String> = places.keys

    /** About where the country [code] names is, two letters in either case; null when the globe does not know it. */
    fun placeOf(code: String?): Place? {
        val letters = code?.trim()?.uppercase().orEmpty()
        if (letters.length != 2) return null
        return places[letters]
    }
}

/**
 * v2pher: the globe of Home, drawn by hand as the desktop one is: a dark disc with a bezel of ticks, orbits with
 * satellites, a grid, and land as dots. It marks where you are ([youCode], a guess of your country, "" when unknown)
 * and, once [connected] and the country the connection comes out in is known ([countryCode], two letters), that
 * country in green, with the route from you to it through the countries of the hops before the exit ([hopCodes],
 * "" for a hop whose country is not known). It turns to face the route; with nothing to face it turns slowly round.
 * [caution] paints the route yellow, as when part of the traffic goes around the connection.
 */
@Composable
fun HomeGlobe(
    countryCode: String,
    connected: Boolean,
    modifier: Modifier = Modifier,
    youCode: String = "",
    hopCodes: List<String> = emptyList(),
    connecting: Boolean = false,
    caution: Boolean = false,
) {
    val context = LocalContext.current
    val mono = remember {
        try {
            context.resources.getFont(R.font.geist_mono_medium)
        } catch (e: Exception) {
            Typeface.MONOSPACE
        }
    }
    val scene = remember { GlobeScene(mono) }
    val look = remember(countryCode, connected, youCode, hopCodes, connecting, caution) {
        GlobeLook.of(countryCode, connected, youCode, hopCodes, connecting, caution)
    }
    // Read only while drawing, so a frame redraws the globe and recomposes nothing
    var time by remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(look) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val elapsed = if (last == 0L) 0.0 else ((now - last) / 1_000_000_000.0).coerceIn(0.0, 0.1)
                last = now
                scene.step(look, elapsed)
                time += elapsed
            }
        }
    }
    Canvas(modifier) {
        scene.draw(this, time, look)
    }
}

/** What the globe shows, worked out once when it changes rather than on every frame. */
private class GlobeLook(
    val exit: GlobeMath.Place?,
    val exitLabel: String,
    val you: GlobeMath.Place?,
    val via: List<GlobeMath.Place>,
    val viaLabels: List<String>,
    /** The places the route goes through, from you to the exit; fewer than two when there is no route to draw. */
    val route: List<GlobeMath.Place>,
    val facing: GlobeMath.Place?,
    val connected: Boolean,
    val connecting: Boolean,
    val accent: Color,
) {
    companion object {
        fun of(countryCode: String, connected: Boolean, youCode: String, hopCodes: List<String>, connecting: Boolean, caution: Boolean): GlobeLook {
            val exit = if (connected) GlobeMath.placeOf(countryCode) else null
            var you = GlobeMath.placeOf(youCode)

            val via = ArrayList<GlobeMath.Place>()
            val viaLabels = ArrayList<String>()
            if (connected || connecting) {
                hopCodes.forEachIndexed { index, code ->
                    val place = GlobeMath.placeOf(code)
                    if (place != null && via.size < MAX_VIA) {
                        via.add(place)
                        viaLabels.add("HOP ${index + 1}, ${code.trim().uppercase()}")
                    }
                }
            }

            // You and the exit in one place: the two markers would sit on each other, so you are drawn a little to
            // the south-west, as on the desktop.
            if (exit != null && you != null && via.isEmpty() && GlobeMath.apart(you, exit) < 0.09) {
                you = GlobeMath.Place((exit.lat - 4.5).coerceIn(-80.0, 80.0), exit.lon - 7.0)
            }

            val route = ArrayList<GlobeMath.Place>()
            if (exit != null && you != null) {
                route.add(you)
                for (place in via) {
                    if (GlobeMath.apart(route[route.size - 1], place) >= 0.03) route.add(place)
                }
                if (route.size == 1 || GlobeMath.apart(route[route.size - 1], exit) >= 0.03) route.add(exit)
            }

            val name = V2pher.countryNameOf(countryCode).uppercase()
            val shown = if (name.length > 14) countryCode.trim().uppercase() else name
            return GlobeLook(
                exit = exit,
                exitLabel = "${V2pher.flagOf(countryCode)} $shown".trim(),
                you = you,
                via = via,
                viaLabels = viaLabels,
                route = route,
                facing = GlobeMath.facing(exit, you),
                connected = connected,
                connecting = connecting,
                accent = if (caution) V2pher.Yellow else V2pher.Green,
            )
        }

        /** More hops than this are not marked: the labels would cover the globe. */
        const val MAX_VIA = 5
    }
}

/** What the globe keeps between frames: where it faces, and the arrays a frame fills again rather than makes anew. */
private class GlobeScene(mono: Typeface) {
    private val count: Int
    private val dotSinLat: FloatArray
    private val dotCosLat: FloatArray
    private val dotSinLon: FloatArray
    private val dotCosLon: FloatArray

    // The land in view, as x, y pairs, by how near the middle of the disc it is: near, between, at the rim
    private val near: FloatArray
    private val between: FloatArray
    private val rim: FloatArray

    // The grid: a line every 30 degrees, drawn from a point every 6
    private val gridSinLat = FloatArray(GRID_LATS)
    private val gridCosLat = FloatArray(GRID_LATS)
    private val gridSinLon = FloatArray(GRID_LONS)
    private val gridCosLon = FloatArray(GRID_LONS)

    // The route, as x, y pairs
    private val route = FloatArray((GlobeLook.MAX_VIA + 2) * (LEG_STEPS + 1) * 2)
    private var routeCount = 0

    private val grid = Path()
    private val routePath = Path()
    private val box = RectF()
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = mono
        color = V2pher.Text.toArgb()
    }
    private val boxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = V2pher.Ground.toArgb()
    }
    private val boxEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = V2pher.Edge.toArgb()
    }
    private val nearColor = V2pher.Text.copy(alpha = 0.82f).toArgb()
    private val betweenColor = V2pher.Text.copy(alpha = 0.5f).toArgb()
    private val rimColor = V2pher.Text.copy(alpha = 0.26f).toArgb()

    private var lat0 = GlobeMath.IDLE_LATITUDE
    private var lon0 = 10.0
    private var faced = false
    private var clock = 0.0

    // One projected point, kept in fields so that projecting makes no object
    private var px = 0f
    private var py = 0f
    private var pz = 0f

    // The facing of the frame being drawn
    private var sin0 = 0f
    private var cos0 = 1f
    private var sinL0 = 0f
    private var cosL0 = 1f

    init {
        val dots = GlobeMath.landDots(HomeGlobeData.LAND)
        count = dots.size / 2
        dotSinLat = FloatArray(count)
        dotCosLat = FloatArray(count)
        dotSinLon = FloatArray(count)
        dotCosLon = FloatArray(count)
        for (i in 0 until count) {
            val lat = Math.toRadians(dots[i * 2] / 10.0)
            val lon = Math.toRadians(dots[i * 2 + 1] / 10.0)
            dotSinLat[i] = sin(lat).toFloat()
            dotCosLat[i] = cos(lat).toFloat()
            dotSinLon[i] = sin(lon).toFloat()
            dotCosLon[i] = cos(lon).toFloat()
        }
        near = FloatArray(count * 2)
        between = FloatArray(count * 2)
        rim = FloatArray(count * 2)
        for (i in 0 until GRID_LATS) {
            val lat = Math.toRadians(-90.0 + i * GRID_STEP)
            gridSinLat[i] = sin(lat).toFloat()
            gridCosLat[i] = cos(lat).toFloat()
        }
        for (i in 0 until GRID_LONS) {
            val lon = Math.toRadians(-180.0 + i * GRID_STEP)
            gridSinLon[i] = sin(lon).toFloat()
            gridCosLon[i] = cos(lon).toFloat()
        }
    }

    /** Turns the globe for the [seconds] gone by: towards what [look] has to show, else slowly round. */
    fun step(look: GlobeLook, seconds: Double) {
        clock += seconds
        val target = look.facing
        if (target != null) {
            // With no connection to show, the globe sways a little about where you are, so that it is not a still picture
            val sway = if (look.connected) 0.0 else 12.0 * sin(clock * 0.25)
            if (!faced) {
                // The first scene is shown as it is; later ones are turned to
                faced = true
                lat0 = target.lat
                lon0 = target.lon + sway
            } else {
                val share = GlobeMath.easeShare(seconds, 3.0)
                lon0 += GlobeMath.turn(lon0, target.lon + sway) * share
                lat0 += (target.lat - lat0) * share
            }
        } else {
            // The way the earth turns, seen from above the equator: the land goes from left to right
            lon0 -= IDLE_DEGREES_PER_SECOND * seconds
            lat0 += (GlobeMath.IDLE_LATITUDE - lat0) * GlobeMath.easeShare(seconds, 1.5)
        }
        // Kept small, so that it stays exact however long the screen is open
        lon0 = GlobeMath.turn(0.0, lon0)
    }

    private fun project(sinLat: Float, cosLat: Float, sinLon: Float, cosLon: Float) {
        val cosDl = cosLon * cosL0 + sinLon * sinL0
        val sinDl = sinLon * cosL0 - cosLon * sinL0
        px = cosLat * sinDl
        py = cos0 * sinLat - sin0 * cosLat * cosDl
        pz = sin0 * sinLat + cos0 * cosLat * cosDl
    }

    fun draw(scope: DrawScope, time: Double, look: GlobeLook) {
        with(scope) {
            val least = min(size.width, size.height)
            // Room around the disc for the bezel and the orbits
            val radius = least / 2f * 0.76f
            if (radius < 24.dp.toPx()) return
            val cx = size.width / 2f
            val cy = size.height / 2f
            val center = Offset(cx, cy)
            val d = 1.dp.toPx()

            val la0 = Math.toRadians(lat0)
            val lo0 = Math.toRadians(lon0)
            sin0 = sin(la0).toFloat()
            cos0 = cos(la0).toFloat()
            sinL0 = sin(lo0).toFloat()
            cosL0 = cos(lo0).toFloat()

            // The disc
            drawCircle(color = V2pher.SurfaceLow, radius = radius, center = center)
            drawCircle(color = V2pher.Edge, radius = radius, center = center, style = Stroke(width = d))

            // The bezel: ticks that turn slowly
            for (i in 0 until TICKS) {
                val angle = i * 2.0 * Math.PI / TICKS + time * 0.02
                val long = i % 6 == 0
                val inner = radius + (if (long) 3f else 5f) * d
                val outer = radius + (if (long) 9f else 7f) * d
                val c = cos(angle).toFloat()
                val s = sin(angle).toFloat()
                drawLine(
                    color = V2pher.Edge,
                    start = Offset(cx + inner * c, cy + inner * s),
                    end = Offset(cx + outer * c, cy + outer * s),
                    strokeWidth = d,
                )
            }

            // The orbits, each with a satellite
            orbit(this, center, radius * 1.12f, 0.26f, -22f, time * 0.14, V2pher.Text, d)
            orbit(this, center, radius * 1.21f, 0.40f, 16f, -time * 0.10, V2pher.Dim, d)
            orbit(this, center, radius * 1.29f, 0.18f, 68f, time * 0.08, V2pher.Text, d)
            orbit(this, center, radius * 1.16f, 0.55f, -58f, -time * 0.06, V2pher.Dim, d)

            // The grid: the half of each line that is in view
            grid.reset()
            var lonIndex = 0
            while (lonIndex < GRID_LONS - 1) {
                var open = false
                for (i in 0 until GRID_LATS) {
                    project(gridSinLat[i], gridCosLat[i], gridSinLon[lonIndex], gridCosLon[lonIndex])
                    open = addToGrid(open, cx, cy, radius)
                }
                lonIndex += GRID_EVERY
            }
            var latIndex = GRID_EVERY
            while (latIndex < GRID_LATS - 1) {
                var open = false
                for (i in 0 until GRID_LONS) {
                    project(gridSinLat[latIndex], gridCosLat[latIndex], gridSinLon[i], gridCosLon[i])
                    open = addToGrid(open, cx, cy, radius)
                }
                latIndex += GRID_EVERY
            }
            drawPath(path = grid, color = V2pher.Edge, alpha = 0.7f, style = Stroke(width = d))

            // The land: brighter towards the middle, fainter at the rim
            var n0 = 0
            var n1 = 0
            var n2 = 0
            for (i in 0 until count) {
                project(dotSinLat[i], dotCosLat[i], dotSinLon[i], dotCosLon[i])
                if (pz <= 0.03f) continue
                val x = cx + radius * px
                val y = cy - radius * py
                if (pz > 0.7f) {
                    near[n0++] = x
                    near[n0++] = y
                } else if (pz > 0.35f) {
                    between[n1++] = x
                    between[n1++] = y
                } else {
                    rim[n2++] = x
                    rim[n2++] = y
                }
            }
            // The dots are about 2.4 degrees apart; their size goes with the size of the globe so they never touch
            val dot = (radius * 0.022f).coerceAtLeast(1.5f)
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                dotPaint.color = rimColor
                dotPaint.strokeWidth = dot * 0.7f
                native.drawPoints(rim, 0, n2, dotPaint)
                dotPaint.color = betweenColor
                dotPaint.strokeWidth = dot * 0.85f
                native.drawPoints(between, 0, n1, dotPaint)
                dotPaint.color = nearColor
                dotPaint.strokeWidth = dot
                native.drawPoints(near, 0, n0, dotPaint)
            }

            // The route from you to the exit, with light travelling along it
            buildRoute(look, cx, cy, radius)
            val points = routeCount / 2
            if (points >= 2) {
                routePath.reset()
                routePath.moveTo(route[0], route[1])
                var i = 2
                while (i < routeCount) {
                    routePath.lineTo(route[i], route[i + 1])
                    i += 2
                }
                drawPath(
                    path = routePath,
                    color = look.accent,
                    alpha = 0.16f,
                    style = Stroke(width = 8f * d, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                drawPath(
                    path = routePath,
                    color = look.accent,
                    alpha = 0.75f,
                    style = Stroke(width = 2f * d, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                for (k in 0 until 3) {
                    val t = (time * 0.42 + k / 3.0) % 1.0
                    val position = t * (points - 1)
                    val index = position.toInt().coerceIn(0, points - 2)
                    val part = (position - index).toFloat()
                    val x = route[index * 2] + (route[index * 2 + 2] - route[index * 2]) * part
                    val y = route[index * 2 + 1] + (route[index * 2 + 3] - route[index * 2 + 1]) * part
                    drawCircle(color = look.accent, radius = 6f * d, center = Offset(x, y), alpha = 0.22f)
                    drawCircle(color = V2pher.Text, radius = 2.2f * d, center = Offset(x, y))
                }
            }

            // The markers, each with its label: you, the hops on the way, and where the connection comes out
            textPaint.textSize = 11.sp.toPx()
            boxEdge.strokeWidth = d
            val you = look.you
            if (you != null) {
                val seen = GlobeMath.project(you.lat, you.lon, lat0, lon0)
                if (seen.z > 0.05) {
                    val at = Offset(cx + radius * seen.x.toFloat(), cy - radius * seen.y.toFloat())
                    drawCircle(color = V2pher.Ground, radius = 5f * d, center = at)
                    drawCircle(color = V2pher.Text, radius = 5f * d, center = at, style = Stroke(width = 2f * d))
                    tag(this, "YOU", at, at.x < cx, look.via.isNotEmpty(), d)
                }
            }
            for (n in look.via.indices) {
                val place = look.via[n]
                val seen = GlobeMath.project(place.lat, place.lon, lat0, lon0)
                if (seen.z <= 0.05) continue
                val at = Offset(cx + radius * seen.x.toFloat(), cy - radius * seen.y.toFloat())
                drawCircle(color = V2pher.Ground, radius = 5f * d, center = at)
                drawCircle(color = V2pher.Text, radius = 5f * d, center = at, style = Stroke(width = 2f * d))
                drawCircle(color = V2pher.Text, radius = 2f * d, center = at)
                // Labels of places close together take turns above and below their markers
                tag(this, look.viaLabels[n], at, at.x < cx, n % 2 == 1, d)
            }
            val exit = look.exit
            if (exit != null) {
                val seen = GlobeMath.project(exit.lat, exit.lon, lat0, lon0)
                if (seen.z > 0.05) {
                    val at = Offset(cx + radius * seen.x.toFloat(), cy - radius * seen.y.toFloat())
                    val phase = ((time % 2.0) / 2.0).toFloat()
                    drawCircle(
                        color = look.accent,
                        radius = (7f + phase * 16f) * d,
                        center = at,
                        alpha = 0.8f * (1f - phase),
                        style = Stroke(width = 1.5f * d),
                    )
                    drawCircle(color = V2pher.Ground, radius = 8f * d, center = at)
                    drawCircle(color = look.accent, radius = 6f * d, center = at)
                    tag(this, look.exitLabel, at, at.x < cx, false, d)
                }
            }
        }
    }

    /** One orbit: an ellipse tilted about the middle of the globe, and a small square going round it. */
    private fun orbit(scope: DrawScope, center: Offset, a: Float, squash: Float, tilt: Float, phase: Double, satellite: Color, d: Float) {
        val b = a * squash
        with(scope) {
            rotate(degrees = tilt, pivot = center) {
                drawOval(
                    color = V2pher.Edge,
                    topLeft = Offset(center.x - a, center.y - b),
                    size = Size(a * 2f, b * 2f),
                    style = Stroke(width = d),
                )
                val x = center.x + a * cos(phase).toFloat()
                val y = center.y + b * sin(phase).toFloat()
                drawRect(color = satellite, topLeft = Offset(x - 2f * d, y - 2f * d), size = Size(4f * d, 4f * d))
            }
        }
    }

    /** Adds the point just projected to the grid when it is in view; tells whether a line is being drawn. */
    private fun addToGrid(open: Boolean, cx: Float, cy: Float, radius: Float): Boolean {
        if (pz <= 0f) return false
        val x = cx + radius * px
        val y = cy - radius * py
        if (open) grid.lineTo(x, y) else grid.moveTo(x, y)
        return true
    }

    /** Works out the points of the route; none when a part of it is round the back: no route rather than half of one. */
    private fun buildRoute(look: GlobeLook, cx: Float, cy: Float, radius: Float) {
        routeCount = 0
        val nodes = look.route
        if (nodes.size < 2) return
        for (n in 0 until nodes.size - 1) {
            if (!addLeg(nodes[n], nodes[n + 1], n > 0, cx, cy, radius)) {
                routeCount = 0
                return
            }
        }
    }

    /**
     * Adds one leg of the route: the shortest line over the globe from [a] to [b], lifted off the surface in the
     * middle. False when a part of it is out of view, or there is no room left for it.
     */
    private fun addLeg(a: GlobeMath.Place, b: GlobeMath.Place, skipFirst: Boolean, cx: Float, cy: Float, radius: Float): Boolean {
        val omega = GlobeMath.apart(a, b)
        val sinOmega = sin(omega)
        if (omega < 0.01 || sinOmega < 1e-6) return false
        val lift = (omega * 0.55).coerceIn(0.07, 0.3)
        val la = Math.toRadians(a.lat)
        val lo = Math.toRadians(a.lon)
        val lb = Math.toRadians(b.lat)
        val lob = Math.toRadians(b.lon)
        val ax = cos(la) * cos(lo)
        val ay = cos(la) * sin(lo)
        val az = sin(la)
        val bx = cos(lb) * cos(lob)
        val by = cos(lb) * sin(lob)
        val bz = sin(lb)
        for (i in (if (skipFirst) 1 else 0)..LEG_STEPS) {
            if (routeCount + 2 > route.size) return false
            val t = i.toDouble() / LEG_STEPS
            val s1 = sin((1.0 - t) * omega) / sinOmega
            val s2 = sin(t * omega) / sinOmega
            val x = s1 * ax + s2 * bx
            val y = s1 * ay + s2 * by
            val z = (s1 * az + s2 * bz).coerceIn(-1.0, 1.0)
            val cosLat = sqrt((1.0 - z * z).coerceAtLeast(0.0))
            val sinLon = if (cosLat < 1e-9) 0.0 else y / cosLat
            val cosLon = if (cosLat < 1e-9) 1.0 else x / cosLat
            project(z.toFloat(), cosLat.toFloat(), sinLon.toFloat(), cosLon.toFloat())
            if (pz < 0.02f) return false
            val h = (1.0 + lift * sin(Math.PI * t)).toFloat()
            route[routeCount++] = cx + radius * h * px
            route[routeCount++] = cy - radius * h * py
        }
        return true
    }

    /** A small label beside a marker, towards the outside of the disc, kept inside the picture. */
    private fun tag(scope: DrawScope, text: String, at: Offset, toLeft: Boolean, below: Boolean, d: Float) {
        if (text.isEmpty()) return
        val width = textPaint.measureText(text) + 16f * d
        val height = 24f * d
        val maxX = (scope.size.width - width - 2f * d).coerceAtLeast(2f * d)
        val maxY = (scope.size.height - height - 2f * d).coerceAtLeast(2f * d)
        val x = (if (toLeft) at.x - 10f * d - width else at.x + 10f * d).coerceIn(2f * d, maxX)
        val y = (if (below) at.y + 8f * d else at.y - height - 8f * d).coerceIn(2f * d, maxY)
        box.set(x, y, x + width, y + height)
        val baseline = box.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
        scope.drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.drawRoundRect(box, 6f * d, 6f * d, boxFill)
            native.drawRoundRect(box, 6f * d, 6f * d, boxEdge)
            native.drawText(text, x + 8f * d, baseline, textPaint)
        }
    }

    private companion object {
        const val GRID_STEP = 6.0
        const val GRID_LATS = 31
        const val GRID_LONS = 61

        /** A line every fifth point: every 30 degrees. */
        const val GRID_EVERY = 5
        const val TICKS = 72

        /** The points of one leg of the route. */
        const val LEG_STEPS = 32

        /** A turn of the globe in a minute and a half. */
        const val IDLE_DEGREES_PER_SECOND = 4.0
    }
}

