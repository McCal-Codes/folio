package com.mccal.folio

import android.graphics.RuntimeShader
import com.mccal.folio.duet.DuetShader
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The fold's shaders are text until a phone compiles them, and a mistake there throws the first time someone folds. DuetClipTest
 * checks the arithmetic in Kotlin; this hands the real sources to the real compiler, so a slip in the shader's own text
 * (a misspelled name, a template that prints a number the language cannot read) fails here and not on a phone.
 *
 * The compiler the tests run on is older than a phone's: it reads a picture with `sample(content, p)` where Android 13 and up
 * write `content.eval(p)`. Only that one spelling is swapped before compiling; everything else is the source as shipped.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DuetShaderCompileTest {
    @Test fun `both fold shaders compile`() {
        assertEquals(2, DuetShader.SOURCES.size)
        for (source in DuetShader.SOURCES) RuntimeShader(source.replace("content.eval(", "sample(content, "))
    }

    @Test fun `the compiler does refuse a broken shader, so the test above means something`() {
        val refused = runCatching { RuntimeShader("half4 main(float2 p) { return nothingByThisName(p); }") }.isFailure
        assertEquals(true, refused)
    }
}
