package com.pixelgram.android

import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.pixelgram.android.util.ChatRates
import com.pixelgram.android.util.regionCurrencies
import org.junit.Assert.*
import org.junit.Test

class ChatRatesTest {
    @Test fun currencyNamesAndStarPackages() {
        val text = "1 бакс, 5 bucks, 3 доллара, 5 гривен, 5 hryvnas, 5 рублей, 5 rubles, 7 тенге, 4 белорусских рубля, 100 stars, 50 звёзд, 12 звезд"
        val prices = ChatRates.amounts(text)
        assertEquals(text.split(", "), prices.map { text.substring(it.range) })
        assertEquals(listOf("USD", "USD", "USD", "UAH", "UAH", "RUB", "RUB", "KZT", "BYN", "XTR", "XTR", "XTR"), prices.map { it.code })
        val packs = listOf(
            org.drinkless.tdlib.TdApi.StarPaymentOption("USD", 199, 100, "", false),
            org.drinkless.tdlib.TdApi.StarPaymentOption("UAH", 6000, 100, "", false),
            org.drinkless.tdlib.TdApi.StarPaymentOption("UAH", 25000, 500, "", false),
        )
        assertEquals(0, ChatRates.starQuote(prices[9], "UAH", packs)!!.compareTo(60.toBigDecimal()))
        assertEquals(0, ChatRates.starQuote(prices[10], "UAH", packs)!!.compareTo(30.toBigDecimal()))
        assertNull(ChatRates.starQuote(prices[9], "EUR", packs))
    }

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
