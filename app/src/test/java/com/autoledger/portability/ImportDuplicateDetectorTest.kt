package com.autoledger.portability

import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.TransactionType
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class ImportDuplicateDetectorTest {
    private fun existing(fingerprint: String, time: Long = 1_000, amount: String = "3.50",
                        direction: TransactionType = TransactionType.EXPENSE, merchant: String? = "星巴克") =
        TransactionEntity(1, BigDecimal(amount), direction, merchant, time, "import:csv", "", 0, "",
            Category.FOOD, false, "RULE", null, null, fingerprint, 0)

    private fun row(time: Long = 1_000, amount: String = "3.50", direction: TransactionType = TransactionType.EXPENSE,
                    merchant: String? = "星巴克", fingerprint: String = "import:manual") =
        CanonicalImportTransaction(null, time, BigDecimal(amount), direction, merchant,
            null, null, null, null, "csv", fingerprint)

    @Test fun rejectsSameContentEvenWhenFingerprintDiffers() {
        val detector = ImportDuplicateDetector(listOf(existing("local-1")))
        assertFalse(detector.accept(row(fingerprint = "import:other")))
    }

    @Test fun acceptsSameFingerprintOnlyOnce() {
        val detector = ImportDuplicateDetector(emptyList())
        assertTrue(detector.accept(row(fingerprint = "import:A1")))
        assertFalse(detector.accept(row(fingerprint = "import:A1")))
    }

    @Test fun acceptsDifferentTimeAmountDirectionOrMerchant() {
        val detector = ImportDuplicateDetector(listOf(existing("local-1")))
        assertTrue(detector.accept(row(time = 2_000, fingerprint = "import:a")))
        assertTrue(detector.accept(row(amount = "4.50", fingerprint = "import:b")))
        assertTrue(detector.accept(row(direction = TransactionType.INCOME, fingerprint = "import:c")))
        assertTrue(detector.accept(row(merchant = "瑞幸", fingerprint = "import:d")))
    }

    @Test fun normalisesMerchantSpacingAndCase() {
        val detector = ImportDuplicateDetector(listOf(existing("local-1", merchant = "starbucks  coffee")))
        assertFalse(detector.accept(row(merchant = "Starbucks   Coffee", fingerprint = "import:m")))
    }

    @Test fun treatsMissingMerchantAsDistinctFromNamedMerchant() {
        val detector = ImportDuplicateDetector(listOf(existing("local-1", merchant = null)))
        assertTrue(detector.accept(row(merchant = "星巴克", fingerprint = "import:n")))
        assertFalse(detector.accept(row(merchant = null, fingerprint = "import:x")))
    }

    @Test fun suppressesRepeatsWithinSameImportBatch() {
        val detector = ImportDuplicateDetector(emptyList())
        assertTrue(detector.accept(row(fingerprint = "import:1")))
        assertFalse(detector.accept(row(fingerprint = "import:2")))
    }
}
