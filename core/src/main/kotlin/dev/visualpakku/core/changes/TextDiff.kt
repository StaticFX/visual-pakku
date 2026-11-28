package dev.visualpakku.core.changes

import org.eclipse.jgit.diff.DiffAlgorithm
import org.eclipse.jgit.diff.RawText
import org.eclipse.jgit.diff.RawTextComparator

/** Unified line diff via JGit's histogram diff (already on the classpath through Pakku). */
object TextDiff {
    fun diff(path: String, before: String?, after: String?, context: Int = 3): FileDiff? {
        if (before == after) return null
        val a = RawText((before ?: "").toByteArray())
        val b = RawText((after ?: "").toByteArray())
        val edits = DiffAlgorithm.getAlgorithm(DiffAlgorithm.SupportedAlgorithm.HISTOGRAM).diff(RawTextComparator.DEFAULT, a, b)
        if (edits.isEmpty()) return null

        // Group edits whose context windows overlap into hunks.
        val groups = mutableListOf<MutableList<org.eclipse.jgit.diff.Edit>>()
        for (e in edits) {
            val last = groups.lastOrNull()?.last()
            if (last != null && e.beginA - last.endA <= context * 2) groups.last() += e else groups += mutableListOf(e)
        }
        var added = 0; var removed = 0
        val hunks = groups.map { g ->
            val startA = maxOf(0, g.first().beginA - context)
            val endA = minOf(a.size(), g.last().endA + context)
            val startB = maxOf(0, g.first().beginB - context)
            val lines = mutableListOf<DiffLine>()
            var ia = startA; var ib = startB
            for (e in g) {
                while (ia < e.beginA) { lines += DiffLine(LineKind.CONTEXT, a.getString(ia), ia + 1, ib + 1); ia++; ib++ }
                for (i in e.beginA until e.endA) { lines += DiffLine(LineKind.REMOVED, a.getString(i), i + 1, null); removed++ }
                for (i in e.beginB until e.endB) { lines += DiffLine(LineKind.ADDED, b.getString(i), null, i + 1); added++ }
                ia = e.endA; ib = e.endB
            }
            while (ia < endA) { lines += DiffLine(LineKind.CONTEXT, a.getString(ia), ia + 1, ib + 1); ia++; ib++ }
            Hunk("@@ -${startA + 1} +${startB + 1} @@", lines)
        }
        return FileDiff(path, hunks, added, removed, isNew = before == null, isDeleted = after == null)
    }
}
