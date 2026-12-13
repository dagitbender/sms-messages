package org.fossify.messages.translation

/**
 * What the app may send to the translation server about a message: [template] only.
 * [values] maps every placeholder of the template to the text it replaced. It never leaves
 * the device and is used to put the values back into the translated template.
 */
data class MaskedMessage(val template: String, val values: Map<String, String>)

/**
 * The only path a message text takes before it is sent to the translation server.
 *
 * [mask] replaces the variable parts of a message with placeholders that name the kind of
 * value, so the server receives "Your code is {CODE_6}. It expires in {NUM_1} minutes."
 * A second value of the same kind gets a number: {VAL}, {VAL#2}.
 *
 * | Placeholder        | Replaces                                                        |
 * |--------------------|-----------------------------------------------------------------|
 * | {URL}              | link, also a short one without a scheme (bit.ly/abc)            |
 * | {IP}               | IPv4 address                                                    |
 * | {EMAIL}            | e-mail address                                                  |
 * | {CARD}             | masked card number (*1234, 4276****1234)                        |
 * | {PHONE}            | phone number in international form (+1 202 555-01-23)           |
 * | {APP_HASH}         | 11-character app hash that ends a verification message          |
 * | {TURKISH_OPERATOR} | operator code that ends messages in Turkey (B001)               |
 * | {VAL}              | amount of money with its currency, or a number with decimals    |
 * | {DT}               | date, time, or both                                             |
 * | {CRED}             | login, password or reference that follows its label             |
 * | {NUM}              | number of 10 digits or more                                     |
 * | {CODE_n}           | exactly n digits, n = 4..9; 123-456 and 123 456 are {CODE_6}    |
 * | {NUM_n}            | exactly n digits, n = 1..3                                      |
 * | {ALNUM_n}          | word of n letters and digits that contains a digit              |
 * | {RAW}              | text that itself looks like a placeholder                       |
 *
 * After masking, no digit is left in the template. Known limit: names and codes made of
 * letters only are not recognised and stay in the template.
 *
 * [maskSender] does the same for the sender of a message: a service's name or short code is
 * sent as it is, a phone number keeps only its first digits.
 *
 * The functions are pure and depend on nothing but their arguments, so what leaves the
 * device can be checked by reading this file and its tests.
 */
object MessageMasker {
    // Explicit Unicode classes instead of \d, \w and \b: those shorthands mean different
    // things in the regex engines of the JVM (tests) and Android (the app). For the same
    // reason a literal hyphen inside [...] is always escaped.
    private const val D = """\p{Nd}"""
    private const val W = """[\p{L}\p{Nd}_]"""
    private const val LB = "(?<!$W)"
    private const val RB = "(?!$W)"
    private const val SP = """[   ]"""

    private const val LINK_END = """[^\s.,;:!?)\]}>'"»]"""
    private const val HASH = """(?=\S*[0-9+/]|\S+[A-Z])[A-Za-z0-9+/]{11}"""

    private const val AMOUNT = """$D+(?:[ .,  ]$D{3})*(?:[.,]$D{1,2})?"""
    private const val CURRENCY_SIGN = "[\\$€₽£₸₴₺₹]"
    private const val CURRENCY_CYRILLIC = "руб(?:лей|ля|ль)?|тг|тенге|евро|сум(?:ов)?|сом(?:ов)?|грн"
    private const val CURRENCY_CODE =
        "rub|usd|eur|kzt|qar|aed|vnd|try|tl|gel|uah|byn|uzs|gbp|cad|brl|inr"
    private const val CURRENCY_CODE_BEFORE = "EUR|USD|GBP|CAD|TRY|TL|GEL|RUB|KZT"

    private const val DAY = "(?:0[1-9]|[12][0-9]|3[01])"
    private const val MONTH = "(?:0[1-9]|1[0-2])"
    private const val YEAR = "(?:20[0-9]{2}|[0-9]{2})"
    private const val MONTH_NAME =
        """(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec""" +
            """|янв|фев|мар|апр|ма[йя]|июн|июл|авг|сен|окт|ноя|дек)\p{L}*"""
    private const val DATE =
        "$DAY[\\-./]$MONTH[\\-./]$YEAR" +
            "|20[0-9]{2}[\\-./]$MONTH[\\-./]$DAY" +
            "|$MONTH/$DAY/20[0-9]{2}" +
            "|(?:0?[1-9]|[12][0-9]|3[01])[\\-./ ]$MONTH_NAME[\\-./ ]$YEAR"
    private const val TIME = "(?:[01]?[0-9]|2[0-3]):[0-5][0-9](?::[0-5][0-9])?"

    private const val CREDENTIAL_LABEL =
        "username|login|password|parol|pwd|пароль|логин|pnr|nom d'utilisateur|mot de passe" +
            "|de usuario|contrasena|contraseña|senha|ref|reference number"

    private val placeholder = Regex("""\{[A-Z][A-Z0-9_]*(?:#[0-9]+)?\}""")

    private const val SENDER_KEPT_DIGITS = 5
    private const val SHORT_CODE_MAX_DIGITS = 6
    private const val SENDER_MAX_LENGTH = 32

    private enum class Length { NONE, DIGITS, CHARS }

    private class Rule(
        val type: String,
        pattern: String,
        vararg options: RegexOption,
        val group: Int = 0,
        val length: Length = Length.NONE,
    ) {
        val regex = Regex(pattern, options.toSet())

        fun name(value: String) = when (length) {
            Length.NONE -> type
            Length.DIGITS -> "${type}_${value.count { it.isDigit() }}"
            Length.CHARS -> "${type}_${value.length}"
        }
    }

    /**
     * Applied in this order. A rule only sees what the rules before it left uncovered, so
     * the specific kinds come first and the plain digit rules last.
     */
    private val rules = listOf(
        Rule("RAW", placeholder.pattern),
        Rule(
            "URL",
            """$LB(?:https?://|www\.)\S*$LINK_END""" +
                """|$LB[\p{L}\p{Nd}][\p{L}\p{Nd}\-]*(?:\.[\p{L}\p{Nd}\-]+)*\.\p{L}{2,}/\S*$LINK_END""",
            RegexOption.IGNORE_CASE
        ),
        Rule(
            "IP",
            """$LB(?:(?:25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\.){3}""" +
                """(?:25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)$RB"""
        ),
        Rule("EMAIL", """[A-Za-z0-9._%+\-*]+@[A-Za-z0-9.\-*]+\.[A-Za-z]{2,}"""),
        Rule("CARD", """$D{4,}\*{2,}$D{4}(?!$D)|\*$D{4}(?!$D)"""),
        Rule("PHONE", """\+$D(?:[ () \-]{0,2}$D){7,14}(?!$D)"""),

        // The app hash is the last word: before the Turkish operator code, in a message that
        // starts with <#>, or alone on the last line.
        Rule("APP_HASH", """(?<= )[A-Za-z0-9+/]{11}(?= B0$D{2}\s*\z)"""),
        Rule("TURKISH_OPERATOR", """(?<= )B0$D{2}(?=\s*\z)"""),
        Rule("APP_HASH", """\A.#.*\s($HASH)\s*\z""", RegexOption.DOT_MATCHES_ALL, group = 1),
        Rule("APP_HASH", """\A.*\n($HASH)\s*\z""", RegexOption.DOT_MATCHES_ALL, group = 1),

        Rule("VAL", """$LB$AMOUNT$SP?(?:$CURRENCY_CYRILLIC)(?!\p{L})""", RegexOption.IGNORE_CASE),
        Rule("VAL", """$LB$AMOUNT$SP?(?:$CURRENCY_CODE)$RB""", RegexOption.IGNORE_CASE),
        Rule(
            "VAL",
            """$LB$AMOUNT$SP?$CURRENCY_SIGN""" +
                """|(?:$CURRENCY_SIGN|$LB(?:$CURRENCY_CODE_BEFORE))$SP?$AMOUNT$RB"""
        ),
        Rule("VAL", """$LB$AMOUNT$SP?р(?=[\s.,;:!?)]|\z)""", RegexOption.IGNORE_CASE),
        Rule("DT", """$LB(?:(?:$DATE)(?:$SP$TIME)?|$TIME)$RB""", RegexOption.IGNORE_CASE),
        Rule("VAL", """$LB$D+(?:[ .,  ]$D{3})*[.,]$D{2}$RB"""),

        // After a label and a colon anything is a credential; without the colon only a word
        // with a digit or an underscore, otherwise "password expires" would lose a word.
        Rule(
            "CRED",
            """$LB(?:$CREDENTIAL_LABEL)\s?[=:]\s?(\S{3,31}[^\s.,;!?)])""",
            RegexOption.IGNORE_CASE,
            group = 1
        ),
        Rule(
            "CRED",
            """$LB(?:$CREDENTIAL_LABEL)\s+(?=[a-z_]*[0-9_])([a-z0-9_]{6,14})$RB""",
            RegexOption.IGNORE_CASE,
            group = 1
        ),

        Rule("NUM", """$LB$D{10,}$RB"""),
        Rule("CODE", """$LB$D{3}[\- ]$D{3}$RB""", length = Length.DIGITS),
        Rule("CODE", """$LB$D{4,9}$RB""", length = Length.DIGITS),
        Rule("NUM", """$LB$D{1,3}$RB""", length = Length.DIGITS),
        // Whatever still contains a digit: codes of letters and digits, digits glued to a word.
        Rule("ALNUM", """$LB(?=[\p{L}_]*$D)$W+""", length = Length.CHARS),
    )

    private class Span(val range: IntRange, val name: String)

    /** Splits [text] into a template that is safe to send and the values that stay on the device. */
    fun mask(text: String): MaskedMessage {
        val uncovered = text.toCharArray()
        val spans = ArrayList<Span>()
        for (rule in rules) {
            val found = rule.regex.findAll(String(uncovered)).mapNotNull { it.groups[rule.group]?.range }
            for (range in found.toList()) {
                val overlaps = spans.any { it.range.first <= range.last && range.first <= it.range.last }
                if (range.isEmpty() || overlaps) continue
                spans.add(Span(range, rule.name(text.substring(range))))
                // Later rules see a gap here, as if the value were not in the text.
                for (index in range) uncovered[index] = ' '
            }
        }
        spans.sortBy { it.range.first }

        val template = StringBuilder()
        val values = LinkedHashMap<String, String>()
        val seen = HashMap<String, Int>()
        var position = 0
        for (span in spans) {
            val number = (seen[span.name] ?: 0) + 1
            seen[span.name] = number
            val token = if (number == 1) "{${span.name}}" else "{${span.name}#$number}"
            template.append(text, position, span.range.first).append(token)
            values[token] = text.substring(span.range)
            position = span.range.last + 1
        }
        template.append(text, position, text.length)
        return MaskedMessage(template.toString(), values)
    }

    /** Puts [values] back into [template], which may be the original or its translation. */
    fun unmask(template: String, values: Map<String, String>): String {
        return placeholder.replace(template) { match -> values[match.value] ?: match.value }
    }

    /**
     * What the app may send about who sent a message.
     *
     * | Sender                               | Sent as                                      |
     * |--------------------------------------|----------------------------------------------|
     * | name of a service (Google, InfoSMS)  | as it is                                     |
     * | short code, up to 6 digits (1234)    | as it is                                     |
     * | phone number (+1 202 555-01-23)      | first 5 digits, then asterisks: +12025****** |
     * | e-mail address                       | {EMAIL}                                      |
     *
     * A phone number may belong to a person, so only what tells the country and the operator
     * leaves the device, together with the number's length.
     */
    fun maskSender(address: String): String {
        val sender = address.trim()
        val digits = sender.filter { it.isDigit() }
        val isNumber = digits.isNotEmpty() && sender.all { it.isDigit() || it in "+ -()." }
        return when {
            sender.contains('@') -> "{EMAIL}"
            !isNumber -> sender.take(SENDER_MAX_LENGTH)
            digits.length <= SHORT_CODE_MAX_DIGITS -> digits
            else -> {
                val plus = if (sender.startsWith("+")) "+" else ""
                plus + digits.take(SENDER_KEPT_DIGITS) + "*".repeat(digits.length - SENDER_KEPT_DIGITS)
            }
        }
    }

    /** The placeholders used in [template], to check that a translation kept them all. */
    fun placeholders(template: String): Set<String> {
        return placeholder.findAll(template).map { it.value }.toSet()
    }
}
