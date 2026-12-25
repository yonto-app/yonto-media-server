package app.yonto.content.net

import java.text.Normalizer

actual fun normalizeNfkc(string: String): String = Normalizer.normalize(string, Normalizer.Form.NFKC)

actual fun normalizeNfc(string: String): String = Normalizer.normalize(string, Normalizer.Form.NFC)
