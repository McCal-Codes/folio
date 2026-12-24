package com.mccal.folio

import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Folio's fold helper lies over Home in every fold: the tent's light has to live through it, and end for any other app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeInFrontTest {
    @Test fun `home under Folio's own fold helper is still in front`() {
        assertTrue(homeInFront(Lifecycle.State.RESUMED, foldHelperUp = false))
        assertTrue("paused by the helper", homeInFront(Lifecycle.State.STARTED, foldHelperUp = true))
        assertFalse("paused by something else", homeInFront(Lifecycle.State.STARTED, foldHelperUp = false))
        assertFalse("behind another app", homeInFront(Lifecycle.State.CREATED, foldHelperUp = true))
    }

    @Test fun `the helper says it is there from when it is asked for until it is gone`() {
        FoldBridgeActivity.start(ApplicationProvider.getApplicationContext())
        assertTrue("before Android has started it, when Home pauses", FoldBridgeActivity.overHome.value)
        val helper = Robolectric.buildActivity(FoldBridgeActivity::class.java).setup()
        assertTrue(FoldBridgeActivity.overHome.value)
        FoldBridgeActivity.cancel()
        helper.pause().stop().destroy()
        assertFalse(FoldBridgeActivity.overHome.value)
    }
}
