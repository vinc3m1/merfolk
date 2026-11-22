// The git graph model: preview tier. Port changes line by line to GitGraphModel.kt.
//
// The fields are Mermaid 12.2.0's git graph database (diagrams/git/gitGraphAst.ts): the commits in
// `seq` order (a commit whose id a later one reuses is replaced by it, as in Mermaid's map), the
// branches in drawing order (getBranchesAsObjArray) with each one's head, the current branch and head
// after the last statement, the direction, and the `gitGraph` settings the renderer reads.

/// What a commit is drawn as, by Mermaid's `commitType` names: `normal`, `reverse` and `highlight`
/// (`commit type: …`), `merge` (`merge`) and `cherryPick` (`cherry-pick`). The raw value is Mermaid's name.
@_spi(Preview)
public enum GitCommitType: String, Hashable, Sendable {
    case normal = "NORMAL"
    case reverse = "REVERSE"
    case highlight = "HIGHLIGHT"
    case merge = "MERGE"
    case cherryPick = "CHERRY_PICK"
}

/// One commit. `id` is the source's (`id: "…"`), or for a commit without one an id merfolk makes as
/// Mermaid does, `<seq>-` and seven hex digits; Mermaid's are random, merfolk's are derived from `seq`
/// (`generatedId` is then true), so the same text always gives the same ids. `elementId` is `node:` +
/// `id`. `message` is the source's (`msg:`, or a bare string), or what Mermaid writes for a merge
/// (`merged branch X into Y`) and a cherry-pick (`cherry-picked <message> into Y`). `type` is
/// `.merge` for a merge, whose `type:` is `customType`; `customId` says a merge's id came from the
/// source. `tags` are in source order (a cherry-pick without `tag:` has Mermaid's `cherry-pick:<id>`);
/// `parents` are the ids of the commit before it on its branch and, for a merge or a cherry-pick, the
/// merged branch's head or the picked commit. `branch` is the branch it is on; `mergedBranch` the
/// branch a merge took in, `pickedCommit` the commit a cherry-pick copied (both nil otherwise).
/// `range` is its statement.
@_spi(Preview)
public struct GitCommit: Hashable, Sendable, CustomStringConvertible {
    public let id: String
    public let elementId: String
    public let generatedId: Bool
    public let message: String
    public let seq: Int
    public let type: GitCommitType
    public let customType: GitCommitType?
    public let customId: Bool
    public let tags: [String]
    public let parents: [String]
    public let branch: String
    public let mergedBranch: String?
    public let pickedCommit: String?
    public let range: SourceRange

    package init(
        _ id: String, _ elementId: String, _ generatedId: Bool, _ message: String, _ seq: Int, _ type: GitCommitType,
        _ customType: GitCommitType?, _ customId: Bool, _ tags: [String], _ parents: [String], _ branch: String,
        _ mergedBranch: String?, _ pickedCommit: String?, _ range: SourceRange
    ) {
        self.id = id
        self.elementId = elementId
        self.generatedId = generatedId
        self.message = message
        self.seq = seq
        self.type = type
        self.customType = customType
        self.customId = customId
        self.tags = tags
        self.parents = parents
        self.branch = branch
        self.mergedBranch = mergedBranch
        self.pickedCommit = pickedCommit
        self.range = range
    }

    /// What the commit is drawn as: a merge's `customType` when it has one, else its `type`.
    public var symbol: GitCommitType { customType ?? type }

    public var description: String {
        "GitCommit(\(id), \(type.rawValue)" + (customType.map { "/\($0.rawValue)" } ?? "") + ", on \(branch), parents=\(parents)"
            + (tags.isEmpty ? "" : ", tags=\(tags)") + ")"
    }
}

/// A branch: its `name`, `elementId` (`cluster:` + name), the `order:` it was given (0 for none, as
/// Mermaid's parser gives; the main branch has the `mainBranchOrder` setting), its `head` (the id of
/// its latest commit, or of the commit it was made from; nil while there is none), and the `range` of
/// its `branch` statement (nil for the main branch, which no statement makes).
@_spi(Preview)
public struct GitBranch: Hashable, Sendable, CustomStringConvertible {
    public let name: String
    public let elementId: String
    public let order: Double
    public let head: String?
    public let range: SourceRange?

    package init(_ name: String, _ elementId: String, _ order: Double, _ head: String?, _ range: SourceRange?) {
        self.name = name
        self.elementId = elementId
        self.order = order
        self.head = head
        self.range = range
    }

    public var description: String { "GitBranch(\(name), head=\(head ?? "nil"), order=\(order))" }
}

/// The `gitGraph` settings (frontmatter `config: gitGraph:` or a directive), Mermaid's defaults when
/// not given: `mainBranchName` (`main`), `mainBranchOrder` (0), `showBranches`, `showCommitLabel` and
/// `rotateCommitLabel` (true), `parallelCommits` (false). The flags are read as JavaScript reads them for
/// truth, and `mainBranchOrder` as JavaScript's `Number()` of the setting, so it may be infinite.
@_spi(Preview)
public struct GitGraphConfig: Hashable, Sendable, CustomStringConvertible {
    public let mainBranchName: String
    public let mainBranchOrder: Double
    public let showBranches: Bool
    public let showCommitLabel: Bool
    public let rotateCommitLabel: Bool
    public let parallelCommits: Bool

    package init(
        mainBranchName: String = "main", mainBranchOrder: Double = 0.0, showBranches: Bool = true, showCommitLabel: Bool = true,
        rotateCommitLabel: Bool = true, parallelCommits: Bool = false
    ) {
        self.mainBranchName = mainBranchName
        self.mainBranchOrder = mainBranchOrder
        self.showBranches = showBranches
        self.showCommitLabel = showCommitLabel
        self.rotateCommitLabel = rotateCommitLabel
        self.parallelCommits = parallelCommits
    }

    package static let defaultConfig = GitGraphConfig()

    public var description: String {
        "GitGraphConfig(main=\(mainBranchName), order=\(mainBranchOrder), branches=\(showBranches), labels=\(showCommitLabel), "
            + "rotate=\(rotateCommitLabel), parallel=\(parallelCommits))"
    }
}

/// A git graph (`gitGraph`): `commits` and `branches` as Mermaid 12.2.0's database holds them, the
/// `currentBranch` and `head` (the id of the commit checked out, or nil) after the last statement, the
/// `direction` (`gitGraph TB:`; LR by default), the `config`, `accTitle`, `accDescr`, the `title`
/// statement's `title`, the frontmatter's `frontmatterTitle` (drawn when there is no `title`
/// statement), and the source's `themeVariables`.
@_spi(Preview)
public struct GitGraphModel: Hashable, Sendable, CustomStringConvertible {
    public let direction: FlowDirection
    public let commits: [GitCommit]
    public let branches: [GitBranch]
    public let currentBranch: String
    public let head: String?
    public let config: GitGraphConfig
    public let accTitle: String?
    public let accDescr: String?
    public let title: String?
    public let frontmatterTitle: String?
    public let themeVariables: [ThemeVariable]

    package init(
        _ direction: FlowDirection, _ commits: [GitCommit], _ branches: [GitBranch], _ currentBranch: String, _ head: String?,
        config: GitGraphConfig = .defaultConfig, accTitle: String? = nil, accDescr: String? = nil, title: String? = nil,
        frontmatterTitle: String? = nil, themeVariables: [ThemeVariable] = []
    ) {
        self.direction = direction
        self.commits = commits
        self.branches = branches
        self.currentBranch = currentBranch
        self.head = head
        self.config = config
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.title = title
        self.frontmatterTitle = frontmatterTitle
        self.themeVariables = themeVariables
    }

    /// Nothing to draw: no commit, and no branch lane drawn.
    public var isEmpty: Bool { commits.isEmpty && (!config.showBranches || branches.isEmpty) }

    /// The title drawn above the diagram: the `title` statement's, else the frontmatter's.
    public var drawnTitle: String? { title ?? frontmatterTitle }

    public var description: String { "GitGraphModel(\(direction), commits=\(commits), branches=\(branches), current=\(currentBranch))" }
}
