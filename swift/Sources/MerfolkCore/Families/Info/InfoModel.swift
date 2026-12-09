// The info diagram model: preview tier. Port changes line by line to InfoModel.kt.
//
// Mermaid 12.2.0's info database (diagrams/info/infoDb.ts) holds only the version it draws; its
// Langium grammar (packages/parser/src/language/info/info.langium) also reads `showInfo`, `title`,
// `accTitle` and `accDescr`, which the database drops. The model keeps what the grammar read, for
// accessibility, and the version merfolk follows (Merfolk.mermaidVersion), which is what it draws.

/// An info diagram (`info`): the `version` it draws (`v` + version: the Mermaid version merfolk
/// follows, as Mermaid's info database gives its own), whether the source says `showInfo` (Mermaid
/// draws the same either way), the `title`, `accTitle` and `accDescr` its grammar read (the last of
/// each; nil for none or an empty one), the frontmatter title (`frontmatterTitle`), the source's
/// `themeVariables`, and the `range` of the `info` header, the version's element.
@_spi(Preview)
public struct InfoModel: Hashable, Sendable, CustomStringConvertible {
    public let version: String
    public let range: SourceRange
    public let showInfo: Bool
    public let title: String?
    public let accTitle: String?
    public let accDescr: String?
    public let frontmatterTitle: String?
    public let themeVariables: [ThemeVariable]

    /// The version text's element id.
    package static let elementId = "node:version"

    package init(
        _ version: String, _ range: SourceRange, showInfo: Bool = false, title: String? = nil, accTitle: String? = nil,
        accDescr: String? = nil, frontmatterTitle: String? = nil, themeVariables: [ThemeVariable] = []
    ) {
        self.version = version
        self.range = range
        self.showInfo = showInfo
        self.title = title
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.frontmatterTitle = frontmatterTitle
        self.themeVariables = themeVariables
    }

    /// Info diagrams have no direction.
    public var direction: FlowDirection? { nil }

    /// Never: an info diagram always draws its version.
    public var isEmpty: Bool { false }

    /// The element id of the version text.
    public var elementId: String { InfoModel.elementId }

    /// What the diagram's screen reader label is: `accTitle`, else the `title` statement's, else the frontmatter's.
    public var accessibilityTitle: String? { accTitle ?? title ?? frontmatterTitle }

    public static func == (a: InfoModel, b: InfoModel) -> Bool {
        a.version.utf16.elementsEqual(b.version.utf16) && a.range == b.range && a.showInfo == b.showInfo
            && same(a.title, b.title) && same(a.accTitle, b.accTitle) && same(a.accDescr, b.accDescr)
            && same(a.frontmatterTitle, b.frontmatterTitle) && a.themeVariables == b.themeVariables
    }

    private static func same(_ a: String?, _ b: String?) -> Bool {
        guard let a, let b else { return a == nil && b == nil }
        return a.utf16.elementsEqual(b.utf16)
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(Array(version.utf16))
        hasher.combine(range)
        hasher.combine(showInfo)
        hasher.combine(title.map { Array($0.utf16) })
        hasher.combine(accTitle.map { Array($0.utf16) })
        hasher.combine(accDescr.map { Array($0.utf16) })
        hasher.combine(frontmatterTitle.map { Array($0.utf16) })
        hasher.combine(themeVariables)
    }

    public var description: String {
        "InfoModel(v\(version)" + (showInfo ? ", showInfo" : "") + (title.map { ", title=\($0)" } ?? "") + ")"
    }
}
