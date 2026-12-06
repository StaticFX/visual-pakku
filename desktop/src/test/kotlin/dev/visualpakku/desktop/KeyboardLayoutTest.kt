package dev.visualpakku.desktop

import dev.visualpakku.desktop.ui.KbLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeyboardLayoutTest {
    @Test fun `typed characters map to the game's US places`() {
        // QWERTZ: Y and Z swap, the umlauts sit where ; ' [ are
        assertEquals("key.keyboard.z", KbLayout.DE.keyFor('y'))
        assertEquals("key.keyboard.y", KbLayout.DE.keyFor('Z'))
        assertEquals("key.keyboard.semicolon", KbLayout.DE.keyFor('ö'))
        assertEquals("key.keyboard.a", KbLayout.DE.keyFor('a'))
        assertEquals("key.keyboard.5", KbLayout.DE.keyFor('5'))
        // AZERTY: A/Q and Z/W swap, M is right of L, the number row types symbols
        assertEquals("key.keyboard.q", KbLayout.FR.keyFor('a'))
        assertEquals("key.keyboard.semicolon", KbLayout.FR.keyFor('m'))
        assertEquals("key.keyboard.2", KbLayout.FR.keyFor('é'))
        // US: letters as they are, punctuation left to the key code
        assertEquals("key.keyboard.z", KbLayout.US.keyFor('z'))
        assertNull(KbLayout.US.keyFor(';'))
    }

    @Test fun `places are named as the layout prints them`() {
        assertEquals("Y", KbLayout.DE.label("z"))
        assertEquals("Ä", KbLayout.DE.label("apostrophe"))
        assertNull(KbLayout.US.label("z"))
    }
}
