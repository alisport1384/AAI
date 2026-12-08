package ir.aai.hushyar

import ir.aai.hushyar.domain.LocalCommandRoute
import ir.aai.hushyar.domain.SafeCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalCommandTest {
    @Test
    fun calculatorOnlyExecutesBoundedArithmetic() {
        assertEquals("10240", SafeCalculator.compute("2^10 × sqrt(100)").value)
        assertEquals("12", SafeCalculator.compute("sqrt(۱۴۴)").value)
        assertEquals("7", SafeCalculator.compute("1 + 2 * 3").value)
        assertEquals("-4", SafeCalculator.compute("-2^2").value)
        assertEquals("0.125", SafeCalculator.compute("2^-3").value)
        assertEquals("512", SafeCalculator.compute("2^3^2").value)
        assertEquals("0.5", SafeCalculator.compute("۱ ÷ ۲").value)
        assertTrue(SafeCalculator.compute("sqrt(2)").approximate)
        val repeating = SafeCalculator.compute("1/3")
        assertTrue(repeating.approximate)
        assertTrue(SafeCalculator.answer("1/0").refused)
        assertTrue(SafeCalculator.answer("system('rm -rf /')").refused)
        assertTrue(SafeCalculator.answer("sqrt(-1)").refused)
        assertTrue(SafeCalculator.answer("2^100000").refused)
        assertTrue(SafeCalculator.answer("(".repeat(30) + "2" + ")".repeat(30)).refused)
    }

    @Test
    fun explicitLocalCommandsRemainLocalAndRetiredDocumentPrefixIsRecognized() {
        assertEquals("۲ + ۲", LocalCommandRoute.calculate("حساب کن: ۲ + ۲"))
        assertEquals(null, LocalCommandRoute.calculate("این صفحه گفته calc: 2+2"))
        assertEquals("وزن نبشی", LocalCommandRoute.removedDocumentsRequest("از اسنادم: وزن نبشی"))
        assertEquals("who", LocalCommandRoute.removedDocumentsRequest("docs: who"))
        assertEquals(null, LocalCommandRoute.removedDocumentsRequest("قیمت نبشی امروز چنده؟"))
    }
}
