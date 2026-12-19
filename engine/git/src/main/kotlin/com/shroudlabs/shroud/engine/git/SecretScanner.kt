package com.shroudlabs.shroud.engine.git

import com.shroudlabs.shroud.core.domain.SecretFinding
import org.eclipse.jgit.diff.DiffEntry
import org.eclipse.jgit.diff.HistogramDiff
import org.eclipse.jgit.diff.RawText
import org.eclipse.jgit.diff.RawTextComparator
import org.eclipse.jgit.dircache.DirCacheIterator
import org.eclipse.jgit.lib.FileMode
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.ObjectReader
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.treewalk.AbstractTreeIterator
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import org.eclipse.jgit.treewalk.EmptyTreeIterator
import org.eclipse.jgit.treewalk.TreeWalk

/**
 * Port of the template's `secret-scan.py --staged`: forbidden paths plus the added lines of every
 * changed text file. JGit runs no hooks, so this is the only local gate before a commit.
 */
internal class SecretScanner(private val rules: SecretRules) {

    /** Changes staged in the index relative to HEAD (or to nothing before the first commit). */
    fun scanStaged(repo: Repository, head: RevCommit?): List<SecretFinding> = repo.newObjectReader().use { reader ->
        scan(repo, reader, treeOf(reader, head), DirCacheIterator(repo.readDirCache()))
    }

    /** Changes introduced by [commit] relative to its first parent. */
    fun scanCommit(repo: Repository, commit: RevCommit): List<SecretFinding> = repo.newObjectReader().use { reader ->
        val parent = commit.parents.firstOrNull()?.let { repo.parseCommit(it) }
        scan(repo, reader, treeOf(reader, parent), treeOf(reader, commit))
    }

    internal fun scanText(path: String, old: ByteArray?, new: ByteArray): List<SecretFinding> {
        val findings = mutableListOf<SecretFinding>()
        rules.forbiddenPathRule(path)?.let { findings += SecretFinding(path, 0, it) }
        if (new.size > MAX_FILE_BYTES || RawText.isBinary(new)) return findings
        val newText = RawText(new)
        val oldText = old?.takeUnless { RawText.isBinary(it) }?.let(::RawText) ?: RawText(ByteArray(0))
        for (edit in HistogramDiff().diff(RawTextComparator.DEFAULT, oldText, newText)) {
            for (index in edit.beginB until edit.endB) {
                rules.lineRuleIds(newText.getString(index)).forEach { findings += SecretFinding(path, index + 1, it) }
            }
        }
        return findings
    }

    private fun scan(
        repo: Repository,
        reader: ObjectReader,
        old: AbstractTreeIterator,
        new: AbstractTreeIterator,
    ): List<SecretFinding> {
        val walk = TreeWalk(repo, reader).apply {
            isRecursive = true
            addTree(old)
            addTree(new)
        }
        return DiffEntry.scan(walk)
            .filter { it.changeType != DiffEntry.ChangeType.DELETE && it.newMode != FileMode.GITLINK }
            .flatMap { entry ->
                val oldBytes = entry.oldId.toObjectId().takeIf { entry.changeType == DiffEntry.ChangeType.MODIFY }
                    ?.let { reader.read(it) }
                val newId = entry.newId.toObjectId()
                if (reader.getObjectSize(newId, ObjectReader.OBJ_ANY) > MAX_FILE_BYTES) {
                    listOfNotNull(rules.forbiddenPathRule(entry.newPath)?.let { SecretFinding(entry.newPath, 0, it) })
                } else {
                    scanText(entry.newPath, oldBytes, reader.read(newId))
                }
            }
            .distinct()
    }

    private fun ObjectReader.read(id: ObjectId): ByteArray = open(id).bytes

    private fun treeOf(reader: ObjectReader, commit: RevCommit?): AbstractTreeIterator =
        commit?.let { CanonicalTreeParser(null, reader, it.tree) } ?: EmptyTreeIterator()

    private companion object {
        const val MAX_FILE_BYTES = 2 * 1024 * 1024L
    }
}
