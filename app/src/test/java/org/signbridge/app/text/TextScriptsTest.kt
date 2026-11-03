package org.signbridge.app.text

import org.junit.Assert.assertEquals
import org.junit.Test

class TextScriptsTest {

    @Test
    fun `classifies Arabic, Latin, mixed and letterless text`() {
        assertEquals(TextScript.ARABIC, TextScripts.of("السلام عليكم"))
        assertEquals(TextScript.ARABIC, TextScripts.of("سَلامٌ ١٢٣؟"))
        assertEquals(TextScript.LATIN, TextScripts.of("Good morning, 2026!"))
        assertEquals(TextScript.MIXED, TextScripts.of("موعد الـ deadline غدًا"))
        assertEquals(TextScript.NONE, TextScripts.of("123 ... ؟"))
        assertEquals(TextScript.NONE, TextScripts.of(""))
    }
}
