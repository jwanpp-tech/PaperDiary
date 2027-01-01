package app.paperdiary.core

import app.paperdiary.core.geom.Cells
import app.paperdiary.core.geom.Grid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetPlacementTest {
    @Test fun bottomRightFitsWithinPaper() {
        val target = Grid.box(3, 5, 1, 1).center
        assertEquals(Cells(2, 4, 2, 2), Cells(0, 0, 2, 2).covering(target, emptyList()))
    }

    @Test fun cannotRelocateToUnrelatedSpace() {
        val target = Grid.box(0, 0, 1, 1).center
        assertNull(Cells(0, 0, 2, 2).covering(target, listOf(Cells(1, 0, 1, 1))))
    }
}
