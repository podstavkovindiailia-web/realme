package ru.pfq.realme.protocol

/**
 * Base45 (RFC 9285): только символы алфавитно-цифрового режима QR.
 * Накладные расходы в QR около 3 %, тогда как у Base64 — 33 %.
 */
object Base45 {
    private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"
    private val VALUES = IntArray(128) { ALPHABET.indexOf(it.toChar()) }

    fun encode(data: ByteArray): String {
        val out = StringBuilder((data.size * 3 + 1) / 2)
        var i = 0
        while (i + 1 < data.size) {
            val n = (data[i].toInt() and 0xFF) * 256 + (data[i + 1].toInt() and 0xFF)
            out.append(ALPHABET[n % 45]).append(ALPHABET[n / 45 % 45]).append(ALPHABET[n / 2025])
            i += 2
        }
        if (i < data.size) {
            val n = data[i].toInt() and 0xFF
            out.append(ALPHABET[n % 45]).append(ALPHABET[n / 45])
        }
        return out.toString()
    }

    /** null, если строка не является корректным Base45. */
    fun decode(text: String): ByteArray? {
        if (text.length % 3 == 1) return null
        val out = ByteArray(text.length / 3 * 2 + if (text.length % 3 == 2) 1 else 0)
        var pos = 0
        var i = 0
        while (i < text.length) {
            val a = valueOf(text[i])
            val b = valueOf(text[i + 1])
            if (a < 0 || b < 0) return null
            if (i + 2 < text.length) {
                val c = valueOf(text[i + 2])
                if (c < 0) return null
                val n = a + b * 45 + c * 2025
                if (n > 0xFFFF) return null
                out[pos++] = (n shr 8).toByte()
                out[pos++] = n.toByte()
            } else {
                val n = a + b * 45
                if (n > 0xFF) return null
                out[pos++] = n.toByte()
            }
            i += 3
        }
        return out
    }

    private fun valueOf(c: Char): Int = if (c.code < 128) VALUES[c.code] else -1
}
