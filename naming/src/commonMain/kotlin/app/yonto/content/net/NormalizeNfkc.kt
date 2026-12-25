package app.yonto.content.net

/** Unicode normalization form KC. */
expect fun normalizeNfkc(string: String): String

/** Unicode normalization form C. */
expect fun normalizeNfc(string: String): String
