package com.autoledger.settings

import com.autoledger.portability.BackupFormat
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsCompatibilityTest {

    @Test
    fun currentSettingsNoLongerPersistEnhancedRecognitionOrBasicModeState() {
        val json = BackupFormat.gson.toJson(AppSettings())

        assertFalse(json.contains("enhancedRecognitionEnabled"))
        assertFalse(json.contains("basicModeNoticeSeen"))
    }

    @Test
    fun legacyBackupExtraEnhancedRecognitionFieldIsSafelyIgnored() {
        val restored = BackupFormat.gson.fromJson(
            """{"autoLedgerEnabled":false,"enhancedRecognitionEnabled":true,"categoryLearningEnabled":true}""",
            AppSettings::class.java,
        )

        assertFalse(restored.autoLedgerEnabled)
        assertTrue(restored.categoryLearningEnabled)
    }
}
