package com.anahi.app.anim

import com.anahi.app.data.Frame
import com.anahi.app.data.Ground
import com.anahi.app.data.Motion
import kotlin.math.*

/**
 * Maniquí 3D procedural: réplica exacta de server/public/js/mannequin.js
 * (cinemática directa + interpolación de vectores de dirección + proyección en perspectiva).
 * Sin dependencias de Android para poder probarlo en la JVM.
 */
data class V3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun times(k: Float) = V3(x * k, y * k, z * k)
    fun len() = sqrt(x * x + y * y + z * z)
}

object Rig {
    const val hipW = 0.095f; const val thigh = 0.44f; const val shin = 0.43f; const val foot = 0.15f; const val torso = 0.5f
    const val shoulderW = 0.19f; const val upper = 0.29f; const val fore = 0.26f; const val hand = 0.08f; const val neck = 0.06f; const val headR = 0.11f
}

private val DEF_SEG = mapOf("thigh" to floatArrayOf(0f, 4f), "shin" to floatArrayOf(0f, 4f), "foot" to floatArrayOf(90f, 0f), "arm" to floatArrayOf(6f, 90f), "fore" to floatArrayOf(8f, 40f))
private val SEGS = listOf("thigh", "shin", "foot", "arm", "fore")
private val SIDES = listOf("L" to 1f, "R" to -1f)
private fun rad(d: Float) = d * PI.toFloat() / 180f

fun dir(e: Float, az: Float, side: Float): V3 {
    val se = sin(rad(e))
    return V3(side * se * sin(rad(az)), -cos(rad(e)), se * cos(rad(az)))
}

/** Pose resuelta: escalares + un vector unitario por segmento y lado (p. ej. "thighL"). */
class Pose(val trunk: Float, val pitch: Float, val rootZ: Float, val segs: Map<String, V3>)

private fun segOf(f: Frame, name: String, side: String): FloatArray = f.segs[name + side] ?: f.segs[name] ?: DEF_SEG.getValue(name)

fun computePoints(pose: Pose, ground: Ground = Ground.Feet): Map<String, V3> {
    val tr = rad(pose.trunk)
    val t = V3(0f, cos(tr), sin(tr))
    val p = linkedMapOf<String, V3>()
    p["pelvis"] = V3(0f, 0f, 0f)
    p["neck"] = p["pelvis"]!! + t * Rig.torso
    p["head"] = p["neck"]!! + t * (Rig.neck + Rig.headR)
    for ((k, s) in SIDES) {
        p["shoulder$k"] = p["neck"]!! + V3(s * Rig.shoulderW, 0f, 0f) + t * -0.04f
        p["hip$k"] = V3(s * Rig.hipW, 0f, 0f)
        p["knee$k"] = p["hip$k"]!! + pose.segs.getValue("thigh$k") * Rig.thigh
        p["ankle$k"] = p["knee$k"]!! + pose.segs.getValue("shin$k") * Rig.shin
        val fd = pose.segs.getValue("foot$k")
        p["toe$k"] = p["ankle$k"]!! + fd * Rig.foot
        p["heel$k"] = p["ankle$k"]!! + fd * -0.05f
        p["elbow$k"] = p["shoulder$k"]!! + pose.segs.getValue("arm$k") * Rig.upper
        val ad = pose.segs.getValue("fore$k")
        p["wrist$k"] = p["elbow$k"]!! + ad * Rig.fore
        p["hand$k"] = p["wrist$k"]!! + ad * Rig.hand
    }
    val pr = rad(pose.pitch); val c = cos(pr); val sn = sin(pr)
    for (k in p.keys.toList()) { val v = p[k]!!; p[k] = V3(v.x, v.y * c - v.z * sn, v.y * sn + v.z * c) }
    val dy = when (ground) {
        is Ground.Pelvis -> ground.y - p["pelvis"]!!.y
        is Ground.Hands -> ground.y - (p["handL"]!!.y + p["handR"]!!.y) / 2
        else -> {
            val keys = if (ground is Ground.Lowest) p.keys.toList() else listOf("toeL", "toeR", "heelL", "heelR")
            -keys.minOf { k -> p[k]!!.y - if (k == "head") Rig.headR else 0.03f }
        }
    }
    for (k in p.keys.toList()) { val v = p[k]!!; p[k] = V3(v.x, v.y + dy, v.z + pose.rootZ) }
    return p
}

private fun ease(u: Float) = 0.5f - 0.5f * cos(PI.toFloat() * u)

class Sample(val pose: Pose, val frame: Frame, val index: Int)

fun samplePose(m: Motion, phase0: Float): Sample {
    val fr = m.frames
    val phase = ((phase0 % 1f) + 1f) % 1f
    var i = fr.size - 1
    for (j in fr.indices) if (fr[j].t <= phase) i = j
    val a = fr[i]; val b = fr[(i + 1) % fr.size]
    val tb = if (i + 1 < fr.size) b.t else 1f
    val u = ease((phase - a.t) / max(1e-6f, tb - a.t))
    fun sc(k: String) = (a.scalars[k] ?: 0f) + ((b.scalars[k] ?: 0f) - (a.scalars[k] ?: 0f)) * u
    val segs = HashMap<String, V3>(20)
    for (s in SEGS) for ((side, sg) in SIDES) {
        val ea = segOf(a, s, side); val eb = segOf(b, s, side)
        val da = dir(ea[0], ea[1], sg); val db = dir(eb[0], eb[1], sg)
        val v = V3(da.x + (db.x - da.x) * u, da.y + (db.y - da.y) * u, da.z + (db.z - da.z) * u)
        val len = v.len()
        segs[s + side] = if (len < 0.25f) dir(ea[0] + (eb[0] - ea[0]) * u, ea[1] + (eb[1] - ea[1]) * u, sg) else v * (1f / len)
    }
    return Sample(Pose(sc("trunk"), sc("pitch"), sc("rootZ"), segs), a, i)
}

fun motionPoints(m: Motion, phase: Float): Pair<Map<String, V3>, Sample> {
    val s = samplePose(m, phase)
    return computePoints(s.pose, m.ground) to s
}

data class Camera(val yawDeg: Float = 30f, val elevDeg: Float = 12f, val dist: Float = 4.2f, val target: V3 = V3(0f, 0.85f, 0f))

data class Projected(val x: Float, val y: Float, val s: Float, val depth: Float)

fun project(p: V3, cam: Camera, w: Float, h: Float): Projected {
    var x = p.x - cam.target.x; var y = p.y - cam.target.y; var z = p.z - cam.target.z
    val yaw = rad(cam.yawDeg); val cy = cos(yaw); val sy = sin(yaw)
    val nx = x * cy + z * sy; val nz = -x * sy + z * cy; x = nx; z = nz
    val el = rad(cam.elevDeg); val ce = cos(el); val se = sin(el)
    val ny = y * ce - z * se; val nz2 = y * se + z * ce; y = ny; z = nz2
    val depth = cam.dist - z
    val s = min(w, h) * 1.25f / depth
    return Projected(w / 2 + x * s, h * 0.55f - y * s, s, depth)
}

/** Encuadre sugerido (centro y distancia) para ver el movimiento completo. */
fun frameMotion(m: Motion): Camera {
    var mn = V3(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE); var mx = V3(-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
    for (i in 0 until 12) for (p in motionPoints(m, i / 12f).first.values) {
        mn = V3(min(mn.x, p.x), min(mn.y, p.y), min(mn.z, p.z)); mx = V3(max(mx.x, p.x), max(mx.y, p.y), max(mx.z, p.z))
    }
    val size = maxOf(mx.y - mn.y, mx.z - mn.z, mx.x - mn.x)
    return Camera(target = V3((mn.x + mx.x) / 2, (mn.y + mx.y) / 2, (mn.z + mx.z) / 2), dist = max(2.6f, size * 2.2f))
}
