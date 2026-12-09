// The event modeling diagram model: preview tier. Port changes line by line to EventModelingModel.kt.
//
// The model keeps what Mermaid 12.2.0's Langium tree holds after a parse (packages/parser/src/language/
// eventmodeling/event-modeling.langium, which diagrams/eventmodeling/db.ts keeps whole): the frames, data
// blocks, notes, entities and given-when-then specifications in source order, each reference as written
// (Mermaid never resolves them), each value as its whole token. Where the frames go (swimlanes, boxes,
// relations) is the scene's work (EventModelingLayout.swift), as it is Mermaid's db.getState().
//
// Texts compare by their UTF-16 units, as in Kotlin.

/// One frame: `tf` or `timeframe` (a time frame), `rf` or `resetframe` (`reset`).
///
/// - `name`: the frame's name, one to three digits as written (`01` and `1` are two names).
/// - `entityType`: the model entity type as written: `ui`, `pcr`, `processor`, `rmo`, `readmodel`,
///   `cmd`, `command`, `evt` or `event`.
/// - `identifier`: the qualified name, its parts joined with `.` (white space and comments between
///   them dropped, as Langium joins them).
/// - `sources`: the frame names after `->>`, as written, in order.
/// - `dataReference`: the data block named in `[[…]]`, or nil.
/// - `dataType`: the data type in backticks before the inline value (`json`, `jsobj`, …), or nil.
/// - `dataInline`: the inline value's whole token, delimiters and all (`{ a: 1 }`, `"x"`), or nil.
/// - `elementId`: `frame:` and `name`.
@_spi(Preview)
public struct EventModelingFrame: Hashable, Sendable, CustomStringConvertible {
    public let name: String
    public let reset: Bool
    public let entityType: String
    public let identifier: String
    public let sources: [String]
    public let dataReference: String?
    public let dataType: String?
    public let dataInline: String?
    public let elementId: String
    public let range: SourceRange

    package init(
        _ name: String, _ reset: Bool, _ entityType: String, _ identifier: String, _ sources: [String], _ dataReference: String?,
        _ dataType: String?, _ dataInline: String?, _ elementId: String, _ range: SourceRange
    ) {
        self.name = name
        self.reset = reset
        self.entityType = entityType
        self.identifier = identifier
        self.sources = sources
        self.dataReference = dataReference
        self.dataType = dataType
        self.dataInline = dataInline
        self.elementId = elementId
        self.range = range
    }

    public static func == (a: EventModelingFrame, b: EventModelingFrame) -> Bool {
        u(a.name) == u(b.name) && a.reset == b.reset && u(a.entityType) == u(b.entityType) && u(a.identifier) == u(b.identifier)
            && a.sources.map(u) == b.sources.map(u) && a.dataReference.map(u) == b.dataReference.map(u)
            && a.dataType.map(u) == b.dataType.map(u) && a.dataInline.map(u) == b.dataInline.map(u) && u(a.elementId) == u(b.elementId)
            && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(u(name))
        hasher.combine(reset)
        hasher.combine(u(entityType))
        hasher.combine(u(identifier))
        hasher.combine(sources.map(u))
        hasher.combine(dataReference.map(u))
        hasher.combine(dataType.map(u))
        hasher.combine(dataInline.map(u))
        hasher.combine(u(elementId))
        hasher.combine(range)
    }

    public var description: String { "EventModelingFrame(\(reset ? "rf" : "tf") \(name) \(entityType) \(identifier))" }
}

/// A data block, `data <name> {…}`: `block` is the whole token, from `{` through the line break after
/// the closing `}` (Mermaid's `dataBlockValue`).
@_spi(Preview)
public struct EventModelingData: Hashable, Sendable, CustomStringConvertible {
    public let name: String
    public let dataType: String?
    public let block: String
    public let range: SourceRange

    package init(_ name: String, _ dataType: String?, _ block: String, _ range: SourceRange) {
        self.name = name
        self.dataType = dataType
        self.block = block
        self.range = range
    }

    public static func == (a: EventModelingData, b: EventModelingData) -> Bool {
        u(a.name) == u(b.name) && a.dataType.map(u) == b.dataType.map(u) && u(a.block) == u(b.block) && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(u(name))
        hasher.combine(dataType.map(u))
        hasher.combine(u(block))
        hasher.combine(range)
    }

    public var description: String { "EventModelingData(\(name))" }
}

/// A note on a frame, `note <frame> {…}`: `frame` as written, `block` as for `EventModelingData`. Mermaid draws none.
@_spi(Preview)
public struct EventModelingNote: Hashable, Sendable, CustomStringConvertible {
    public let frame: String
    public let dataType: String?
    public let block: String
    public let range: SourceRange

    package init(_ frame: String, _ dataType: String?, _ block: String, _ range: SourceRange) {
        self.frame = frame
        self.dataType = dataType
        self.block = block
        self.range = range
    }

    public static func == (a: EventModelingNote, b: EventModelingNote) -> Bool {
        u(a.frame) == u(b.frame) && a.dataType.map(u) == b.dataType.map(u) && u(a.block) == u(b.block) && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(u(frame))
        hasher.combine(dataType.map(u))
        hasher.combine(u(block))
        hasher.combine(range)
    }

    public var description: String { "EventModelingNote(\(frame))" }
}

/// An entity, `entity <qualified name>`: its `name` as `EventModelingFrame.identifier` joins it. Mermaid draws none.
@_spi(Preview)
public struct EventModelingEntity: Hashable, Sendable, CustomStringConvertible {
    public let name: String
    public let range: SourceRange

    package init(_ name: String, _ range: SourceRange) {
        self.name = name
        self.range = range
    }

    public static func == (a: EventModelingEntity, b: EventModelingEntity) -> Bool { u(a.name) == u(b.name) && a.range == b.range }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(u(name))
        hasher.combine(range)
    }

    public var description: String { "EventModelingEntity(\(name))" }
}

/// One entry of a given-when-then list: a model entity type and an entity's name, as written.
@_spi(Preview)
public struct EventModelingGwtEntry: Hashable, Sendable, CustomStringConvertible {
    public let entityType: String
    public let entity: String

    package init(_ entityType: String, _ entity: String) {
        self.entityType = entityType
        self.entity = entity
    }

    public static func == (a: EventModelingGwtEntry, b: EventModelingGwtEntry) -> Bool {
        u(a.entityType) == u(b.entityType) && u(a.entity) == u(b.entity)
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(u(entityType))
        hasher.combine(u(entity))
    }

    public var description: String { "\(entityType) \(entity)" }
}

/// A given-when-then specification on a frame, `gwt <frame> given … [when …] then …`: `frame` as
/// written and its three lists (`whenEntries` empty when there is no `when`). Mermaid draws none.
@_spi(Preview)
public struct EventModelingGwt: Hashable, Sendable, CustomStringConvertible {
    public let frame: String
    public let givenEntries: [EventModelingGwtEntry]
    public let whenEntries: [EventModelingGwtEntry]
    public let thenEntries: [EventModelingGwtEntry]
    public let range: SourceRange

    package init(
        _ frame: String, _ givenEntries: [EventModelingGwtEntry], _ whenEntries: [EventModelingGwtEntry], _ thenEntries: [EventModelingGwtEntry],
        _ range: SourceRange
    ) {
        self.frame = frame
        self.givenEntries = givenEntries
        self.whenEntries = whenEntries
        self.thenEntries = thenEntries
        self.range = range
    }

    public static func == (a: EventModelingGwt, b: EventModelingGwt) -> Bool {
        u(a.frame) == u(b.frame) && a.givenEntries == b.givenEntries && a.whenEntries == b.whenEntries && a.thenEntries == b.thenEntries
            && a.range == b.range
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(u(frame))
        hasher.combine(givenEntries)
        hasher.combine(whenEntries)
        hasher.combine(thenEntries)
        hasher.combine(range)
    }

    public var description: String { "EventModelingGwt(\(frame))" }
}

/// An event modeling diagram (`eventmodeling`): its `frames` (each name once: Mermaid rejects a name
/// given twice), `data` blocks, `notes`, `entities` and given-when-then specifications (`gwts`) in
/// source order; the last `title`, `accTitle` and `accDescr` (read only after a space or tab on a line,
/// each the whole token as Langium keeps it, keyword and all, through commonDb's setter: `title` as
/// written, `accTitle` without its leading white space, `accDescr` without the white space after each
/// line break; Mermaid draws none of them); the `eventmodeling:` `padding` around the drawing, the
/// frontmatter title and the source's `themeVariables`.
@_spi(Preview)
public struct EventModelingModel: Hashable, Sendable, CustomStringConvertible {
    public let frames: [EventModelingFrame]
    public let data: [EventModelingData]
    public let notes: [EventModelingNote]
    public let entities: [EventModelingEntity]
    public let gwts: [EventModelingGwt]
    public let title: String?
    public let accTitle: String?
    public let accDescr: String?
    public let padding: Double
    public let frontmatterTitle: String?
    public let themeVariables: [ThemeVariable]

    package init(
        _ frames: [EventModelingFrame], data: [EventModelingData] = [], notes: [EventModelingNote] = [], entities: [EventModelingEntity] = [],
        gwts: [EventModelingGwt] = [], title: String? = nil, accTitle: String? = nil, accDescr: String? = nil,
        padding: Double = EventModelingModel.defaultPadding, frontmatterTitle: String? = nil, themeVariables: [ThemeVariable] = []
    ) {
        self.frames = frames
        self.data = data
        self.notes = notes
        self.entities = entities
        self.gwts = gwts
        self.title = title
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.padding = padding
        self.frontmatterTitle = frontmatterTitle
        self.themeVariables = themeVariables
    }

    /// Event modeling diagrams have no direction statement: the timeline runs left to right.
    public var direction: FlowDirection? { nil }

    /// True with no frame: notes, entities and specifications are not drawn.
    public var isEmpty: Bool { frames.isEmpty }

    public static func == (a: EventModelingModel, b: EventModelingModel) -> Bool {
        a.frames == b.frames && a.data == b.data && a.notes == b.notes && a.entities == b.entities && a.gwts == b.gwts
            && a.title.map(u) == b.title.map(u) && a.accTitle.map(u) == b.accTitle.map(u) && a.accDescr.map(u) == b.accDescr.map(u)
            && a.padding.bitPattern == b.padding.bitPattern && a.frontmatterTitle.map(u) == b.frontmatterTitle.map(u)
            && a.themeVariables == b.themeVariables
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(frames)
        hasher.combine(data)
        hasher.combine(notes)
        hasher.combine(entities)
        hasher.combine(gwts)
        hasher.combine(title.map(u))
        hasher.combine(accTitle.map(u))
        hasher.combine(accDescr.map(u))
        hasher.combine(padding.bitPattern)
        hasher.combine(frontmatterTitle.map(u))
        hasher.combine(themeVariables)
    }

    public var description: String { "EventModelingModel(frames=\(frames))" }

    /// Mermaid's `eventmodeling.padding`.
    package static let defaultPadding = 30.0
}

/// A text's UTF-16 units, which the model's texts compare by.
private func u(_ s: String) -> [UInt16] { Array(s.utf16) }
