package clubapp.domain.codec

import clubapp.domain.model.Activity
import clubapp.domain.model.Registration
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * NIST-standard salted PBKDF2-HMAC-SHA256 password hashing (zero external JAR risk).
 */
object PasswordHasher {
    private const val ITERATIONS = 65_536
    private const val KEY_BITS = 256
    private val rng = SecureRandom()

    fun hash(rawPassword: String): String {
        val salt = ByteArray(16).also { rng.nextBytes(it) }
        val derived = pbkdf2(rawPassword.toCharArray(), salt, ITERATIONS, KEY_BITS)
        val b64 = Base64.getEncoder()
        return "pbkdf2$$ITERATIONS$${b64.encodeToString(salt)}$${b64.encodeToString(derived)}"
    }

    fun verify(rawPassword: String, storedHash: String): Boolean {
        val parts = storedHash.split('$')
        if (parts.size != 4 || parts[0] != "pbkdf2") return false
        val iterations = parts[1].toIntOrNull() ?: return false
        val b64 = Base64.getDecoder()
        val salt = runCatching { b64.decode(parts[2]) }.getOrNull() ?: return false
        val expected = runCatching { b64.decode(parts[3]) }.getOrNull() ?: return false
        val actual = pbkdf2(rawPassword.toCharArray(), salt, iterations, expected.size * 8)
        return MessageDigest.isEqual(expected, actual)
    }

    private fun pbkdf2(password: CharArray, salt: ByteArray, iterations: Int, bits: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, bits)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }
}

/**
 * Pure-Kotlin ISO/IEC 18004 QR Code SVG Generator (Versions 1–5, EC Level L, Byte mode).
 * Encodes registration URLs up to 106 UTF-8 bytes into crisp, phone/WeChat-scannable vector SVG.
 */
object QrCodeSvg {
    private val exp = IntArray(512)
    private val log = IntArray(256)

    private data class VerSpec(val totalCw: Int, val ecCw: Int, val align: IntArray)

    private val versions = mapOf(
        1 to VerSpec(26, 7, intArrayOf()),
        2 to VerSpec(44, 10, intArrayOf(6, 18)),
        3 to VerSpec(70, 15, intArrayOf(6, 22)),
        4 to VerSpec(100, 20, intArrayOf(6, 26)),
        5 to VerSpec(134, 26, intArrayOf(6, 30))
    )

    init {
        var x = 1
        for (i in 0 until 255) {
            exp[i] = x
            log[x] = i
            x = x shl 1
            if ((x and 0x100) != 0) x = x xor 0x11D
        }
        for (i in 255 until 512) exp[i] = exp[i - 255]
    }

    private fun rsGenerator(deg: Int): IntArray {
        var poly = intArrayOf(1)
        for (i in 0 until deg) {
            val nxt = IntArray(poly.size + 1)
            val root = exp[i]
            for (j in poly.indices) {
                val c = poly[j]
                if (c != 0) {
                    nxt[j] = nxt[j] xor c
                    nxt[j + 1] = nxt[j + 1] xor exp[log[c] + log[root]]
                }
            }
            poly = nxt
        }
        return poly
    }

    private fun rsEncode(data: IntArray, ecLen: Int): IntArray {
        val gen = rsGenerator(ecLen)
        val reg = IntArray(ecLen)
        for (b in data) {
            val factor = b xor reg[0]
            for (k in 0 until ecLen - 1) reg[k] = reg[k + 1]
            reg[ecLen - 1] = 0
            if (factor != 0) {
                val lf = log[factor]
                for (i in 0 until ecLen) {
                    val g = gen[i + 1]
                    if (g != 0) reg[i] = reg[i] xor exp[lf + log[g]]
                }
            }
        }
        return reg
    }

    private fun formatBits(ecBits: Int, mask: Int): Int {
        val data = (ecBits shl 3) or mask
        var rem = data shl 10
        for (i in 4 downTo 0) {
            if ((rem and (1 shl (i + 10))) != 0) {
                rem = rem xor (0x537 shl i)
            }
        }
        return ((data shl 10) or rem) xor 0x5412
    }

    fun generateMatrix(text: String): Array<BooleanArray> {
        val raw = text.toByteArray(Charsets.UTF_8)
        val payload = if (raw.size > 106) raw.copyOf(106) else raw
        var ver = 5
        for (v in 1..5) {
            val spec = versions.getValue(v)
            if (payload.size + 2 <= spec.totalCw - spec.ecCw) {
                ver = v
                break
            }
        }
        val spec = versions.getValue(ver)
        val dataCw = spec.totalCw - spec.ecCw

        val bits = ArrayList<Int>(dataCw * 8)
        bits.addAll(listOf(0, 1, 0, 0)) // Byte mode
        for (i in 7 downTo 0) bits.add((payload.size shr i) and 1)
        for (b in payload) {
            val ub = b.toInt() and 0xFF
            for (i in 7 downTo 0) bits.add((ub shr i) and 1)
        }
        val term = minOf(4, dataCw * 8 - bits.size)
        repeat(term) { bits.add(0) }
        while (bits.size % 8 != 0) bits.add(0)

        val codewords = IntArray(dataCw)
        var cwIdx = 0
        var bi = 0
        while (bi < bits.size && cwIdx < dataCw) {
            var v = 0
            for (k in 0 until 8) v = (v shl 1) or bits[bi + k]
            codewords[cwIdx++] = v
            bi += 8
        }
        val pads = intArrayOf(0xEC, 0x11)
        var pi = 0
        while (cwIdx < dataCw) {
            codewords[cwIdx++] = pads[pi++ % 2]
        }

        val ec = rsEncode(codewords, spec.ecCw)
        val fullCw = codewords + ec

        val size = 17 + 4 * ver
        val grid = Array(size) { BooleanArray(size) }
        val isFunc = Array(size) { BooleanArray(size) }

        fun setFunc(r: Int, c: Int, dark: Boolean) {
            if (r in 0 until size && c in 0 until size) {
                grid[r][c] = dark
                isFunc[r][c] = true
            }
        }

        fun finder(tr: Int, tc: Int) {
            for (dr in -1..7) {
                for (dc in -1..7) {
                    val border = dr == -1 || dr == 7 || dc == -1 || dc == 7
                    val ring = dr == 0 || dr == 6 || dc == 0 || dc == 6
                    val core = dr in 2..4 && dc in 2..4
                    setFunc(tr + dr, tc + dc, !border && (ring || core))
                }
            }
        }
        finder(0, 0)
        finder(0, size - 7)
        finder(size - 7, 0)

        for (i in 8 until size - 8) {
            setFunc(6, i, i % 2 == 0)
            setFunc(i, 6, i % 2 == 0)
        }

        for (ar in spec.align) {
            for (ac in spec.align) {
                if ((ar == 6 && ac == 6) || (ar == 6 && ac == size - 7) || (ar == size - 7 && ac == 6)) continue
                for (dr in -2..2) {
                    for (dc in -2..2) {
                        val d = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc))
                        setFunc(ar + dr, ac + dc, d == 0 || d == 2)
                    }
                }
            }
        }

        setFunc(size - 8, 8, true)
        for (i in 0..8) {
            if (!isFunc[8][i]) setFunc(8, i, false)
            if (!isFunc[i][8]) setFunc(i, 8, false)
        }
        for (i in 0..7) {
            setFunc(8, size - 1 - i, false)
            setFunc(size - 1 - i, 8, false)
        }

        val allBits = IntArray(fullCw.size * 8)
        for (i in fullCw.indices) {
            for (k in 0..7) allBits[i * 8 + k] = (fullCw[i] shr (7 - k)) and 1
        }
        var bitPos = 0
        var upward = true
        var col = size - 1
        while (col > 0) {
            if (col == 6) col--
            val rows = if (upward) (size - 1 downTo 0) else (0 until size)
            for (r in rows) {
                for (dc in 0 downTo -1) {
                    val c = col + dc
                    if (!isFunc[r][c]) {
                        var dark = if (bitPos < allBits.size) allBits[bitPos++] == 1 else false
                        if ((r + c) % 2 == 0) dark = !dark
                        grid[r][c] = dark
                    }
                }
            }
            upward = !upward
            col -= 2
        }

        val fmt = formatBits(0b01, 0)
        val tl = arrayOf(
            8 to 0, 8 to 1, 8 to 2, 8 to 3, 8 to 4, 8 to 5, 8 to 7, 8 to 8,
            7 to 8, 5 to 8, 4 to 8, 3 to 8, 2 to 8, 1 to 8, 0 to 8
        )
        for (i in tl.indices) {
            val (r, c) = tl[i]
            grid[r][c] = ((fmt shr (14 - i)) and 1) == 1
        }
        for (i in 0..6) grid[size - 1 - i][8] = ((fmt shr (14 - i)) and 1) == 1
        for (i in 7..14) grid[8][size - 15 + i] = ((fmt shr (14 - i)) and 1) == 1

        return grid
    }

    fun renderSvg(text: String, fg: String = "#131517", bg: String = "#FFFFFF", quiet: Int = 3): String {
        val matrix = generateMatrix(text)
        val n = matrix.size
        val total = n + quiet * 2
        val sb = StringBuilder(2048)
        sb.append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $total $total" shape-rendering="crispEdges" role="img" aria-label="Activity Registration QR Code">""")
        sb.append("""<rect width="$total" height="$total" fill="$bg" rx="1.5"/>""")
        sb.append("""<path fill="$fg" d="""")
        for (r in 0 until n) {
            for (c in 0 until n) {
                if (matrix[r][c]) {
                    sb.append("M${c + quiet},${r + quiet}h1v1h-1z")
                }
            }
        }
        sb.append(""""/></svg>""")
        return sb.toString()
    }
}

/**
 * RFC-5545 iCalendar (.ics) exporter with VALARM reminder trigger.
 */
object CalendarIcsCodec {
    private val utcFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

    fun formatEventIcs(activity: Activity, reg: Registration, lang: String, now: Instant): String {
        val trigger = when (reg.reminderOffsets.firstOrNull()) {
            "1d" -> "-P1D"
            "3h" -> "-PT3H"
            "30m" -> "-PT30M"
            else -> "-PT1H"
        }
        val title = escIcs(activity.displayTitle(lang))
        val loc = escIcs(activity.displayLocation(lang))
        val desc = escIcs("${activity.displayIntro(lang)} (Pass: ${reg.refCode})")
        return listOf(
            "BEGIN:VCALENDAR",
            "VERSION:2.0",
            "PRODID:-//SWJTU-Leeds COMP2850//Club Pulse//EN",
            "CALSCALE:GREGORIAN",
            "BEGIN:VEVENT",
            "UID:${activity.id}-${reg.refCode}@swjtu.edu.cn",
            "DTSTAMP:${utcFmt.format(now)}",
            "DTSTART:${utcFmt.format(activity.startTime)}",
            "DTEND:${utcFmt.format(activity.endTime)}",
            "SUMMARY:$title [${reg.refCode}]",
            "LOCATION:$loc",
            "DESCRIPTION:$desc",
            "BEGIN:VALARM",
            "TRIGGER:$trigger",
            "ACTION:DISPLAY",
            "DESCRIPTION:$title",
            "END:VALARM",
            "END:VEVENT",
            "END:VCALENDAR"
        ).joinToString("\r\n") + "\r\n"
    }

    private fun escIcs(s: String): String =
        s.replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;").replace("\n", "\\n")
}

/**
 * RFC-4180 CSV encoder with UTF-8 BOM (\uFEFF) for Excel CJK compatibility
 * and spreadsheet formula-injection sanitization (=, +, -, @, \t, \r).
 */
object SafeCsvCodec {
    private val dangerousPrefixes = charArrayOf('=', '+', '-', '@', '\t', '\r')

    fun sanitizeCell(raw: String): String {
        val guarded = if (raw.isNotEmpty() && raw[0] in dangerousPrefixes) "'$raw" else raw
        return "\"${guarded.replace("\"", "\"\"")}\""
    }

    fun encodeWithBom(headers: List<String>, rows: List<List<String>>): String {
        val sb = StringBuilder("\uFEFF")
        sb.append(headers.joinToString(",") { sanitizeCell(it) }).append("\r\n")
        for (row in rows) {
            sb.append(row.joinToString(",") { sanitizeCell(it) }).append("\r\n")
        }
        return sb.toString()
    }
}
