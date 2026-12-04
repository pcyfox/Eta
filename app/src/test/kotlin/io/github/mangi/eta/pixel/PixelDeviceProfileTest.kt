package io.github.mangi.eta.pixel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PixelDeviceProfileTest {

    @Test
    fun parsesMagiskRootIdentity() {
        val output = "uid=0(root) gid=0(root) groups=0(root) context=u:r:magisk:s0"
        assertEquals(0, PixelDeviceProfile.parseRootUid(output))
        assertEquals("magisk", PixelDeviceProfile.parseRootDomain(output))
    }

    @Test
    fun parsesUntrustedAppIdentityAsNotRoot() {
        val output = "uid=10393(u0_a393) gid=10393(u0_a393) context=u:r:untrusted_app:s0:c137,c257"
        assertEquals(10393, PixelDeviceProfile.parseRootUid(output))
        assertEquals("untrusted_app", PixelDeviceProfile.parseRootDomain(output))
    }

    @Test
    fun missingIdentityFieldsStayNull() {
        assertNull(PixelDeviceProfile.parseRootUid(""))
        assertNull(PixelDeviceProfile.parseRootDomain("uid=0(root)"))
    }
}
