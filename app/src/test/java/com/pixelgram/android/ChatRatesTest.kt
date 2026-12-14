package com.pixelgram.android

import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.pixelgram.android.util.ChatRates
import com.pixelgram.android.util.regionCurrencies
import org.junit.Assert.*
import org.junit.Test

class ChatRatesTest {
    @Test fun regionsAndSharedCallingCodes() {
        val phones = PhoneNumberUtil.getInstance()
        for (region in phones.supportedRegions) {
            val sample = phones.getExampleNumberForType(region, PhoneNumberUtil.PhoneNumberType.MOBILE) ?: phones.getExampleNumber(region)
            val phone = phones.format(sample, PhoneNumberUtil.PhoneNumberFormat.E164)
            assertEquals(region, regionCurrencies.getValue(region), ChatRates.home(phone))
        }
        assertEquals("USD", ChatRates.home("+1 201 555 0123"))
        assertEquals("CAD", ChatRates.home("15062345678"))
        assertEquals("BYN", ChatRates.home("375294911911"))
        assertEquals("ILS", ChatRates.home("+972 50 234 5678"))
        assertEquals("UAH", ChatRates.home("380501234567"))
    }

    @Test fun matchesAndConvertsOnlyCompleteAmounts() {
        val text = "Цена 88 pln, 1 234,50 грн и 0.01BTC"
        val prices = ChatRates.amounts(text)
        assertEquals(listOf("PLN", "UAH", "BTC"), prices.map { it.code })
        assertEquals(listOf("88 pln", "1 234,50 грн", "0.01BTC"), prices.map { text.substring(it.range) })
        assertEquals("1234.50", prices[1].amount.toPlainString())
        assertEquals("USD", ChatRates.expression("8uah=")?.target("UAH"))
        assertEquals("EUR", ChatRates.expression("8 USD =")?.target("USD"))
        assertEquals("UAH", ChatRates.expression("2 TON=")?.target("UAH"))
        assertEquals(" 0.18$", ChatRates.answer("8 uah =", "0.176".toBigDecimal(), "USD"))
        assertEquals("0.18$", ChatRates.answer("8uah=", "0.176".toBigDecimal(), "USD"))
        for (invalid in listOf("8uah", "8uah= ", "8+8=", "1.2.3USD=", "8USDx=", "@usd8=")) {
            assertNull(invalid, ChatRates.expression(invalid))
        }
    }
}
