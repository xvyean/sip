package com.example.sip0.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DesktopVideoGridDimensionsTest {
    @Test
    fun balancesColumnsAgainstTheAvailableArea() {
        // A single tile always fills the whole area.
        assertEquals(1 to 1, desktopVideoGridDimensions(count = 1, areaAspect = 1.78))

        // A wide window places two tiles side by side instead of stacking them.
        assertEquals(2 to 1, desktopVideoGridDimensions(count = 2, areaAspect = 1.78))

        // Four tiles on a wide window form a balanced 2x2 grid.
        assertEquals(2 to 2, desktopVideoGridDimensions(count = 4, areaAspect = 1.78))

        // Six tiles on a wide window form a 3x2 grid.
        assertEquals(3 to 2, desktopVideoGridDimensions(count = 6, areaAspect = 1.78))

        // Nine tiles on a wide window form a 3x3 grid that fits on one screen.
        assertEquals(3 to 3, desktopVideoGridDimensions(count = 9, areaAspect = 1.78))

        // A tall window keeps a small group stacked in a single column.
        assertEquals(1 to 2, desktopVideoGridDimensions(count = 2, areaAspect = 0.56))
    }
}
