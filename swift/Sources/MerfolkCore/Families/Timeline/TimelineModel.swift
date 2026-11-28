// The timeline model: preview tier. Port changes line by line to TimelineModel.kt.
//
// The model keeps what Mermaid 12.2.0's timeline DB holds after a parse (diagrams/timeline/timelineDb.js):
// the sections in order, the time periods (Mermaid's tasks) with the section each was declared in and
// its events, the direction from the header, the `title` and the accessibility fields. Element ids
// come from each item's place in the source, which a line appended later never changes.

/// A `section` line: its `name` as written (Mermaid's text after `section `, trailing white space
/// kept) and `elementId`, `section:` + its index in `TimelineModel.sections`.
@_spi(Preview)
public struct TimelineSection: Hashable, Sendable, CustomStringConvertible {
    public let name: String
    public let elementId: String
    public let range: SourceRange

    package init(_ name: String, _ elementId: String, _ range: SourceRange) {
        self.name = name
        self.elementId = elementId
        self.range = range
    }

    public var description: String { "TimelineSection(\(elementId), \"\(name)\")" }
}

/// One event of a time period (`: text`): its `text` as written after `: ` (Mermaid keeps the white
/// space before a following `:`) and `elementId`, `event:` + the period's index, `.`, and the
/// event's index in its period.
@_spi(Preview)
public struct TimelineEvent: Hashable, Sendable, CustomStringConvertible {
    public let text: String
    public let elementId: String
    public let range: SourceRange

    package init(_ text: String, _ elementId: String, _ range: SourceRange) {
        self.text = text
        self.elementId = elementId
        self.range = range
    }

    public var description: String { "TimelineEvent(\(elementId), \"\(text)\")" }
}

/// A time period (Mermaid's task): its `text` as written (white space before a `:` kept),
/// `elementId` (`period:` + its index), `section` (the index of the section it was declared in, nil
/// before the first), `sectionName` (Mermaid's `section` for it, `""` before the first) and `events`.
@_spi(Preview)
public struct TimelinePeriod: Hashable, Sendable, CustomStringConvertible {
    public let text: String
    public let elementId: String
    public let section: Int?
    public let sectionName: String
    public let events: [TimelineEvent]
    public let range: SourceRange

    package init(_ text: String, _ elementId: String, _ section: Int?, _ sectionName: String, _ events: [TimelineEvent], _ range: SourceRange) {
        self.text = text
        self.elementId = elementId
        self.section = section
        self.sectionName = sectionName
        self.events = events
        self.range = range
    }

    public var description: String { "TimelinePeriod(\(elementId), \"\(text)\", events=\(events))" }

    /// This period with `event` added.
    func withEvent(_ event: TimelineEvent) -> TimelinePeriod {
        TimelinePeriod(text, elementId, section, sectionName, events + [event], range)
    }
}

/// A timeline (`timeline`): `sections` and `periods` in source order, the `direction` (`lr`, or `tb`
/// for `timeline TD`, which Mermaid draws running down), the `title` statement, `accTitle`,
/// `accDescr`, the frontmatter title (`frontmatterTitle`, which Mermaid does not draw), the source's
/// `themeVariables`, and `timeline.disableMulticolor`.
@_spi(Preview)
public struct TimelineModel: Hashable, Sendable, CustomStringConvertible {
    public let direction: FlowDirection
    public let sections: [TimelineSection]
    public let periods: [TimelinePeriod]
    public let title: String?
    public let accTitle: String?
    public let accDescr: String?
    public let frontmatterTitle: String?
    public let themeVariables: [ThemeVariable]
    public let disableMulticolor: Bool

    package init(
        _ direction: FlowDirection, _ sections: [TimelineSection], _ periods: [TimelinePeriod], title: String? = nil,
        accTitle: String? = nil, accDescr: String? = nil, frontmatterTitle: String? = nil, themeVariables: [ThemeVariable] = [],
        disableMulticolor: Bool = false
    ) {
        self.direction = direction
        self.sections = sections
        self.periods = periods
        self.title = title
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.frontmatterTitle = frontmatterTitle
        self.themeVariables = themeVariables
        self.disableMulticolor = disableMulticolor
    }

    /// True when there is nothing to draw yet.
    public var isEmpty: Bool { periods.isEmpty && sections.isEmpty && title == nil }

    public var description: String { "TimelineModel(\(direction), sections=\(sections), periods=\(periods))" }
}
