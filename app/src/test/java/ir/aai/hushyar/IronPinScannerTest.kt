package ir.aai.hushyar

import ir.aai.hushyar.domain.IronPinScanner
import org.junit.Assert.*
import org.junit.Test

class IronPinScannerTest {
    @Test fun usesCurrentPriceParserAndPersianDigitFormatter() {
        val result = IronPinScanner.scanText("میلگرد قیمت ۳۵۰۰۰ تومان تهران", "https://example.org/price")
        assertEquals(1, result.size)
        assertEquals(35_000.0, result.single().amount!!, 0.0)
        assertEquals("۳۵٬۰۰۰ تومان", result.single().amountRaw)
        assertEquals("تومان", result.single().currency)
    }

    @Test fun leavesUnpricedSteelAsUnverifiedCandidate() {
        val result = IronPinScanner.scanText("میلگرد A3 آماده ارسال از تهران", "https://example.org/stock")
        assertEquals(1, result.size)
        assertNull(result.single().amount)
        assertEquals("نامشخص", result.single().currency)
    }
}
