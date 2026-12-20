package io.github.king0james0.a0pocket.python

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** O6: a phone with no 64-bit ABI that python.org ships gets the one sentence. CONTROL: a 64-bit phone gets none. */
class PythonRuntimeTest {
    @Test fun a32BitPhoneGetsTheSentence() {
        assertEquals(PythonRuntime.NEEDS_64_BIT, PythonRuntime.unavailableReason(arrayOf("armeabi-v7a", "armeabi")))
        assertEquals(PythonRuntime.NEEDS_64_BIT, PythonRuntime.unavailableReason(arrayOf("x86")))
    }

    @Test fun a64BitPhoneRunsItsOwnAbi() {
        assertNull(PythonRuntime.unavailableReason(arrayOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertEquals("arm64-v8a", PythonRuntime.abiFor(arrayOf("arm64-v8a", "armeabi-v7a")))
        assertEquals("x86_64", PythonRuntime.abiFor(arrayOf("x86_64", "x86", "arm64-v8a")))
    }
}
