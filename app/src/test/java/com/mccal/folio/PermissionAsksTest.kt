package com.mccal.folio

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PermissionAsksTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val location = Manifest.permission.ACCESS_FINE_LOCATION

    @Before fun clean() {
        context.getSharedPreferences("permission_asks", Context.MODE_PRIVATE).edit().clear().commit()
        shadowOf(context as Application).denyPermissions(location)
    }

    @Test fun `a permission never asked for is not blocked`() {
        assertFalse(PermissionAsks.blocked(context, location))
    }

    @Test fun `a refusal Android keeps is remembered for the next time the screen opens`() {
        PermissionAsks.record(context, location, refusedForGood = true)
        assertTrue(PermissionAsks.blocked(context, location))
    }

    @Test fun `a refusal Android will still ask about again is not kept`() {
        PermissionAsks.record(context, location, refusedForGood = true)
        PermissionAsks.record(context, location, refusedForGood = false)
        assertFalse(PermissionAsks.blocked(context, location))
    }

    @Test fun `turning it on in Settings forgets the refusal, so turning it off later asks again`() {
        PermissionAsks.record(context, location, refusedForGood = true)
        shadowOf(context as Application).grantPermissions(location)
        assertFalse(PermissionAsks.blocked(context, location))
        shadowOf(context as Application).denyPermissions(location)
        assertFalse(PermissionAsks.blocked(context, location))
    }
}
