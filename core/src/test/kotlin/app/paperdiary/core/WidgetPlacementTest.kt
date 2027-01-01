package app.paperdiary.core

import app.paperdiary.core.geom.Cells
import app.paperdiary.core.geom.Grid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetPlacementTest {
    @Test fun otherPagePrefersSameSlotThenRowOrder() {
        val w = Cells(2, 4, 2, 2)
        assertEquals(w, w.onOtherPage(emptyList()))
        assertEquals(Cells(1, 0, 2, 2), w.onOtherPage(listOf(w, Cells(0, 0, 1, 1))))
        assertNull(w.onOtherPage(listOf(Cells(0, 0, 4, 6))))
    }

    @Test fun bottomRightFitsWithinPaper() {
        val target = Grid.box(3, 5, 1, 1).center
        assertEquals(Cells(2, 4, 2, 2), Cells(0, 0, 2, 2).covering(target, emptyList()))
    }

    @Test fun cannotRelocateToUnrelatedSpace() {
        val target = Grid.box(0, 0, 1, 1).center
        assertNull(Cells(0, 0, 2, 2).covering(target, listOf(Cells(1, 0, 1, 1))))
    }
}
