package com.example.sip0.desktop

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.io.File

class DesktopFilePickerTest {
    @Test
    fun `native dialog selection resolves selected file`() {
        assertEquals(
            File("C:/Users/test/Pictures", "photo.png"),
            selectedNativeDialogFile("C:/Users/test/Pictures", "photo.png")
        )
    }

    @Test
    fun `native dialog selection returns null when cancelled`() {
        assertNull(selectedNativeDialogFile("C:/Users/test/Pictures", null))
        assertNull(selectedNativeDialogFile("C:/Users/test/Pictures", ""))
    }
}
