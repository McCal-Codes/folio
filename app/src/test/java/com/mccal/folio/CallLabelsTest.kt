package com.mccal.folio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Calling apps without CallStyle are matched by their buttons' labels ([CallControls.matches]). */
class CallLabelsTest {
    @Test fun `english labels still match`() {
        assertTrue(CallControls.matches(CallControls.Kind.ANSWER, "Answer"))
        assertTrue(CallControls.matches(CallControls.Kind.DECLINE, "Decline"))
        assertTrue(CallControls.matches(CallControls.Kind.HANG_UP, "End call"))
    }

    @Test fun `italian labels match`() {
        assertTrue(CallControls.matches(CallControls.Kind.ANSWER, "Rispondi"))
        assertTrue(CallControls.matches(CallControls.Kind.ANSWER, "ACCETTA"))
        assertTrue(CallControls.matches(CallControls.Kind.DECLINE, "Rifiuta"))
        assertTrue(CallControls.matches(CallControls.Kind.HANG_UP, "Termina chiamata"))
        assertTrue(CallControls.matches(CallControls.Kind.SPEAKER, "Vivavoce"))
    }

    @Test fun `end and answer is not a hang up`() {
        assertFalse(CallControls.matches(CallControls.Kind.HANG_UP, "Termina e rispondi"))
    }

    @Test fun `answer and decline are never mixed up`() {
        assertFalse(CallControls.matches(CallControls.Kind.ANSWER, "Rifiuta"))
        assertFalse(CallControls.matches(CallControls.Kind.DECLINE, "Rispondi"))
    }
}
