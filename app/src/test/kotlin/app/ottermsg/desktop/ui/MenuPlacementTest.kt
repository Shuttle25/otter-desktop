package app.ottermsg.desktop.ui

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import app.ottermsg.desktop.ui.theme.MenuPlacement
import org.junit.Assert.assertEquals
import org.junit.Test

class MenuPlacementTest {
    private val window = IntSize(1000, 700)
    private val menu = IntSize(200, 150)

    @Test fun opensDownRightOfThePointer() = assertEquals(IntOffset(300, 200), MenuPlacement.place(IntOffset(300, 200), window, menu))

    @Test fun flipsLeftAtTheRightEdge() = assertEquals(IntOffset(750, 200), MenuPlacement.place(IntOffset(950, 200), window, menu))

    @Test fun flipsUpAtTheBottom() = assertEquals(IntOffset(300, 500), MenuPlacement.place(IntOffset(300, 650), window, menu))

    @Test fun neverLeavesTheWindow() = assertEquals(IntOffset(0, 0), MenuPlacement.place(IntOffset(100, 100), IntSize(150, 120), menu))

    @Test fun aButtonsMenuGoesBelowElseAbove() {
        val below = MenuPlacement.below
        assertEquals(IntOffset(40, 64), below.calculatePosition(IntRect(40, 20, 88, 60), window, LayoutDirection.Ltr, menu))
        assertEquals(IntOffset(40, 496), below.calculatePosition(IntRect(40, 650, 88, 690), window, LayoutDirection.Ltr, menu))
        assertEquals(IntOffset(800, 64), below.calculatePosition(IntRect(950, 20, 998, 60), window, LayoutDirection.Ltr, menu))
    }
}
