package dev.visualpakku.core.compat

/**
 * Comparing mod versions and checking them against the ranges mods declare. Deliberately lenient:
 * when a version or range can't be read, the answer is "fits" (null from [matches]), so a strange
 * version string never produces a false warning.
 */
object VersionRanges {

    // compiled once: compare() runs thousands of times when a big pack's updates are checked
    private val versionParts = Regex("""\d+|[A-Za-z]+""")

    /** Compares two versions: numbers numerically, pre-releases (`-beta`) before the release, build metadata (`+…`) ignored. */
    fun compare(a: String, b: String): Int {
        fun split(v: String): Pair<List<String>, List<String>> {
            val core = v.trim().removePrefix("v").substringBefore('+')
            val main = core.substringBefore('-')
            val pre = if ('-' in core) core.substringAfter('-').split('.', '-').filter { it.isNotEmpty() } else emptyList()
            // "1.3.3a" -> 1, 3, 3, a; "2.1.4." -> 2, 1, 4
            return versionParts.findAll(main).map { it.value }.toList() to pre
        }
        fun cmpPart(x: String, y: String): Int {
            val xn = x.toLongOrNull(); val yn = y.toLongOrNull()
            return when {
                xn != null && yn != null -> xn.compareTo(yn)
                xn != null -> 1 // numbers sort after words ("1.0.0" > "1.0.beta")
                yn != null -> -1
                else -> x.compareTo(y, ignoreCase = true)
            }
        }
        val (am, ap) = split(a); val (bm, bp) = split(b)
        for (i in 0 until maxOf(am.size, bm.size)) {
            val c = cmpPart(am.getOrElse(i) { "0" }, bm.getOrElse(i) { "0" })
            if (c != 0) return c
        }
        if (ap.isEmpty() && bp.isEmpty()) return 0
        if (ap.isEmpty()) return 1
        if (bp.isEmpty()) return -1
        for (i in 0 until maxOf(ap.size, bp.size)) {
            val x = ap.getOrNull(i) ?: return -1
            val y = bp.getOrNull(i) ?: return 1
            val c = cmpPart(x, y)
            if (c != 0) return c
        }
        return 0
    }

    private fun looksLikeVersion(v: String) = v.isNotBlank() && v.trim().removePrefix("v").firstOrNull()?.isDigit() == true

    /** Whether [version] satisfies [dep]; null when it can't tell. */
    fun matches(version: String?, dep: ModDependency): Boolean? {
        if (version == null || !looksLikeVersion(version)) return null
        val ranges = dep.ranges.map { it.trim() }.filter { it.isNotEmpty() }
        if (ranges.isEmpty()) return true
        val results = ranges.map { r -> if (dep.syntax == RangeSyntax.MAVEN) maven(version, r) else fabric(version, r) }
        if (results.any { it == true }) return true
        if (results.all { it == false }) return false
        return null
    }

    // -- Maven (Forge, NeoForge): "[1.0,2.0)", "[1.0,)", "(,1.0]", "[1.0]", several joined by commas --

    internal fun maven(version: String, spec: String): Boolean? {
        val s = spec.replace(" ", "")
        if (s == "*" || s.isEmpty()) return true
        if (s.first() != '[' && s.first() != '(') return true // a bare version is only a recommendation: anything goes
        val parts = Regex("""[\[(][^\])]*[\])]""").findAll(s).map { it.value }.toList()
        if (parts.isEmpty()) return null
        return parts.any { r ->
            val lowInc = r.first() == '['; val highInc = r.last() == ']'
            val inner = r.substring(1, r.length - 1)
            if (',' !in inner) return@any compare(version, inner) == 0
            val low = inner.substringBefore(','); val high = inner.substringAfter(',')
            val okLow = low.isEmpty() || compare(version, low).let { if (lowInc) it >= 0 else it > 0 }
            val okHigh = high.isEmpty() || compare(version, high).let { if (highInc) it <= 0 else it < 0 }
            okLow && okHigh
        }
    }

    // -- Fabric: ">=1.2 <2", "~1.2", "^1.2", "1.21.x", "*", "=1.0" --

    internal fun fabric(version: String, spec: String): Boolean? {
        val preds = spec.split(' ').map { it.trim() }.filter { it.isNotEmpty() }
        if (preds.isEmpty()) return true
        var unknown = false
        for (p in preds) {
            val ok = fabricOne(version, p)
            if (ok == false) return false
            if (ok == null) unknown = true
        }
        return if (unknown) null else true
    }

    private fun fabricOne(version: String, p: String): Boolean? {
        if (p == "*") return true
        val op = listOf(">=", "<=", ">", "<", "=", "~", "^").firstOrNull { p.startsWith(it) }
        val v = p.removePrefix(op ?: "")
        if (!looksLikeVersion(v)) return null
        val nums = v.substringBefore('-').substringBefore('+').split('.')
        if (op == null && nums.any { it == "x" || it == "X" || it == "*" }) {
            // wildcard: every given part must match
            val have = version.substringBefore('-').substringBefore('+').split('.')
            return nums.withIndex().all { (i, n) -> n == "x" || n == "X" || n == "*" || have.getOrNull(i)?.let { compare(it, n) == 0 } ?: (n == "0") }
        }
        val c = compare(version, v)
        return when (op) {
            ">=" -> c >= 0
            "<=" -> c <= 0
            ">" -> c > 0
            "<" -> c < 0
            "=", null -> c == 0
            "~" -> c >= 0 && compare(version, bump(nums, 1)) < 0
            "^" -> c >= 0 && compare(version, bump(nums, if (nums[0] == "0") 1 else 0)) < 0
            else -> null
        }
    }

    /** "1.2.3" bumped at [index] → "1.3" (index 1). */
    private fun bump(nums: List<String>, index: Int): String {
        val i = index.coerceAtMost(nums.size - 1)
        val n = nums[i].toLongOrNull() ?: return nums.joinToString(".")
        return (nums.take(i) + (n + 1).toString()).joinToString(".") + if (i == 0) ".0" else ""
    }
}
