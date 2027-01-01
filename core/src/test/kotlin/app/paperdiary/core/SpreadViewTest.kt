package app.paperdiary.core

import app.paperdiary.core.geom.*
import org.junit.Assert.assertEquals
import org.junit.Test

class SpreadViewTest {
    @Test fun storedMillimetresAreStableAtEveryZoom() {
        for (z in listOf(1f, 1.5f, 2f, 4f, 6f)) {
            val v = SpreadView().change(z, 120f, -70f, 0f, 0f, 900f, 800f)
            val screen = Pt((32f * 4 + 3) * z + v.x, (85f * 4 + 5) * z + v.y)
            val saved = PageUnits(4f, 3f, 5f).mm((screen.x - v.x) / z, (screen.y - v.y) / z)
            assertEquals(Pt(32f, 85f), saved)
            val reset = v.change(0.1f, -50f, 40f, 500f, 120f, 900f, 800f)
            assertEquals(1f, reset.zoom)
            assertEquals(0f, reset.x, 0.001f)
            assertEquals(0f, reset.y, 0.001f)
        }
    }
}
