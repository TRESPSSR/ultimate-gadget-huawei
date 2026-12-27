package nodomain.freeyourgadget.gadgetbridge.devices.huawei

import nodomain.freeyourgadget.gadgetbridge.service.DeviceCommunicationService
import nodomain.freeyourgadget.gadgetbridge.service.DeviceSupport
import nodomain.freeyourgadget.gadgetbridge.service.ServiceDeviceSupport
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiBRSupport
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiLESupport
import nodomain.freeyourgadget.gadgetbridge.service.devices.huawei.HuaweiSupportProvider
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.EnumSet

class HuaweiSupportUnwrapTest {
    private val noFlags = EnumSet.noneOf(ServiceDeviceSupport.Flags::class.java)

    @Test
    fun returnsNullForNullAndUnrelatedSupport() {
        assertNull(DeviceCommunicationService.unwrapHuaweiSupportProvider(null))
        val other = mock(DeviceSupport::class.java)
        assertNull(DeviceCommunicationService.unwrapHuaweiSupportProvider(other))
        assertNull(DeviceCommunicationService.unwrapHuaweiSupportProvider(ServiceDeviceSupport(other, noFlags)))
    }

    @Test
    fun unwrapsHuaweiBRSupport() {
        val provider = mock(HuaweiSupportProvider::class.java)
        val br = mock(HuaweiBRSupport::class.java)
        `when`(br.supportProvider).thenReturn(provider)

        assertSame(provider, DeviceCommunicationService.unwrapHuaweiSupportProvider(br))
        assertSame(provider, DeviceCommunicationService.unwrapHuaweiSupportProvider(ServiceDeviceSupport(br, noFlags)))
    }

    @Test
    fun unwrapsNestedHuaweiLESupport() {
        val provider = mock(HuaweiSupportProvider::class.java)
        val le = mock(HuaweiLESupport::class.java)
        `when`(le.supportProvider).thenReturn(provider)

        val wrapped = ServiceDeviceSupport(ServiceDeviceSupport(le, noFlags), noFlags)
        assertSame(provider, DeviceCommunicationService.unwrapHuaweiSupportProvider(le))
        assertSame(provider, DeviceCommunicationService.unwrapHuaweiSupportProvider(wrapped))
    }

    @Test
    fun stopsAtMaxWrapDepth() {
        val provider = mock(HuaweiSupportProvider::class.java)
        val le = mock(HuaweiLESupport::class.java)
        `when`(le.supportProvider).thenReturn(provider)

        var current: DeviceSupport = le
        repeat(9) {
            current = ServiceDeviceSupport(current, noFlags)
        }
        assertNull(DeviceCommunicationService.unwrapHuaweiSupportProvider(current))
    }
}
