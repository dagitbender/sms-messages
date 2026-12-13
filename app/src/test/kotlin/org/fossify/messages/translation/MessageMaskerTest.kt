package org.fossify.messages.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MessageMaskerTest {
    private fun template(text: String) = MessageMasker.mask(text).template

    @Test
    fun oneTimeCodeAndLifetimeAreMasked() {
        val masked = MessageMasker.mask("Your code is 493817. It expires in 5 minutes.")
        assertEquals("Your code is {CODE_6}. It expires in {NUM_1} minutes.", masked.template)
        assertEquals(mapOf("{CODE_6}" to "493817", "{NUM_1}" to "5"), masked.values)
    }

    @Test
    fun messagesThatDifferOnlyInValuesShareOneTemplate() {
        assertEquals(
            template("Your code is 493817. It expires in 5 minutes."),
            template("Your code is 120044. It expires in 9 minutes.")
        )
        assertEquals(
            template("Paid 1 234,56 руб on 12.03.2026 14:05"),
            template("Paid 99,00 руб on 01.11.2026 09:30")
        )
    }

    @Test
    fun secondValueOfTheSameKindIsNumbered() {
        val masked = MessageMasker.mask("Списано 500 руб. Баланс 12 300,50 руб.")
        assertEquals("Списано {VAL}. Баланс {VAL#2}.", masked.template)
        assertEquals(mapOf("{VAL}" to "500 руб", "{VAL#2}" to "12 300,50 руб"), masked.values)
        assertEquals("Code {CODE_4}, again {CODE_4#2}", template("Code 7781, again 7781"))
    }

    @Test
    fun codesKeepTheirLengthAndTheConstantPrefixStays() {
        assertEquals("PIN {CODE_4}", template("PIN 0421"))
        assertEquals(
            "G-{CODE_6} is your Google verification code.",
            template("G-482913 is your Google verification code.")
        )
        assertEquals("Your WhatsApp code: {CODE_6}", template("Your WhatsApp code: 123-456"))
        assertEquals("رمز التحقق {CODE_6}", template("رمز التحقق ١٢٣٤٥٦"))
        assertEquals("Account {NUM} is active", template("Account 40817810099910004312 is active"))
        assertEquals("{ALNUM_6} is your code", template("A1B2C3 is your code"))
    }

    @Test
    fun amountsAreMaskedWithTheirCurrency() {
        assertEquals("Card {CARD}: purchase {VAL}", template("Card *4821: purchase 1,250.00 USD"))
        assertEquals("{VAL} charged, {VAL#2} left", template("$25.99 charged, 310.07 left"))
        assertEquals("Оплата {VAL}, скидка {VAL#2}.", template("Оплата 1500р, скидка 200 ₽."))
        assertEquals("У вас {NUM_1} сумок", template("У вас 5 сумок"))
    }

    @Test
    fun datesAndTimesAreMasked() {
        assertEquals(
            "Delivery {DT}, order from {DT#2}",
            template("Delivery 12.03.2026 14:05, order from 2026-12-01")
        )
        assertEquals("Pickup at {DT} on {DT#2}", template("Pickup at 9:30 on 3 Dec 2026"))
        assertEquals("Запись на {DT}", template("Запись на 14 марта 2026"))
    }

    @Test
    fun linksEmailsPhonesAndAddressesAreMasked() {
        assertEquals("Track it: {URL}.", template("Track it: https://example.com/t/Ab3xK9?u=42."))
        assertEquals("Open {URL}, then reply", template("Open bit.ly/AbCdEf, then reply"))
        assertEquals("See {URL}", template("See WWW.Example.com/promo"))
        assertEquals("Write to {EMAIL}!", template("Write to john.smith@example.com!"))
        assertEquals("Call {PHONE} now", template("Call +1 202 555-01-23 now"))
        assertEquals("Sign-in from {IP}", template("Sign-in from 192.168.1.10"))
    }

    @Test
    fun credentialsAfterTheirLabelAreMasked() {
        assertEquals(
            "Login: {CRED} Password: {CRED#2}",
            template("Login: ivan_petrov Password: Qw3rty!x")
        )
        assertEquals("Ваш пароль {CRED}.", template("Ваш пароль zx81_kq."))
        assertEquals("Your password expires soon", template("Your password expires soon"))
    }

    @Test
    fun appHashAndTurkishOperatorCodeAreMasked() {
        assertEquals(
            "<#> Your code is {CODE_6}\n{APP_HASH}",
            template("<#> Your code is 123456\nFA+9qCX9VSu")
        )
        assertEquals("Code {CODE_4}\n{APP_HASH}", template("Code 4821\nkX9fQ2mLp0Z"))
        assertEquals(
            "Kodunuz {CODE_6} {APP_HASH} {TURKISH_OPERATOR}",
            template("Kodunuz 123456 FA+9qCX9VSu B001")
        )
        assertEquals("Code {CODE_4}\nChristopher", template("Code 4821\nChristopher"))
    }

    @Test
    fun plainTextIsLeftAsIs() {
        val masked = MessageMasker.mask("Your parcel has arrived. Visit example.com for details.")
        assertEquals("Your parcel has arrived. Visit example.com for details.", masked.template)
        assertEquals(emptyMap<String, String>(), masked.values)
    }

    @Test
    fun noDigitReachesTheTemplate() {
        val samples = listOf(
            "Код 123-456 для входа. Никому не сообщайте.",
            "رمز التحقق ١٢٣٤٥٦",
            "Order AB-12345/7 ships 2026-12-01, ref #99, call 8(800)555-35-35",
            "Pay 3.50€ at https://pay.example/i/77?x=1 or t.me/shop_24",
            "код1234 v2.0.1 3G/4G 1.5GB x2 100% 7/24 №45 12:5 1,2,3",
            "Перевод 1 000 000,00 KZT на 4276****1234 от 01.02.26 в 7:05:59",
        )
        for (sample in samples) {
            val body = template(sample).replace(Regex("""\{[A-Z][A-Z0-9_]*(?:#[0-9]+)?\}"""), "")
            assertFalse("digit left in: $body", body.any { it.isDigit() })
        }
    }

    @Test
    fun unmaskRestoresTheOriginalText() {
        val samples = listOf(
            "Your code is 493817. It expires in 5 minutes.",
            "Card *4821: purchase 1,250.00 USD at https://shop.example/r/9f3. Balance 310.07",
            "Hi {NAME}, your code {CODE_4} is 1234, not {CODE_4#2}",
            "<#> Kod: 55 12\nFA+9qCX9VSu",
            "",
        )
        for (sample in samples) {
            val masked = MessageMasker.mask(sample)
            assertEquals(sample, MessageMasker.unmask(masked.template, masked.values))
        }
    }

    @Test
    fun textThatLooksLikeAPlaceholderIsMaskedToo() {
        val masked = MessageMasker.mask("Hi {NAME}, your code {CODE_4} is 1234")
        assertEquals("Hi {RAW}, your code {RAW#2} is {CODE_4}", masked.template)
        assertEquals("{CODE_4}", masked.values["{RAW#2}"])
        assertEquals("1234", masked.values["{CODE_4}"])
    }

    @Test
    fun unmaskFillsATranslatedTemplateWithReorderedPlaceholders() {
        val masked = MessageMasker.mask("Your code is 493817. It expires in 5 minutes.")
        val translated = "Через {NUM_1} мин. истечёт ваш код {CODE_6}."
        assertEquals(
            "Через 5 мин. истечёт ваш код 493817.",
            MessageMasker.unmask(translated, masked.values)
        )
    }

    @Test
    fun unknownPlaceholderIsLeftUntouched() {
        assertEquals("a 1 {CODE_9}", MessageMasker.unmask("a {NUM_1} {CODE_9}", mapOf("{NUM_1}" to "1")))
    }

    @Test
    fun placeholdersListsTheTokensOfATemplate() {
        assertEquals(
            setOf("{VAL}", "{VAL#2}", "{CODE_6}"),
            MessageMasker.placeholders("{VAL#2} and {CODE_6} and {VAL}")
        )
        assertEquals(emptySet<String>(), MessageMasker.placeholders("no placeholders {here}"))
    }

    @Test
    fun serviceSendersAreSentAsTheyAre() {
        assertEquals("Google", MessageMasker.maskSender("Google"))
        assertEquals("1xBet", MessageMasker.maskSender(" 1xBet "))
        assertEquals("1234", MessageMasker.maskSender("1234"))
        assertEquals("900", MessageMasker.maskSender("900"))
        assertEquals("", MessageMasker.maskSender(""))
    }

    @Test
    fun phoneNumberSendersKeepOnlyTheirFirstDigits() {
        assertEquals("+12025******", MessageMasker.maskSender("+1 202 555-01-23"))
        assertEquals("+97250*******", MessageMasker.maskSender("+972501234567"))
        assertEquals("05012*****", MessageMasker.maskSender("050-123-4567"))
        assertEquals("89161******", MessageMasker.maskSender("8 (916) 123-45-67"))
        assertEquals("12345**", MessageMasker.maskSender("1234567"))
        assertEquals("{EMAIL}", MessageMasker.maskSender("1234567890@vtext.com"))
    }
}
