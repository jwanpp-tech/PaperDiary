package app.paperdiary.core

import app.paperdiary.core.binder.*
import app.paperdiary.core.geom.Cells
import app.paperdiary.core.template.BuiltinTemplates
import org.junit.Assert.*
import org.junit.Test

class SpreadLayoutTest {
    @Test fun pairAfterOddPage() {
        val pages = listOf("무지", "위클리 올인원", "위클리 올인원 (오른쪽)", "메모")
            .mapIndexed { i, title -> Leaf(PageKind.FREE, "F$i", title) }
        assertEquals(listOf(listOf(0), listOf(1,2), listOf(3)), spreadsOf(pages, true))
        assertEquals(4, spreadsOf(pages, false).size)
        assertEquals("MONTH_CAL", BuiltinTemplates.byId("monthly")!!.layout.widgets.single().type)
    }

    @Test fun fullWidthMoveLeavesSpaceForTwoSmallBlocks() {
        val taken = mutableListOf(Cells(0,2,4,4))
        for (x in listOf(0,2)) {
            val placed = Cells(x,4,2,2).vacant(taken)!!
            assertEquals(Cells(x,0,2,2), placed)
            taken += placed
        }
        assertNull(Cells(0,0,1,1).vacant(taken))
    }
}
