package dev.glass.soundbar

import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import sun.misc.Unsafe

class PluginFieldScanTest {
    private class FakeViewRootManager

    private class KnownLayoutContainer {
        @JvmField var h: View? = null
        @JvmField var q: FakeViewRootManager? = null
    }

    private class RenamedLayoutContainer {
        @JvmField var x: View? = null
        @JvmField var y: Any? = null
    }

    private class MissingVrmContainer {
        @JvmField var h: View? = null
        @JvmField var other: Any? = Any()
    }

    private fun allocateUnmockedView(): View {
        val f = Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = f.get(null) as Unsafe
        return unsafe.allocateInstance(View::class.java) as View
    }

    private class InstantState(@JvmField var b: Boolean, @JvmField val c: View, @JvmField val d: View)
    private class InstantHost(val uiState: InstantState?)

    @Test fun instantBlurOnlyFollowsTheExpandedChild() {
        val small = allocateUnmockedView()
        val large = allocateUnmockedView()
        val state = InstantState(true, small, large)
        val host = InstantHost(state)
        assertEquals(false, InstantContainerFieldScanner.isCompactOrOutgoing(host, large))
        assertEquals(true, InstantContainerFieldScanner.isCompactOrOutgoing(host, small))
        assertEquals(true, InstantContainerFieldScanner.isCompactOrOutgoing(host, allocateUnmockedView()))
        state.b = false
        assertEquals(true, InstantContainerFieldScanner.isCompactOrOutgoing(host, large))
        assertEquals(true, InstantContainerFieldScanner.isCompactOrOutgoing(host, small))
        assertEquals(true, InstantContainerFieldScanner.isCompactOrOutgoing(InstantHost(null), small))
        assertEquals(false, InstantContainerFieldScanner.isCompactOrOutgoing(RenamedLayoutContainer(), large))
    }

    @Test fun resolvesKnownInstantContainerFields() {
        val c = KnownLayoutContainer().apply {
            h = allocateUnmockedView()
            q = FakeViewRootManager()
        }
        val fields = InstantContainerFieldScanner.resolve(c)
        assertNotNull(fields)
        assertEquals("h", fields!!.targetViewField.name)
        assertEquals("q", fields.vrmField.name)
    }

    @Test fun resolvesRenamedInstantContainerFieldsByType() {
        val c = RenamedLayoutContainer().apply {
            x = allocateUnmockedView()
            y = FakeViewRootManager()
        }
        val fields = InstantContainerFieldScanner.resolve(c)
        assertNotNull(fields)
        assertEquals("x", fields!!.targetViewField.name)
        assertEquals("y", fields.vrmField.name)
    }

    @Test fun returnsNullWhenViewRootManagerMissing() {
        val c = MissingVrmContainer().apply {
            h = allocateUnmockedView()
        }
        assertNull(InstantContainerFieldScanner.resolve(c))
    }
}
