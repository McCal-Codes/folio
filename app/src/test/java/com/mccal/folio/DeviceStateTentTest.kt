package com.mccal.folio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceStateTentTest {
    private fun state(id: Int, name: String) = "DeviceState{identifier=$id, name='$name', app_accessible=true, cancel_when_requester_not_on_top=false}"

    @Test fun `the states a Fold8 reports read as tent or not`() {
        assertEquals(true, DeviceStateTent.isTent(state(1, "TENT")))
        for ((id, name) in listOf(0 to "CLOSED", 3 to "OPENED", 2 to "HALF_OPENED", 4 to "CONCURRENT_INNER_DEFAULT", 5 to "CONCURRENT_OUTER_DEFAULT"))
            assertEquals(name, false, DeviceStateTent.isTent(state(id, name)))
    }

    @Test fun `the name decides, not the number, and only the exact word`() {
        assertEquals(true, DeviceStateTent.isTent(state(9, "tent")))
        assertEquals(false, DeviceStateTent.isTent(state(1, "TENT_MODE")))
        assertEquals(false, DeviceStateTent.isTent(state(1, "NOT_TENT")))
    }

    @Test fun `anything unreadable is can't tell`() {
        assertNull(DeviceStateTent.isTent(null))
        assertNull(DeviceStateTent.isTent("DeviceState{}"))
        assertNull(DeviceStateTent.isTent(42))
        assertNull(DeviceStateTent.isTent(""))
    }

    @Test fun `the callback reports state changes and ignores the rest`() {
        val seen = mutableListOf<Boolean?>()
        val me = Any()
        DeviceStateTent.invoke({ seen += it }, me, "onDeviceStateChanged", arrayOf(state(1, "TENT")))
        DeviceStateTent.invoke({ seen += it }, me, "onDeviceStateChanged", arrayOf(state(0, "CLOSED")))
        DeviceStateTent.invoke({ seen += it }, me, "onDeviceStateChanged", arrayOf<Any?>("nonsense"))
        DeviceStateTent.invoke({ seen += it }, me, "onDeviceStateChanged", null)
        DeviceStateTent.invoke({ seen += it }, me, "onSupportedStatesChanged", arrayOf(listOf(state(1, "TENT"))))
        assertEquals(listOf(true, false, null, null), seen)
    }

    @Test fun `the callback answers the Object methods a proxy must`() {
        val me = Any(); val other = Any()
        assertEquals(true, DeviceStateTent.invoke({}, me, "equals", arrayOf(me)))
        assertEquals(false, DeviceStateTent.invoke({}, me, "equals", arrayOf(other)))
        assertEquals(System.identityHashCode(me), DeviceStateTent.invoke({}, me, "hashCode", null))
        assertTrue(DeviceStateTent.invoke({}, me, "toString", null).toString().isNotEmpty())
        assertFalse(DeviceStateTent.invoke({}, me, "equals", null) == true)
    }

    @Test fun `the supported list names a tent or not, and bare numbers say nothing`() {
        assertEquals(true, DeviceStateTent.listsTent(listOf(state(0, "CLOSED"), state(1, "TENT"), state(3, "OPENED"))))
        assertEquals(false, DeviceStateTent.listsTent(listOf(state(0, "CLOSED"), state(3, "OPENED"))))
        assertNull("Android 14 and earlier", DeviceStateTent.listsTent(intArrayOf(0, 1, 2, 3)))
        assertNull(DeviceStateTent.listsTent(emptyList<Any>()))
        assertNull(DeviceStateTent.listsTent(listOf(state(0, "CLOSED"), "nonsense")))
        assertNull(DeviceStateTent.listsTent("DeviceState{name='TENT'}"))
        assertNull(DeviceStateTent.listsTent(null))
    }

    @Test fun `the callback reports the supported list`() {
        val listed = mutableListOf<Boolean?>()
        val me = Any()
        DeviceStateTent.invoke({}, me, "onSupportedStatesChanged", arrayOf(listOf(state(1, "TENT"))), onListed = { listed += it })
        DeviceStateTent.invoke({}, me, "onSupportedStatesChanged", arrayOf(intArrayOf(0, 1)), onListed = { listed += it })
        assertEquals(listOf(true, null), listed)
    }

    @Test fun `a bare number is a tent only against the ids Shizuku saved`() {
        val seen = mutableListOf<Boolean?>()
        val me = Any()
        DeviceStateTent.invoke({ seen += it }, me, "onStateChanged", arrayOf<Any?>(2), tentIds = setOf(2))
        DeviceStateTent.invoke({ seen += it }, me, "onStateChanged", arrayOf<Any?>(3), tentIds = setOf(2))
        DeviceStateTent.invoke({ seen += it }, me, "onStateChanged", arrayOf<Any?>("2"), tentIds = setOf(2))
        DeviceStateTent.invoke({ seen += it }, me, "onStateChanged", null, tentIds = setOf(2))
        assertEquals(listOf(true, false), seen)
    }

    @Test fun `with no saved ids a bare number says nothing at all`() {
        val seen = mutableListOf<Boolean?>()
        assertNull(DeviceStateTent.invoke({ seen += it }, Any(), "onStateChanged", arrayOf<Any?>(1)))
        assertTrue(seen.isEmpty())
    }

    @Test fun `saved ids leave the named callback as it was`() {
        val seen = mutableListOf<Boolean?>()
        DeviceStateTent.invoke({ seen += it }, Any(), "onDeviceStateChanged", arrayOf(state(3, "OPENED")), tentIds = setOf(3))
        assertEquals(listOf<Boolean?>(false), seen)
    }

    @Test fun `the watcher and the Shizuku read agree on every name`() {
        // A name with a digit was unreadable live but readable through Shizuku; both now take any quoted name.
        assertEquals("REAR_DISPLAY_2", DeviceStateTent.name(state(7, "REAR_DISPLAY_2")))
        assertEquals("REAR_DISPLAY_2", DeviceStateNames.parse(state(7, "REAR_DISPLAY_2"))[7])
        for (name in listOf("TENT", "tent", "TENTED", "HALF_OPENED", "")) {
            assertEquals(name, DeviceStateTent.isTentName(name), DeviceStateNames.tentIds(mapOf(1 to name)).isNotEmpty())
        }
        assertFalse(DeviceStateTent.isTentName(null))
    }
}
