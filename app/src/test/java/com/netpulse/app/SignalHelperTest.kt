package com.netpulse.app

import com.netpulse.app.data.ConnectionKind
import com.netpulse.app.data.DnsPresets
import com.netpulse.app.data.SignalQuality
import com.netpulse.app.monitor.SignalHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignalHelperTest {

    @Test
    fun validatesIpv4Correctly() {
        assertTrue(DnsPresets.isValidIpv4("1.1.1.1"))
        assertTrue(DnsPresets.isValidIpv4("149.112.112.112"))
        assertFalse(DnsPresets.isValidIpv4("256.1.1.1"))
        assertFalse(DnsPresets.isValidIpv4("01.1.1.1"))
        assertFalse(DnsPresets.isValidIpv4("1.2.3"))
        assertFalse(DnsPresets.isValidIpv4("not.an.ip.addr"))
    }

    @Test
    fun classifiesWifiAndCellularSignalStrength() {
        assertEquals(SignalQuality.EXCELLENT, SignalHelper.classifyWifiDbm(-50))
        assertEquals(SignalQuality.GOOD, SignalHelper.classifyWifiDbm(-62))
        assertEquals(SignalQuality.FAIR, SignalHelper.classifyWifiDbm(-74))
        assertEquals(SignalQuality.POOR, SignalHelper.classifyWifiDbm(-85))

        assertEquals(SignalQuality.EXCELLENT, SignalHelper.classifyCellularDbm(-80))
        assertEquals(SignalQuality.GOOD, SignalHelper.classifyCellularDbm(-94))
        assertEquals(SignalQuality.FAIR, SignalHelper.classifyCellularDbm(-105))
        assertEquals(SignalQuality.POOR, SignalHelper.classifyCellularDbm(-118))
    }

    @Test
    fun diagnosesWeakAndStableStatesInEnglishAndRomanUrdu() {
        val (enMsg, enWarn) = SignalHelper.diagnose(
            connected = true,
            hasInternet = true,
            kind = ConnectionKind.CELL_4G,
            quality = SignalQuality.POOR,
            latencyMs = 150,
            packetLossPct = 0,
            romanUrdu = false
        )
        assertTrue(enWarn)
        assertTrue(enMsg.contains("Weak"))

        val (urMsg, urWarn) = SignalHelper.diagnose(
            connected = true,
            hasInternet = true,
            kind = ConnectionKind.CELL_4G,
            quality = SignalQuality.EXCELLENT,
            latencyMs = 42,
            packetLossPct = 0,
            romanUrdu = true
        )
        assertFalse(urWarn)
        assertTrue(urMsg.contains("behtareen"))
    }
}
