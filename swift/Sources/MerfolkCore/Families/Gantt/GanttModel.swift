// The Gantt chart model: preview tier. Port changes line by line to GanttModel.kt.
//
// The fields are Mermaid 12.2.0's ganttDb (diagrams/gantt/ganttDb.js) after parsing, before
// `getTasks()` schedules anything: each task's tags and its start and end as written. Dates are
// worked out later, for a clock the host gives (`GanttSchedule`), because Mermaid reads the clock
// for tasks that refer to unknown ids, for date fields a format leaves out, and for its today line.

/// A task's `click`: the link (after Mermaid's URL sanitising, as for flowcharts) and the callback.
/// merfolk never opens the link or calls the callback; views hand them to the host with the tap.
@_spi(Preview)
public struct GanttClick: Hashable, Sendable, CustomStringConvertible {
    /// The `href` after sanitising, or nil.
    public let link: String?
    /// The callback's name (`call name(…)`), or nil.
    public let callback: String?
    /// The callback's arguments as Mermaid passes them (split at commas outside double quotes,
    /// trimmed, outer quotes removed); the task id when there are none.
    public let callbackArgs: [String]

    package init(link: String?, callback: String?, callbackArgs: [String]) {
        self.link = link
        self.callback = callback
        self.callbackArgs = callbackArgs
    }

    public var description: String { "GanttClick(link=\(link ?? "null"), callback=\(callback ?? "null")\(callbackArgs))" }
}

/// One task line, `label :tags, id, start, end`, as Mermaid's `addTask` keeps it.
@_spi(Preview)
public struct GanttTask: Hashable, Sendable, CustomStringConvertible {
    /// The id: the first of three fields as written (trimmed), `task1`, `task2`, … for a task with one
    /// or two fields (Mermaid's counter), or nil for a task with more than three fields (Mermaid keeps
    /// no id for it, and cannot schedule it).
    public let id: String?
    /// `task:` + id (`#2`, `#3`, … after it for a repeated id; `task:@` + the task's index for one with
    /// no id): unique, and stable as the source grows.
    public let elementId: String
    /// The text before the `:` as written, trailing spaces included (Mermaid's `task`).
    public let label: String
    /// The section it is in (`section` as written, after its first white space; empty before any).
    public let section: String
    public let active: Bool
    public let done: Bool
    public let crit: Bool
    public let milestone: Bool
    public let vert: Bool
    /// Its row (Mermaid's `order`): 0, 1, 2, … in source order, -1 for a `vert` marker.
    public let order: Int
    /// The start as written (trimmed): a date, `after id …`, or nil for a task with one field, which
    /// starts where the task before it ends.
    public let start: String?
    /// The end as written (trimmed): a date, a duration such as `3d`, or `until id …`.
    public let end: String?
    /// Mermaid's classes for it: `clickable` once per `click` that names it.
    public let classes: [String]
    /// Its `click` link and callback, or nil.
    public let click: GanttClick?
    public let range: SourceRange
    /// The id of the task before it (Mermaid's `prevTaskId`), as Mermaid looks it up: `undefined` for none.
    let previousKey: String
    /// Mermaid's `raw.data`: the fields after the tags, trimmed; more than three leave the task unscheduled.
    let fieldCount: Int

    init(
        _ id: String?, _ elementId: String, _ label: String, _ section: String, _ active: Bool, _ done: Bool, _ crit: Bool,
        _ milestone: Bool, _ vert: Bool, _ order: Int, _ start: String?, _ end: String?, _ classes: [String], _ click: GanttClick?,
        _ range: SourceRange, _ previousKey: String, _ fieldCount: Int
    ) {
        self.id = id
        self.elementId = elementId
        self.label = label
        self.section = section
        self.active = active
        self.done = done
        self.crit = crit
        self.milestone = milestone
        self.vert = vert
        self.order = order
        self.start = start
        self.end = end
        self.classes = classes
        self.click = click
        self.range = range
        self.previousKey = previousKey
        self.fieldCount = fieldCount
    }

    public var description: String { "GanttTask(\(elementId), \"\(label)\", start=\(start ?? "null"), end=\(end ?? "null"))" }
}

/// The `gantt:` settings the layout uses, Mermaid 12.2.0's defaults (`config.schema.yaml`, GanttDiagramConfig) unless the source sets them.
struct GanttSettings: Hashable, Sendable {
    var barHeight: Double?
    var barGap: Double?
    var topPadding: Double?
    var rightPadding: Double?
    var leftPadding: Double?
    var gridLineStartPadding: Double?
    var fontSize: Double?
    var sectionFontSize: Double?
    var numberSectionStyles: Double?
    var axisFormat: String?
    var tickInterval: String?
    var topAxis = false
    var displayMode = ""
    var useWidth: Double?
    var titleTopMargin: Double?

    /// The values set, for `model.json`, as (name, value) pairs in a fixed order.
    func changed() -> [(String, Any)] {
        var out: [(String, Any)] = []
        if let v = barHeight { out.append(("barHeight", v)) }
        if let v = barGap { out.append(("barGap", v)) }
        if let v = topPadding { out.append(("topPadding", v)) }
        if let v = rightPadding { out.append(("rightPadding", v)) }
        if let v = leftPadding { out.append(("leftPadding", v)) }
        if let v = gridLineStartPadding { out.append(("gridLineStartPadding", v)) }
        if let v = fontSize { out.append(("fontSize", v)) }
        if let v = sectionFontSize { out.append(("sectionFontSize", v)) }
        if let v = numberSectionStyles { out.append(("numberSectionStyles", v)) }
        if let v = axisFormat { out.append(("axisFormat", v)) }
        if let v = tickInterval { out.append(("tickInterval", v)) }
        if topAxis { out.append(("topAxis", true)) }
        if !displayMode.isEmpty { out.append(("displayMode", displayMode)) }
        if let v = useWidth { out.append(("useWidth", v)) }
        if let v = titleTopMargin { out.append(("titleTopMargin", v)) }
        return out
    }

    static let defaults = GanttSettings()
}

/// One `click … href` link: the task id and the link, in Mermaid's order.
struct GanttLink: Hashable, Sendable {
    let id: String
    let url: String
}

/// A Gantt chart (`gantt`): its settings, sections and `tasks` as Mermaid 12.2.0's ganttDb holds them
/// after parsing, the diagram `title`, `accTitle`, `accDescr`, the frontmatter `title`, and the
/// source's `themeVariables`. Strings are as written: `dateFormat` keeps the white space after
/// `dateFormat ` (Mermaid trims it where it reads it), `includes` and `excludes` are lower case and
/// split at white space and commas, without repeats.
@_spi(Preview)
public struct GanttModel: Hashable, Sendable, CustomStringConvertible {
    public let dateFormat: String
    public let axisFormat: String
    public let tickInterval: String?
    public let todayMarker: String
    public let includes: [String]
    public let excludes: [String]
    public let inclusiveEndDates: Bool
    /// The day `tickInterval 1week` ticks start on (`weekday monday`, …; `sunday` by default).
    public let weekday: String
    /// The first day of the weekend `excludes weekends` drops (`friday` or `saturday`).
    public let weekend: String
    /// Every `section`, in order, repeats included.
    public let sections: [String]
    public let tasks: [GanttTask]
    /// Each task id a `click … href` named, with the link, in Mermaid's order.
    let links: [GanttLink]
    public let diagramTitle: String?
    public let accTitle: String?
    public let accDescr: String?
    public let title: String?
    public let themeVariables: [ThemeVariable]
    let settings: GanttSettings
    /// `topAxis` written as a statement (lenient mode only: Mermaid's parser fails on it).
    let topAxisStatement: Bool
    /// Where each of `sections` is written, in the same order.
    let sectionRanges: [SourceRange]

    init(
        _ dateFormat: String, _ axisFormat: String, _ tickInterval: String?, _ todayMarker: String, _ includes: [String],
        _ excludes: [String], _ inclusiveEndDates: Bool, _ weekday: String, _ weekend: String, _ sections: [String],
        _ tasks: [GanttTask], _ links: [GanttLink], _ diagramTitle: String?, _ accTitle: String?, _ accDescr: String?,
        _ title: String?, _ themeVariables: [ThemeVariable], _ settings: GanttSettings, _ topAxisStatement: Bool,
        _ sectionRanges: [SourceRange]
    ) {
        self.dateFormat = dateFormat
        self.axisFormat = axisFormat
        self.tickInterval = tickInterval
        self.todayMarker = todayMarker
        self.includes = includes
        self.excludes = excludes
        self.inclusiveEndDates = inclusiveEndDates
        self.weekday = weekday
        self.weekend = weekend
        self.sections = sections
        self.tasks = tasks
        self.links = links
        self.diagramTitle = diagramTitle
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.title = title
        self.themeVariables = themeVariables
        self.settings = settings
        self.topAxisStatement = topAxisStatement
        self.sectionRanges = sectionRanges
    }

    /// Gantt charts have no direction.
    public var direction: FlowDirection? { nil }

    public var isEmpty: Bool { tasks.isEmpty }

    public var description: String { "GanttModel(dateFormat=\"\(dateFormat)\", tasks=\(tasks))" }
}
