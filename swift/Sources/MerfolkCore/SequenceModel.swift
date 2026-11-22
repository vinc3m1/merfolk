// The sequence diagram model: preview tier. Port changes line by line to SequenceModel.kt.
//
// The model keeps what Mermaid 12.2.0's SequenceDB holds after a parse (sequenceDb.ts): the actors in
// declaration order, the boxes, and one flat list of events (`SequenceModel.events`, Mermaid's
// `getMessages()`) that holds the messages and everything else in source order: notes, block starts,
// dividers and ends, activations and `autonumber`. The layout walks that list as Mermaid's renderer
// does. Element ids come from the source (participant ids) or from an event's index, which a statement
// appended later never changes.

/// What one entry of `SequenceModel.events` is: Mermaid's `LINETYPE` name, as `model.json` writes it.
/// The message kinds say the line and its heads: `solid` is `->>`, `dotted` `-->>`, `solidOpen` `->`,
/// `dottedOpen` `-->`, `solidCross` `-x`, `dottedCross` `--x`, `solidPoint` `-)`, `dottedPoint` `--)`,
/// `bidirectionalSolid` `<<->>`, `bidirectionalDotted` `<<-->>`, and the half arrows.
@_spi(Preview)
public enum SequenceEventKind: String, Hashable, Sendable, CaseIterable {
    case solid = "SOLID", dotted = "DOTTED", note = "NOTE", solidCross = "SOLID_CROSS", dottedCross = "DOTTED_CROSS"
    case solidOpen = "SOLID_OPEN", dottedOpen = "DOTTED_OPEN"
    case loopStart = "LOOP_START", loopEnd = "LOOP_END", altStart = "ALT_START", altElse = "ALT_ELSE", altEnd = "ALT_END"
    case optStart = "OPT_START", optEnd = "OPT_END"
    case activeStart = "ACTIVE_START", activeEnd = "ACTIVE_END", parStart = "PAR_START", parAnd = "PAR_AND", parEnd = "PAR_END"
    case rectStart = "RECT_START", rectEnd = "RECT_END"
    case solidPoint = "SOLID_POINT", dottedPoint = "DOTTED_POINT", autonumber = "AUTONUMBER"
    case criticalStart = "CRITICAL_START", criticalOption = "CRITICAL_OPTION", criticalEnd = "CRITICAL_END"
    case breakStart = "BREAK_START", breakEnd = "BREAK_END", parOverStart = "PAR_OVER_START"
    case bidirectionalSolid = "BIDIRECTIONAL_SOLID", bidirectionalDotted = "BIDIRECTIONAL_DOTTED"
    case solidTop = "SOLID_TOP", solidBottom = "SOLID_BOTTOM", stickTop = "STICK_TOP", stickBottom = "STICK_BOTTOM"
    case solidArrowTopReverse = "SOLID_ARROW_TOP_REVERSE", solidArrowBottomReverse = "SOLID_ARROW_BOTTOM_REVERSE"
    case stickArrowTopReverse = "STICK_ARROW_TOP_REVERSE", stickArrowBottomReverse = "STICK_ARROW_BOTTOM_REVERSE"
    case solidTopDotted = "SOLID_TOP_DOTTED", solidBottomDotted = "SOLID_BOTTOM_DOTTED"
    case stickTopDotted = "STICK_TOP_DOTTED", stickBottomDotted = "STICK_BOTTOM_DOTTED"
    case solidArrowTopReverseDotted = "SOLID_ARROW_TOP_REVERSE_DOTTED", solidArrowBottomReverseDotted = "SOLID_ARROW_BOTTOM_REVERSE_DOTTED"
    case stickArrowTopReverseDotted = "STICK_ARROW_TOP_REVERSE_DOTTED", stickArrowBottomReverseDotted = "STICK_ARROW_BOTTOM_REVERSE_DOTTED"
    case centralConnection = "CENTRAL_CONNECTION", centralConnectionReverse = "CENTRAL_CONNECTION_REVERSE"
    case centralConnectionDual = "CENTRAL_CONNECTION_DUAL"

    /// True for a message between participants (a line Mermaid draws and numbers).
    public var isMessage: Bool { SequenceKinds.isMessage(self) }

    /// Mermaid's name, as `model.json` writes it.
    public var name: String { rawValue }
}

/// Where a note is: `left of`, `right of` or `over` its participants.
@_spi(Preview)
public enum SequenceNotePlacement: Hashable, Sendable {
    case leftOf
    case rightOf
    case over
}

/// A participant: `participant`, `actor`, a participant with metadata (`participant A@{ "type":
/// "database" }`), or one a message, note or link first names.
@_spi(Preview)
public struct SequenceParticipant: Hashable, Sendable, CustomStringConvertible {
    /// The id as written (Mermaid's actor key and name).
    public let id: String
    /// What is drawn: the alias (`participant A as Alice`), else the id.
    public let label: String
    /// Mermaid's type: `participant`, `actor`, `boundary`, `control`, `entity`, `database`, `collections`
    /// or `queue`; metadata can give any text, which is drawn as a participant box.
    public let type: String
    public let wrap: Bool
    /// The link menu, name and URL, in Mermaid's key order; only text values.
    public let links: [SequenceLink]
    /// The index in `SequenceModel.boxes` of the box it is in, or nil.
    public let box: Int?
    /// The index in `SequenceModel.events` of the message that creates it, or nil.
    public let createdAt: Int?
    /// The index in `SequenceModel.events` of the message that destroys it, or nil.
    public let destroyedAt: Int?
    public let range: SourceRange
    /// Every link value as Mermaid holds it (JSON values from `links`), for the oracle.
    package let linkValues: JsObject
    /// `properties A: {…}`, as Mermaid's JSON.parse gives it.
    package let properties: JsObject
    /// Mermaid's `prevActor` and `nextActor`, which its layout uses.
    package let prevActor: String?
    package let nextActor: String?

    package init(
        _ id: String, _ label: String, _ type: String, _ wrap: Bool, _ links: [SequenceLink], _ box: Int?, _ createdAt: Int?,
        _ destroyedAt: Int?, _ range: SourceRange, _ linkValues: JsObject, _ properties: JsObject, _ prevActor: String?,
        _ nextActor: String?
    ) {
        self.id = id
        self.label = label
        self.type = type
        self.wrap = wrap
        self.links = links
        self.box = box
        self.createdAt = createdAt
        self.destroyedAt = destroyedAt
        self.range = range
        self.linkValues = linkValues
        self.properties = properties
        self.prevActor = prevActor
        self.nextActor = nextActor
    }

    /// The scene element id: `participant:` + `id`.
    public var elementId: String { "participant:" + id }

    public var description: String { "SequenceParticipant(\(id), \(type))" }
}

/// One entry of a participant's link menu.
@_spi(Preview)
public struct SequenceLink: Hashable, Sendable {
    public let name: String
    public let url: String

    package init(_ name: String, _ url: String) {
        self.name = name
        self.url = url
    }
}

/// A `box`: participants grouped under a title and a fill.
@_spi(Preview)
public struct SequenceBox: Hashable, Sendable, CustomStringConvertible {
    /// The title, or nil.
    public let name: String?
    /// The fill as written (a CSS colour), or `transparent`.
    public let fill: String
    public let wrap: Bool
    /// The ids of the participants declared inside, in order (Mermaid lists one again when declared twice).
    public let participants: [String]
    public let range: SourceRange

    package init(_ name: String?, _ fill: String, _ wrap: Bool, _ participants: [String], _ range: SourceRange) {
        self.name = name
        self.fill = fill
        self.wrap = wrap
        self.participants = participants
        self.range = range
    }

    public var description: String { "SequenceBox(\(name ?? "nil"), \(fill), \(participants))" }
}

/// One entry of Mermaid's message list, in source order. See SequenceModel.kt for each field.
@_spi(Preview)
public struct SequenceEvent: Hashable, Sendable, CustomStringConvertible {
    public let index: Int
    public let kind: SequenceEventKind
    public let from: String?
    public let to: String?
    public let text: String?
    public let wrap: Bool
    public let activate: Bool
    public let placement: SequenceNotePlacement?
    public let centralConnection: SequenceEventKind?
    public let autonumberStart: Double?
    public let autonumberStep: Double?
    public let autonumberVisible: Bool
    public let range: SourceRange
    /// Lenient mode closed a block the source left open, at the end of the input; strict mode never does.
    package let implicit: Bool

    package init(
        _ index: Int, _ kind: SequenceEventKind, _ from: String?, _ to: String?, _ text: String?, _ wrap: Bool, _ activate: Bool,
        _ placement: SequenceNotePlacement?, _ centralConnection: SequenceEventKind?, _ autonumberStart: Double?,
        _ autonumberStep: Double?, _ autonumberVisible: Bool, _ range: SourceRange, implicit: Bool = false
    ) {
        self.index = index
        self.kind = kind
        self.from = from
        self.to = to
        self.text = text
        self.wrap = wrap
        self.activate = activate
        self.placement = placement
        self.centralConnection = centralConnection
        self.autonumberStart = autonumberStart
        self.autonumberStep = autonumberStep
        self.autonumberVisible = autonumberVisible
        self.range = range
        self.implicit = implicit
    }

    /// The scene element id for a message (`message:<index>`), a note (`note:<index>`), a block start
    /// or a block's `else`, `and` or `option` (`block:<index>`); nil otherwise.
    public var elementId: String? {
        if kind.isMessage { return "message:\(index)" }
        if kind == .note { return "note:\(index)" }
        if SequenceKinds.isBlockStart(kind) || SequenceKinds.isDivider(kind) { return "block:\(index)" }
        return nil
    }

    public var description: String { "SequenceEvent(\(index), \(kind.rawValue), \(from ?? "nil"), \(to ?? "nil"), \(text ?? "nil"))" }
}

/// A sequence diagram: participants and actors, boxes, and the events in source order (messages, notes,
/// `loop`, `alt`/`else`, `opt`, `par`/`and`, `critical`/`option`, `break` and `rect` blocks,
/// activations and `autonumber`), with the diagram's `title`, `accTitle` and `accDescr`.
@_spi(Preview)
public struct SequenceModel: Hashable, Sendable, CustomStringConvertible {
    public let participants: [SequenceParticipant]
    public let boxes: [SequenceBox]
    public let events: [SequenceEvent]
    /// The `title` statement, drawn above the diagram.
    public let title: String?
    public let accTitle: String?
    public let accDescr: String?
    /// The frontmatter `title`, for accessibility only.
    public let frontmatterTitle: String?
    package let config: SequenceConfig
    /// The source's `themeVariables`, for the scene's palettes and the views.
    package let sourceTheme: [ThemeOverride]

    package init(
        _ participants: [SequenceParticipant], _ boxes: [SequenceBox], _ events: [SequenceEvent], _ title: String?, _ accTitle: String?,
        _ accDescr: String?, _ frontmatterTitle: String?, _ config: SequenceConfig, _ sourceTheme: [ThemeOverride] = []
    ) {
        self.participants = participants
        self.boxes = boxes
        self.events = events
        self.title = title
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.frontmatterTitle = frontmatterTitle
        self.config = config
        self.sourceTheme = sourceTheme
    }

    /// The direction the diagram is drawn in: none.
    public var direction: FlowDirection? { nil }

    /// True when there is nothing to draw yet.
    public var isEmpty: Bool { participants.isEmpty && events.isEmpty }

    /// The participant with `id`, or nil (compared by UTF-16 units, as Kotlin and JavaScript do).
    public func participant(_ id: String) -> SequenceParticipant? {
        for p in participants where p.id.utf16.elementsEqual(id.utf16) { return p }
        return nil
    }

    public var description: String { "SequenceModel(\(participants.count) participants, \(events.count) events)" }
}

/// Which kinds are what, as Mermaid's renderer lists them.
enum SequenceKinds {
    static func isMessage(_ k: SequenceEventKind) -> Bool {
        switch k {
        case .solidOpen, .dottedOpen, .solid, .solidTop, .solidBottom, .stickTop, .stickBottom, .solidTopDotted, .solidBottomDotted,
             .stickTopDotted, .stickBottomDotted, .solidArrowTopReverse, .solidArrowBottomReverse, .stickArrowTopReverse,
             .stickArrowBottomReverse, .solidArrowTopReverseDotted, .solidArrowBottomReverseDotted, .stickArrowTopReverseDotted,
             .stickArrowBottomReverseDotted, .dotted, .solidCross, .dottedCross, .solidPoint, .dottedPoint, .bidirectionalSolid,
             .bidirectionalDotted:
            return true
        default:
            return false
        }
    }

    static func isBlockStart(_ k: SequenceEventKind) -> Bool {
        switch k {
        case .loopStart, .altStart, .optStart, .parStart, .parOverStart, .criticalStart, .breakStart, .rectStart: return true
        default: return false
        }
    }

    static func isBlockEnd(_ k: SequenceEventKind) -> Bool {
        switch k {
        case .loopEnd, .altEnd, .optEnd, .parEnd, .criticalEnd, .breakEnd, .rectEnd: return true
        default: return false
        }
    }

    static func isDivider(_ k: SequenceEventKind) -> Bool { k == .altElse || k == .parAnd || k == .criticalOption }

    /// A dashed line (Mermaid's `messageLine1`, `stroke-dasharray: 3, 3`).
    static func isDotted(_ k: SequenceEventKind) -> Bool {
        switch k {
        case .dotted, .dottedCross, .dottedPoint, .dottedOpen, .bidirectionalDotted, .solidTopDotted, .solidBottomDotted, .stickTopDotted,
             .stickBottomDotted, .solidArrowTopReverseDotted, .solidArrowBottomReverseDotted, .stickArrowTopReverseDotted,
             .stickArrowBottomReverseDotted:
            return true
        default:
            return false
        }
    }

    /// The half-arrow kinds whose head is at the sender (Mermaid's `isReverseArrowType`).
    static func isReverse(_ k: SequenceEventKind) -> Bool {
        switch k {
        case .solidArrowTopReverse, .solidArrowTopReverseDotted, .solidArrowBottomReverse, .solidArrowBottomReverseDotted,
             .stickArrowTopReverse, .stickArrowTopReverseDotted, .stickArrowBottomReverse, .stickArrowBottomReverseDotted:
            return true
        default:
            return false
        }
    }

    static func isBidirectional(_ k: SequenceEventKind) -> Bool { k == .bidirectionalSolid || k == .bidirectionalDotted }

    /// Mermaid's LINETYPE number for `k`.
    static func number(_ k: SequenceEventKind) -> Int {
        switch k {
        case .solid: return 0
        case .dotted: return 1
        case .note: return 2
        case .solidCross: return 3
        case .dottedCross: return 4
        case .solidOpen: return 5
        case .dottedOpen: return 6
        case .loopStart: return 10
        case .loopEnd: return 11
        case .altStart: return 12
        case .altElse: return 13
        case .altEnd: return 14
        case .optStart: return 15
        case .optEnd: return 16
        case .activeStart: return 17
        case .activeEnd: return 18
        case .parStart: return 19
        case .parAnd: return 20
        case .parEnd: return 21
        case .rectStart: return 22
        case .rectEnd: return 23
        case .solidPoint: return 24
        case .dottedPoint: return 25
        case .autonumber: return 26
        case .criticalStart: return 27
        case .criticalOption: return 28
        case .criticalEnd: return 29
        case .breakStart: return 30
        case .breakEnd: return 31
        case .parOverStart: return 32
        case .bidirectionalSolid: return 33
        case .bidirectionalDotted: return 34
        case .solidTop: return 41
        case .solidBottom: return 42
        case .stickTop: return 43
        case .stickBottom: return 44
        case .solidArrowTopReverse: return 45
        case .solidArrowBottomReverse: return 46
        case .stickArrowTopReverse: return 47
        case .stickArrowBottomReverse: return 48
        case .solidTopDotted: return 51
        case .solidBottomDotted: return 52
        case .stickTopDotted: return 53
        case .stickBottomDotted: return 54
        case .solidArrowTopReverseDotted: return 55
        case .solidArrowBottomReverseDotted: return 56
        case .stickArrowTopReverseDotted: return 57
        case .stickArrowBottomReverseDotted: return 58
        case .centralConnection: return 59
        case .centralConnectionReverse: return 60
        case .centralConnectionDual: return 61
        }
    }
}

/// A JavaScript value as `JSON.parse` gives it (`links` and `properties` statements). Strings are UTF-16
/// code units, as in JavaScript.
package indirect enum JsValue: Hashable, Sendable {
    case null
    case bool(Bool)
    case num(Double)
    case str([UInt16])
    case arr([JsValue])
    case obj(JsObject)
}

/// A JavaScript object's own properties, in JavaScript's order: the array-index keys in numeric order,
/// then the other keys in the order they were first set. The two runs are kept apart, with a table
/// from each other key to its place, so setting a new key at the end of its run (the next index, as
/// `for…in` over an array or a string gives, or any new other key) is O(1), as in V8.
package struct JsObject: Hashable, Sendable {
    private var indexNumbers: [Int64] = []
    private var indexNames: [[UInt16]] = []
    private var indexValues: [JsValue] = []
    private var otherNames: [[UInt16]] = []
    private var otherValues: [JsValue] = []
    private var otherSlots: [[UInt16]: Int] = [:]

    package init() {}

    package var count: Int { indexNames.count + otherNames.count }

    /// The `i`th key in JavaScript's order.
    package func key(_ i: Int) -> [UInt16] {
        i < indexNames.count ? indexNames[i] : otherNames[i - indexNames.count]
    }

    /// The `i`th value in JavaScript's order.
    package func value(_ i: Int) -> JsValue {
        i < indexValues.count ? indexValues[i] : otherValues[i - indexValues.count]
    }

    package func get(_ key: [UInt16]) -> JsValue? {
        let index = JsObject.arrayIndex(key)
        if index >= 0 {
            let at = indexSlot(index)
            return at < indexNumbers.count && indexNumbers[at] == index ? indexValues[at] : nil
        }
        guard let slot = otherSlots[key] else { return nil }
        return otherValues[slot]
    }

    /// `object[key] = value`: an existing key keeps its place; a new array index goes in numeric order.
    package mutating func set(_ key: [UInt16], _ value: JsValue) {
        let index = JsObject.arrayIndex(key)
        if index >= 0 {
            let n = indexNumbers.count
            if n == 0 || indexNumbers[n - 1] < index {
                indexNumbers.append(index)
                indexNames.append(key)
                indexValues.append(value)
                return
            }
            let at = indexSlot(index)
            if indexNumbers[at] == index {
                indexValues[at] = value
                return
            }
            indexNumbers.insert(index, at: at)
            indexNames.insert(key, at: at)
            indexValues.insert(value, at: at)
            return
        }
        if let slot = otherSlots[key] {
            otherValues[slot] = value
            return
        }
        otherSlots[key] = otherNames.count
        otherNames.append(key)
        otherValues.append(value)
    }

    /// The first place in the index run whose number is at least `index` (the run's size if none is).
    private func indexSlot(_ index: Int64) -> Int {
        var lo = 0
        var hi = indexNumbers.count
        while lo < hi {
            let mid = (lo + hi) / 2
            if indexNumbers[mid] < index { lo = mid + 1 } else { hi = mid }
        }
        return lo
    }

    package static func == (a: JsObject, b: JsObject) -> Bool {
        a.indexNames == b.indexNames && a.otherNames == b.otherNames && a.indexValues == b.indexValues && a.otherValues == b.otherValues
    }

    package func hash(into hasher: inout Hasher) {
        hasher.combine(indexNames)
        hasher.combine(otherNames)
    }

    /// `key` as an array index (a canonical decimal below 2^32 - 1), or -1.
    static func arrayIndex(_ key: [UInt16]) -> Int64 {
        if key.isEmpty || key.count > 10 { return -1 }
        if key.count > 1 && key[0] == ch("0") { return -1 }
        var v: Int64 = 0
        for c in key {
            if c < ch("0") || c > ch("9") { return -1 }
            v = v * 10 + Int64(c - ch("0"))
        }
        return v < 4_294_967_295 ? v : -1
    }
}
