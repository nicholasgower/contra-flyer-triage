package io.github.nicholasgower.contraflyertriage.trial

private const val MONTHS =
    "jan(uary)?|feb(ruary)?|mar(ch)?|apr(il)?|may|june?|july?|aug(ust)?|sept?(ember)?|oct(ober)?|nov(ember)?|dec(ember)?"

private val DATE_LIKE = Regex(
    """\b($MONTHS)\b\.?\s*\d{1,2}|\b\d{1,2}(st|nd|rd|th)?\s+($MONTHS)\b|\b\d{1,2}/\d{1,2}\b""",
    RegexOption.IGNORE_CASE,
)

/** Rough check used only to pick lines for the trial. The real date rules live in the rules module. */
fun looksLikeDate(text: String) = DATE_LIKE.containsMatchIn(text)

/** Identifies the same printed line across frames, ignoring case, spacing and punctuation. */
fun lineKey(text: String) = text.lowercase().filter(Char::isLetterOrDigit)
