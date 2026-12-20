package com.anahi.app

import com.anahi.app.anim.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** El maniquí Kotlin debe coincidir con la versión web (valores de referencia calculados con mannequin.js). */
class MannequinTest {
    private val m = TestCatalog.catalog.motions

    private fun check(id: String, key: String, x: Float, y: Float, z: Float) {
        val p = motionPoints(m.getValue(id), 0.3f).first.getValue(key)
        assertEquals("$id.$key.x", x, p.x, 2e-3f); assertEquals("$id.$key.y", y, p.y, 2e-3f); assertEquals("$id.$key.z", z, p.z, 2e-3f)
    }

    @Test fun paridad_con_web() {
        check("squat", "handL", 0.2992f, 1.0140f, 0.8128f); check("squat", "toeR", -0.2360f, 0.0300f, 0.3478f)
        check("squat", "head", 0f, 1.2261f, 0.2818f); check("squat", "kneeL", 0.2300f, 0.4236f, 0.3708f)
        check("push_up", "handL", 0.3249f, 0.1995f, 0.1627f); check("push_up", "toeR", -0.0950f, 0.0300f, -0.8311f)
        check("push_up", "head", 0f, 0.6349f, 0.6401f)
        check("kb_swing", "handL", 0.2439f, 1.0189f, 0.6587f); check("kb_swing", "head", 0f, 1.5292f, 0.1814f)
    }

    @Test fun todos_los_movimientos_apoyan_en_el_piso() {
        for ((id, mo) in m) for (i in 0 until 8) {
            val pts = motionPoints(mo, i / 8f).first
            val minY = pts.values.minOf { it.y }
            assertTrue("$id fase $i se hunde: $minY", minY > -0.2f)
            assertTrue("$id NaN", pts.values.none { it.x.isNaN() || it.y.isNaN() || it.z.isNaN() })
        }
    }

    @Test fun proyeccion_centrada() {
        val p = project(V3(0f, 0.85f, 0f), Camera(), 400f, 400f)
        assertEquals(200f, p.x, 0.01f); assertEquals(220f, p.y, 0.01f)
    }
}
