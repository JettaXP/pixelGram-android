package com.pixelgram.android

import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.pixelgram.android.util.ChatRates
import com.pixelgram.android.util.regionCurrencies
import org.junit.Assert.*
import org.junit.Test

class ChatRatesTest {
    @Test fun abbreviatedThousandsWorkInLensAndInlineExpressions() {
        for ((sample, value) in listOf("1к ₽" to "1000", "1Круб" to "1000", "1,5k USD" to "1500",
            "€2K" to "2000", "−$1.234к" to "-1234", "0.001k BTC" to "1", "3к злотых" to "3000")) {
            val text = "Цена: $sample!"
            val match = ChatRates.amounts(text).single()
            assertEquals(sample, text.substring(match.range))
            assertEquals(sample, value, match.amount.toPlainString())
            assertEquals(sample, match.amount, ChatRates.expression("$sample=")?.amount)
        }
        assertEquals("1500", ChatRates.expression("1.5к usd to eur=")?.amount?.toPlainString())
        assertEquals("PLN", ChatRates.amounts("1к", "PLN").single().code)
        assertEquals("1000", ChatRates.expression("1к=", "PLN")?.amount?.toPlainString())
        assertTrue(ChatRates.amounts("4K видео", "PLN").isEmpty())
        assertEquals("KZT", ChatRates.amounts("1KZT").single().code)
        assertEquals("1", ChatRates.amounts("1KZT").single().amount.toPlainString())
        assertTrue(ChatRates.amounts("1кг 2km 3квартиры 4K HDR").isEmpty())
    }


    @Test fun currencyLensAliasesAndGrouping() {
        val symbols = listOf("US$" to "USD", "CA$" to "CAD", "AU$" to "AUD", "HK$" to "HKD",
            "NZ$" to "NZD", "CN¥" to "CNY", "JP¥" to "JPY", "R$" to "BRL", "баксов" to "USD")
        for ((unit, code) in symbols) {
            for (sample in listOf("$unit 5", "5 $unit", "5$unit")) {
                val found = ChatRates.amounts(sample).single()
                assertEquals(sample, code, found.code)
                assertEquals(sample, sample.indices, found.range)
                assertEquals(sample, code, ChatRates.expression("$sample=")?.code)
            }
        }
        assertEquals(listOf("-1234.50", "1234.50", "1234", "0.125", "2.345"),
            ChatRates.amounts("−US$1,234.50 и 1.234,50 € и 1’234 ₽ и 0.125 USD и 2.345 BTC").map { it.amount.toPlainString() })
    }


    @Test fun localNamesCryptoFormsAndSpacingKeepTheWholeAmount() {
        val currencies = listOf(
            "BYN" to listOf("бун", "буна", "бунов", "бунаў", "BYN"),
            "UAH" to listOf("гривен", "гривна", "гривны", "гривень", "гривні", "гривнями", "грн"),
            "GRAM" to listOf("тон", "тона", "тонов", "тоны", "тонів", "TON", "toncoin", "тонкоинов"),
            "GRAM" to listOf("грам", "грама", "грамов", "грамм", "граммов", "грамів", "GRAM", "grams"),
        )
        for ((code, units) in currencies) for (unit in units) for (gap in listOf("", " ", "  ", "\t", "\u00a0")) {
            val text = "12,5$gap$unit"
            val found = ChatRates.amounts(text).single()
            assertEquals(text, code, found.code)
            assertEquals(text, "12.5", found.amount.toPlainString())
            assertEquals(text, text.indices, found.range)
            assertEquals(code, ChatRates.expression("$text=")?.code)
        }
        val tinyGram = ChatRates.amounts("0.0005 GRAM").single()
        assertEquals("GRAM", tinyGram.code)
        assertEquals("0.0005", tinyGram.amount.toPlainString())
        assertEquals(0..10, tinyGram.range)
        for ((sample, code) in listOf("3 ₩" to "KRW", "4 ₾" to "GEL", "5 ₼" to "AZN", "6 ֏" to "AMD", "7 ₫" to "VND", "8 ฿" to "THB", "9 ₱" to "PHP", "10 ₦" to "NGN", "11 ★" to "XTR")) {
            assertEquals(sample, code, ChatRates.amounts(sample).single().code)
        }
        for (text in listOf("12 гривенник", "@12грамов", "https://ton12", "12тоновый")) {
            assertTrue(text, ChatRates.amounts(text).isEmpty())
        }
    }

    @Test fun gramUsesLiveTonQuotesAndFallsBackToDailyTonRates() {
        val price = ChatRates.amounts("0.0005 GRAM").single()
        val rates = mapOf("USD" to "1".toBigDecimal(), "UAH" to "40".toBigDecimal(), "TON" to "0.5".toBigDecimal())
        val live = mapOf("GRAM" to "3".toBigDecimal(), "TON" to "3".toBigDecimal())
        assertEquals(0, ChatRates.quote(price, "UAH", rates, live)!!.compareTo("0.06".toBigDecimal()))
        assertEquals(0, ChatRates.quote(price, "UAH", rates, emptyMap())!!.compareTo("0.04".toBigDecimal()))
        assertEquals(0, ChatRates.quote(price, "USD", emptyMap(), live)!!.compareTo("0.0015".toBigDecimal()))
        assertNull(ChatRates.quote(price, "USD", emptyMap(), emptyMap()))
    }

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

    @Test fun acceptsToBetweenCurrencies() {
        for (query in listOf("5 usd uah =", "5 usd to uah=", "5 ush to uah =", "5USD TO UAH =", "5 usd  To\tUAH=", "5 баксов to uah =")) {
            val price = requireNotNull(ChatRates.expression(query)) { query }
            assertEquals(query, "USD", price.code)
            assertEquals(query, "UAH", price.target("EUR"))
            assertEquals(query, "5", price.amount.toPlainString())
        }
        assertNull(ChatRates.expression("5 USD to ="))
        assertNull(ChatRates.expression("5 USD to NOPE ="))
        assertNull(ChatRates.expression("5 ush="))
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
        assertEquals("RUB", ChatRates.expression("5 UAH RUB=")?.target("UAH"))
        assertEquals("RUB", ChatRates.expression("5uah rub =")?.target("USD"))
        assertEquals("EUR", ChatRates.expression("5  uah   eur   =")?.target("UAH"))
        assertEquals(" 0.18$", ChatRates.answer("8 uah =", "0.176".toBigDecimal(), "USD"))
        assertEquals("0.18$", ChatRates.answer("8uah=", "0.176".toBigDecimal(), "USD"))
        for (invalid in listOf("8uah", "8uah= ", "8+8=", "1.2.3USD=", "8USDx=", "@usd8=")) {
            assertNull(invalid, ChatRates.expression(invalid))
        }
    }
}
