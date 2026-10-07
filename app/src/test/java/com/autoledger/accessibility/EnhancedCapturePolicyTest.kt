package com.autoledger.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancedCapturePolicyTest {

    @Test
    fun enabledSystemServiceProcessesAutomaticallyWhenAutoBookkeepingIsOn() {
        assertTrue(EnhancedCapturePolicy.shouldProcessServiceEvent(autoLedgerEnabled = true))
    }

    @Test
    fun autoBookkeepingMasterSwitchStillStopsAccessibilityProcessing() {
        assertFalse(EnhancedCapturePolicy.shouldProcessServiceEvent(autoLedgerEnabled = false))
    }
}
