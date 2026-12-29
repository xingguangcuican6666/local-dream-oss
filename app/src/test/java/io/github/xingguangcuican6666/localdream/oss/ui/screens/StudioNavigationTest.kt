package io.github.xingguangcuican6666.localdream.oss.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class StudioNavigationTest {
    private val chat = StudioLocation("first")
    private val gallery = chat.copy(gallery = true)
    private val branch = StudioLocation("second")

    @Test
    fun backFromGalleryEditRestoresGalleryThenChat() {
        val trail = StudioTrail()
        trail.visit(chat, gallery)
        trail.visit(gallery, branch)
        trail.visit(branch, branch)
        assertEquals(gallery, trail.pop())
        assertEquals(chat, trail.pop())
        assertFalse(trail.canGoBack)
    }

    @Test
    fun deletedChatCannotBeReopenedThroughGalleryHistory() {
        val trail = StudioTrail()
        trail.visit(chat, gallery)
        trail.visit(gallery, branch)
        trail.forget(chat.chat)
        assertNull(trail.pop())
    }
}
