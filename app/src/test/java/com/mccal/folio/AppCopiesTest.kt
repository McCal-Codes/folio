package com.mccal.folio

import android.content.ComponentName
import android.graphics.Bitmap
import android.os.UserHandle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A work or second copy of an app has the original's package name. Cabinet, Roll Call and the stacks must not mix the two. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppCopiesTest {
    @get:Rule val compose = createComposeRule()
    private val chat = "com.example.chat"
    private val work: UserHandle = UserHandle.getUserHandleForUid(10 * 100_000 + 10_001)
    private val icon = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    private fun note(key: String, time: Long, user: UserHandle? = null, pkg: String = chat, label: String = if (user == null) "Chat" else "Work Chat") =
        NotificationItem(key, pkg, label, icon, "t", "x", time, true, null, user = user)
    private val own = AppEntry("own", "Chat", icon, ComponentName(chat, "Main"))
    private val copy = AppEntry("copy", "Chat", icon, ComponentName(chat, "Main"), work)
    private val items = listOf(note("a", 3), note("w", 2, work), note("b", 1))

    @Test fun `each copy's panel has only its own notifications`() {
        assertEquals(listOf("a", "b"), panelNotifications(items, own).map { it.key })
        assertEquals(listOf("w"), panelNotifications(items, copy).map { it.key })
    }

    @Test fun `stacks keep the copies apart, with sections and without`() {
        for (sections in listOf(false, true)) {
            val stacks = sectionNotifications(items, sections).flatMap { it.second }.map { stack -> stack.map { it.key } }
            assertEquals(listOf(listOf("a", "b"), listOf("w")), stacks)
        }
    }

    private var groups by mutableStateOf(items.groupBy { it.appKey }.values.toList())
    private var chosen by mutableStateOf<String?>(null)
    private fun row() = compose.setContent { NotificationAppRow(groups, chosen) { chosen = it } }
    private fun left(label: String) = compose.onNodeWithContentDescription(label).getUnclippedBoundsInRoot().left

    @Test fun `a copy is picked on its own, and All brings everything back`() {
        row()
        compose.onNodeWithText("All").assertIsSelected()
        compose.onNodeWithContentDescription("Work Chat").performClick()
        assertEquals(BadgeKey.of(chat, work), chosen)
        compose.onNodeWithText("All").assertIsNotSelected().performClick()
        assertEquals(null, chosen)
    }

    @Test fun `a notification coming in doesn't move the row under a finger`() {
        row()
        compose.onNodeWithContentDescription("Chat").performTouchInput { down(center) }
        compose.waitForIdle()
        groups = listOf(listOf(note("m", 9, pkg = "com.example.mail", label = "Mail"))) + groups.reversed()
        compose.waitForIdle()
        assertTrue("held", left("Chat") < left("Work Chat") && left("Work Chat") < left("Mail"))
        compose.onNodeWithContentDescription("Chat").performTouchInput { up() }
        compose.waitForIdle()
        assertEquals("the app pressed is the one picked", chat, chosen)
        assertTrue("newest first again", left("Mail") < left("Work Chat") && left("Work Chat") < left("Chat"))
    }
}
