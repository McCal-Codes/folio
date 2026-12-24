package com.mccal.folio

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What Fold Live is told about StandBy 2: one yes or no, and yes only while it is installed and on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeSnapshotStandByTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun answer(installed: Boolean, on: Boolean): Int {
        val state = JSONObject().put("installedTweaks", JSONArray().apply { if (installed) put(STANDBY2_ID) }).put("standBy2", on)
        context.getSharedPreferences(SettingKeys.PREFS, 0).edit().putString(SettingKeys.STATE, state.toString()).commit()
        val provider = Robolectric.buildContentProvider(HomeSnapshotProvider::class.java).create().get()
        return provider.query(Uri.parse("content://folio.test/standby"), null, null, null, null)!!.use {
            assertEquals(listOf("standby2"), it.columnNames.toList()); assertEquals(1, it.count)
            it.moveToFirst(); it.getInt(0)
        }
    }

    @Test fun `it is on only when installed, switched on and open in this build`() {
        assertEquals(if (FeatureGate.STANDBY_2.isOpen(context)) 1 else 0, answer(installed = true, on = true))
        assertEquals(0, answer(installed = true, on = false))
        assertEquals(0, answer(installed = false, on = true))
    }
}
