package com.makeramen.merfolk.core

// The git graph model: preview tier. Port changes line by line to GitGraphModel.swift.
//
// The fields are Mermaid 12.2.0's git graph database (diagrams/git/gitGraphAst.ts): the commits in
// `seq` order (a commit whose id a later one reuses is replaced by it, as in Mermaid's map), the
// branches in drawing order (getBranchesAsObjArray) with each one's head, the current branch and head
// after the last statement, the direction, and the `gitGraph` settings the renderer reads.

/**
 * What a commit is drawn as, by Mermaid's `commitType` names: [NORMAL], [REVERSE] and [HIGHLIGHT]
 * (`commit type: …`), [MERGE] (`merge`) and [CHERRY_PICK] (`cherry-pick`).
 */
@MerfolkPreview
public enum class GitCommitType { NORMAL, REVERSE, HIGHLIGHT, MERGE, CHERRY_PICK }

/**
 * One commit. [id] is the source's (`id: "…"`), or for a commit without one an id merfolk makes as
 * Mermaid does, `<seq>-` and seven hex digits; Mermaid's are random, merfolk's are derived from [seq]
 * ([generatedId] is then true), so the same text always gives the same ids. [elementId] is `node:` +
 * [id]. [message] is the source's (`msg:`, or a bare string), or what Mermaid writes for a merge
 * (`merged branch X into Y`) and a cherry-pick (`cherry-picked <message> into Y`). [type] is
 * [GitCommitType.MERGE] for a merge, whose `type:` is [customType]; [customId] says a merge's id came
 * from the source. [tags] are in source order (a cherry-pick without `tag:` has Mermaid's
 * `cherry-pick:<id>`); [parents] are the ids of the commit before it on its branch and, for a merge
 * or a cherry-pick, the merged branch's head or the picked commit. [branch] is the branch it is on;
 * [mergedBranch] the branch a merge took in, [pickedCommit] the commit a cherry-pick copied (both
 * null otherwise). [range] is its statement.
 */
@MerfolkPreview
public class GitCommit internal constructor(
    public val id: String,
    public val elementId: String,
    public val generatedId: Boolean,
    public val message: String,
    public val seq: Int,
    public val type: GitCommitType,
    public val customType: GitCommitType?,
    public val customId: Boolean,
    public val tags: List<String>,
    public val parents: List<String>,
    public val branch: String,
    public val mergedBranch: String?,
    public val pickedCommit: String?,
    public val range: SourceRange,
) {
    /** What the commit is drawn as: a merge's [customType] when it has one, else its [type]. */
    public val symbol: GitCommitType
        get() = customType ?: type

    override fun equals(other: Any?): Boolean =
        other is GitCommit && id == other.id && elementId == other.elementId && generatedId == other.generatedId &&
            message == other.message && seq == other.seq && type == other.type && customType == other.customType &&
            customId == other.customId && tags == other.tags && parents == other.parents && branch == other.branch &&
            mergedBranch == other.mergedBranch && pickedCommit == other.pickedCommit && range == other.range

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + seq
        result = 31 * result + type.hashCode()
        result = 31 * result + parents.hashCode()
        result = 31 * result + branch.hashCode()
        result = 31 * result + range.hashCode()
        return result
    }

    override fun toString(): String = "GitCommit($id, $type" + (if (customType == null) "" else "/$customType") +
        ", on $branch, parents=$parents" + (if (tags.isEmpty()) "" else ", tags=$tags") + ")"
}

/**
 * A branch: its [name], [elementId] (`cluster:` + name), the `order:` it was given (0 for none, as
 * Mermaid's parser gives; the main branch has the `mainBranchOrder` setting), its [head] (the id of its latest commit, or of the
 * commit it was made from; null while there is none), and the [range] of its `branch` statement (null
 * for the main branch, which no statement makes).
 */
@MerfolkPreview
public class GitBranch internal constructor(
    public val name: String,
    public val elementId: String,
    public val order: Double,
    public val head: String?,
    public val range: SourceRange?,
) {
    override fun equals(other: Any?): Boolean =
        other is GitBranch && name == other.name && elementId == other.elementId && order == other.order &&
            head == other.head && range == other.range

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + order.hashCode()
        result = 31 * result + (head?.hashCode() ?: 0)
        result = 31 * result + (range?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String = "GitBranch($name, head=$head, order=$order)"
}

/**
 * The `gitGraph` settings (frontmatter `config: gitGraph:` or a directive), Mermaid's defaults when
 * not given: [mainBranchName] (`main`), [mainBranchOrder] (0), [showBranches], [showCommitLabel] and
 * [rotateCommitLabel] (true), [parallelCommits] (false). The flags are read as JavaScript reads them for
 * truth, and [mainBranchOrder] as JavaScript's `Number()` of the setting, so it may be infinite.
 */
@MerfolkPreview
public class GitGraphConfig internal constructor(
    public val mainBranchName: String = "main",
    public val mainBranchOrder: Double = 0.0,
    public val showBranches: Boolean = true,
    public val showCommitLabel: Boolean = true,
    public val rotateCommitLabel: Boolean = true,
    public val parallelCommits: Boolean = false,
) {
    override fun equals(other: Any?): Boolean =
        other is GitGraphConfig && mainBranchName == other.mainBranchName && mainBranchOrder == other.mainBranchOrder &&
            showBranches == other.showBranches && showCommitLabel == other.showCommitLabel &&
            rotateCommitLabel == other.rotateCommitLabel && parallelCommits == other.parallelCommits

    override fun hashCode(): Int {
        var result = mainBranchName.hashCode()
        result = 31 * result + mainBranchOrder.hashCode()
        result = 31 * result + showBranches.hashCode()
        result = 31 * result + showCommitLabel.hashCode()
        result = 31 * result + rotateCommitLabel.hashCode()
        result = 31 * result + parallelCommits.hashCode()
        return result
    }

    override fun toString(): String =
        "GitGraphConfig(main=$mainBranchName, order=$mainBranchOrder, branches=$showBranches, labels=$showCommitLabel, " +
            "rotate=$rotateCommitLabel, parallel=$parallelCommits)"

    internal companion object {
        val DEFAULT = GitGraphConfig()
    }
}

/**
 * A git graph (`gitGraph`): [commits] and [branches] as Mermaid 12.2.0's database holds them, the
 * [currentBranch] and [head] (the id of the commit checked out, or null) after the last statement, the
 * [direction] (`gitGraph TB:`; LR by default), the [config], `accTitle`, `accDescr`, the `title`
 * statement's [title], the frontmatter's [frontmatterTitle] (drawn when there is no `title`
 * statement), and the source's `themeVariables`.
 */
@MerfolkPreview
public class GitGraphModel internal constructor(
    override val direction: FlowDirection,
    public val commits: List<GitCommit>,
    public val branches: List<GitBranch>,
    public val currentBranch: String,
    public val head: String?,
    public val config: GitGraphConfig = GitGraphConfig.DEFAULT,
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val title: String? = null,
    public val frontmatterTitle: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
) : DiagramModel {
    /** Nothing to draw: no commit, and no branch lane drawn. */
    override val isEmpty: Boolean
        get() = commits.isEmpty() && (!config.showBranches || branches.isEmpty())

    /** The title drawn above the diagram: the `title` statement's, else the frontmatter's. */
    public val drawnTitle: String?
        get() = title ?: frontmatterTitle

    override fun equals(other: Any?): Boolean =
        other is GitGraphModel && direction == other.direction && commits == other.commits && branches == other.branches &&
            currentBranch == other.currentBranch && head == other.head && config == other.config &&
            accTitle == other.accTitle && accDescr == other.accDescr && title == other.title &&
            frontmatterTitle == other.frontmatterTitle && themeVariables == other.themeVariables

    override fun hashCode(): Int {
        var result = direction.hashCode()
        result = 31 * result + commits.hashCode()
        result = 31 * result + branches.hashCode()
        result = 31 * result + currentBranch.hashCode()
        result = 31 * result + (head?.hashCode() ?: 0)
        result = 31 * result + config.hashCode()
        return result
    }

    override fun toString(): String = "GitGraphModel($direction, commits=$commits, branches=$branches, current=$currentBranch)"
}
