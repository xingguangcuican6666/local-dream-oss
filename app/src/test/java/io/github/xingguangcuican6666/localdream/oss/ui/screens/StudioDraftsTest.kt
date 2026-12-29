package io.github.xingguangcuican6666.localdream.oss.ui.screens

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StudioDraftsTest {
    @Test
    fun galleryDraftDoesNotChangeCurrentConversation() {
        val drafts = StudioDrafts()
        drafts.get("old", false).prompt = "unsent"
        val image = File("selected.png")
        val gallery = drafts.get("old", true)
        gallery.target = image
        gallery.prompt = "sunset"
        assertEquals("unsent", drafts.get("old", false).prompt)
        assertNull(drafts.get("old", false).target)

        val next = drafts.startFromGallery()
        assertNotEquals("old", next)
        assertEquals("sunset", drafts.get(next, false).prompt)
        assertEquals(image, drafts.get(next, false).target)
        assertEquals("", drafts.get(next, true).prompt)
        assertNull(drafts.get(next, true).target)
        assertEquals("unsent", drafts.get("old", false).prompt)
    }
}
