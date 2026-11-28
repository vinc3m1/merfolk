// The user journey model: preview tier. Port changes line by line to JourneyModel.kt.
//
// The fields are Mermaid 12.2.0's journey database (diagrams/user-journey/journeyDb.js): the sections
// in order, the tasks in order with the section in force, the score and the people, and the actors
// (getActors: everyone named on a task, once each, sorted). Texts are as written, with Mermaid's
// entity placeholders turned back into the source's `#name;` (as the oracle's projection does).

/// One task, `name: score: people`: its `elementId` (`task:` + its index), `name` as written (Mermaid
/// keeps white space before the colon), the `section` in force (empty before the first `section`),
/// the `score` (JavaScript's `Number()` of what was written: any number, or NaN), the `people` (split
/// at commas and trimmed; empty when there is no second colon, and `T: 5:` names one person with an
/// empty name, as in Mermaid), and the `range` of the statement.
@_spi(Preview)
public struct JourneyTask: Hashable, Sendable, CustomStringConvertible {
    public let elementId: String
    public let name: String
    public let section: String
    public let score: Double
    public let people: [String]
    public let range: SourceRange

    package init(_ elementId: String, _ name: String, _ section: String, _ score: Double, _ people: [String], _ range: SourceRange) {
        self.elementId = elementId
        self.name = name
        self.section = section
        self.score = score
        self.people = people
        self.range = range
    }

    // The score by its bits, so a NaN score equals itself, as in Kotlin.
    public static func == (a: JourneyTask, b: JourneyTask) -> Bool {
        a.elementId == b.elementId && a.name == b.name && a.section == b.section && a.score.bitPattern == b.score.bitPattern
            && a.people == b.people && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(elementId)
        hasher.combine(name)
        hasher.combine(section)
        hasher.combine(score.bitPattern)
        hasher.combine(people)
        hasher.combine(range)
    }

    public var description: String { "JourneyTask(\(elementId), \"\(name)\", section=\"\(section)\", score=\(score), people=\(people), \(range))" }
}

/// A user journey (`journey`): its `title` statement (`title`), `sections` and `tasks` as Mermaid's
/// database holds them, `accTitle`, `accDescr`, the frontmatter `title` (drawn when there is no
/// `title` statement, as Mermaid's renderer does) and the source's `themeVariables`.
@_spi(Preview)
public struct JourneyModel: Hashable, Sendable, CustomStringConvertible {
    public let title: String?
    public let sections: [String]
    public let tasks: [JourneyTask]
    public let accTitle: String?
    public let accDescr: String?
    public let frontmatterTitle: String?
    public let themeVariables: [ThemeVariable]

    package init(
        _ title: String?, _ sections: [String], _ tasks: [JourneyTask], accTitle: String? = nil, accDescr: String? = nil,
        frontmatterTitle: String? = nil, themeVariables: [ThemeVariable] = []
    ) {
        self.title = title
        self.sections = sections
        self.tasks = tasks
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.frontmatterTitle = frontmatterTitle
        self.themeVariables = themeVariables
    }

    /// User journeys have no direction.
    public var direction: FlowDirection? { nil }

    /// True when there is nothing to draw yet.
    public var isEmpty: Bool { tasks.isEmpty && title == nil && frontmatterTitle == nil }

    /// Everyone named on a task, once each, in UTF-16 order (Mermaid's getActors). Mermaid sorts the
    /// names as its database holds them, with entities encoded (`#amp;` is `ﬂ°amp¶ß`), so they sort so.
    public var actors: [String] {
        var seen = Set<[UInt16]>() // lookup only, never iterated
        var names: [String] = []
        var keys: [[UInt16]] = []
        for t in tasks {
            for p in t.people {
                let u = Array(p.utf16)
                if !seen.insert(u).inserted { continue }
                names.append(p)
                keys.append(ClassEntityText(u).text)
            }
        }
        var order: [Int] = []
        for i in names.indices { order.append(i) }
        // parity: a total order: the index breaks ties (the keys are UTF-16 units).
        order.sort { a, b in
            let ka = keys[a]
            let kb = keys[b]
            return ka.lexicographicallyPrecedes(kb) || (ka == kb && a < b)
        }
        var out: [String] = []
        for i in order { out.append(names[i]) }
        return out
    }

    /// The title drawn: the `title` statement's, else the frontmatter's.
    public var drawnTitle: String? { title ?? frontmatterTitle }

    public var description: String { "JourneyModel(title=\(title ?? "nil"), sections=\(sections), tasks=\(tasks))" }
}
