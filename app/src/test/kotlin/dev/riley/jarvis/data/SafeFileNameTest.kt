package dev.riley.jarvis.data

import dev.riley.jarvis.data.attachments.LocalAttachmentStore.Companion.safeFileName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SafeFileNameTest {
    @Test fun `keeps a normal name`() = assertEquals("notes v2.pdf", safeFileName("notes v2.pdf", "application/pdf"))

    @Test fun `cannot escape the attachments folder`() {
        val name = safeFileName("../../shared_prefs/x.xml", "text/xml")
        assertFalse(name.contains('/'))
        assertFalse(name.startsWith("."))
    }

    @Test fun `odd characters become underscores`() = assertEquals("a_b_c.txt", safeFileName("a:b*c.txt", "text/plain"))

    @Test fun `empty names get a fallback`() =
        assertEquals("attachment", safeFileName("...", "application/x-unknown") { null })

    @Test fun `a missing extension comes from the type`() =
        assertEquals("scan.pdf", safeFileName("scan", "application/pdf") { if (it == "application/pdf") "pdf" else null })
}
