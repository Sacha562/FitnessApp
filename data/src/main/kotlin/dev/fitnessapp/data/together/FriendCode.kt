package dev.fitnessapp.data.together

/**
 * A friend code as people read, type, paste and scan it (D170, DATA_MODEL 9.10.1): eight of 31 characters, without the
 * look-alikes 0 and O, 1, I and L.
 */
object FriendCode {
    const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    const val LENGTH = 8

    /** Tells the app's own QR code from any other; all of it fits the smallest QR code. */
    private const val QR_PREFIX = "FITNESSAPP:"

    private val GROUPS = Regex("(?<![0-9A-Za-z])([$ALPHABET]{4})[ -]?([$ALPHABET]{4})(?![0-9A-Za-z])")

    /** "K7QM 2XRD". */
    fun grouped(code: String): String = code.chunked(LENGTH / 2).joinToString(" ")

    /** What the QR code holds. */
    fun toQr(code: String): String = QR_PREFIX + code

    /** The code in a scanned QR code; null when it is not one of this app. */
    fun fromQr(text: String): String? = text.takeIf { it.startsWith(QR_PREFIX) }?.removePrefix(QR_PREFIX)?.takeIf(::isCode)

    fun isCode(text: String): Boolean = text.length == LENGTH && text.all { it in ALPHABET }

    /**
     * The code in a pasted [text], which can be the whole message the friend sent: the first group of eight capitals and
     * digits. Small letters only count when there is nothing but the code, because words would match otherwise.
     */
    fun find(text: String): String? =
        (GROUPS.find(text) ?: GROUPS.matchEntire(text.trim().uppercase()))?.let { it.groupValues[1] + it.groupValues[2] }
}

/** The name a friend sees (D170): what the server accepts as `name` (1 to 30 characters, no control characters). */
object FriendName {
    const val MAX = 30

    /** [text] as it is sent, or null when nothing is left of it. */
    fun clean(text: String): String? {
        val name = text.filterNot { it.isISOControl() }.trim()
        // The server counts code points; cutting there also keeps an emoji whole.
        val cut = if (name.codePointCount(0, name.length) <= MAX) name else name.substring(0, name.offsetByCodePoints(0, MAX)).trim()
        return cut.ifEmpty { null }
    }
}
