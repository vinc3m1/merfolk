// The C4 diagram model: preview tier. Port changes line by line to C4Model.kt.
//
// The fields are what Mermaid 12.2.0's C4 database (diagrams/c4/c4Db.ts) holds after a parse: every
// element, boundary and relationship as the JavaScript object it builds, key by key, because a
// `$key="value"` argument can set any key on it (`$sprite`, `$tags`, `$link`, a colour, `$alias`, a
// key nothing reads), and a positional argument keeps the shape it was written in (a `$key` where a
// text belongs is stored whole). Texts are as written, with Mermaid's entity placeholders turned back
// into the source's `#name;` (as the oracle's projection does).

/// The shape of a `C4Value`, as JavaScript holds it.
@_spi(Preview)
public enum C4ValueForm: Hashable, Sendable {
    /// A string: an alias, a colour, `$sprite`, a relationship's `type`.
    case string
    /// `{text: string}`: a label, description, technology or boundary type.
    case text
    /// `{key: value}`: a `$key="value"` argument stored whole where a positional one belongs.
    case object
    /// `{text: {key: value}}`: such an argument where a text belongs (`Person(a, $label="L")`).
    case textObject
    /// A number: a relationship's offset after `parseInt` (NaN when it reads none).
    case number
    /// A boolean: the root `wrap` setting, which every element and relationship records.
    case boolean
}

/// One value of a C4 element, boundary or relationship: `form`, the string `text` (the value of a
/// string, a text, an object's or a text object's inner value; `true` or `false` for a boolean), `key`
/// (an object's key, else empty) and `number` (for a number). Two objects are the same JavaScript value
/// only when they are the same argument (`serial`): the database finds an element by `===`.
@_spi(Preview)
public struct C4Value: Hashable, Sendable, CustomStringConvertible {
    public let form: C4ValueForm
    public let text: String
    public let key: String
    public let number: Double
    let serial: Int

    package init(_ form: C4ValueForm, _ text: String, _ key: String = "", _ number: Double = 0.0, _ serial: Int = 0) {
        self.form = form
        self.text = text
        self.key = key
        self.number = number
        self.serial = serial
    }

    /// The string of a `.string`, or nil.
    public var string: String? { form == .string ? text : nil }

    /// The text of a `.text` (`{text}` with a string inside), or nil.
    public var plainText: String? { form == .text ? text : nil }

    /// JavaScript's `===`: strings by content (UTF-16 units), numbers by value (NaN is never equal), objects by identity.
    func same(_ other: C4Value?) -> Bool {
        guard let other, other.form == form else { return false }
        switch form {
        case .string, .boolean: return text.utf16.elementsEqual(other.text.utf16)
        case .number: return number == other.number
        default: return serial == other.serial
        }
    }

    // The number by its bits, so NaN equals itself, as in Kotlin.
    public static func == (a: C4Value, b: C4Value) -> Bool {
        a.form == b.form && a.text == b.text && a.key == b.key && a.number.bitPattern == b.number.bitPattern && a.serial == b.serial
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(form)
        hasher.combine(text)
        hasher.combine(key)
        hasher.combine(number.bitPattern)
        hasher.combine(serial)
    }

    public var description: String {
        switch form {
        case .string: return "\"\(text)\""
        case .text: return "{text: \"\(text)\"}"
        case .object: return "{\(key): \"\(text)\"}"
        case .textObject: return "{text: {\(key): \"\(text)\"}}"
        case .number: return JsNumber.string(number)
        case .boolean: return text
        }
    }

    static func str(_ s: String) -> C4Value { C4Value(.string, s) }

    static func text(_ s: String) -> C4Value { C4Value(.text, s) }

    static func number(_ d: Double) -> C4Value { C4Value(.number, "", "", d) }

    static func bool(_ b: Bool) -> C4Value { C4Value(.boolean, b ? "true" : "false") }
}

/// One key of a C4 element, boundary or relationship and its `value`.
@_spi(Preview)
public struct C4Field: Hashable, Sendable, CustomStringConvertible {
    public let name: String
    public let value: C4Value

    package init(_ name: String, _ value: C4Value) {
        self.name = name
        self.value = value
    }

    public var description: String { "\(name)=\(value)" }
}

/// What a C4 element, boundary and relationship share: their `fields` in the order the database first
/// set them, and readers for the ones the renderer uses.
@_spi(Preview)
public protocol C4Record {
    var fields: [C4Field] { get }
}

@_spi(Preview)
extension C4Record {
    /// The value of `name`, or nil when the database never set it.
    public func field(_ name: String) -> C4Value? {
        for f in fields where f.name.utf16.elementsEqual(name.utf16) { return f.value }
        return nil
    }

    /// `name` as a string (`.string`), or nil.
    public func string(_ name: String) -> String? { field(name)?.string }

    /// `name` as a text (`{text}` with a string), or nil.
    public func text(_ name: String) -> String? { field(name)?.plainText }

    /// `alias` when it is a string (an alias written as `$key="value"` is an object), else nil.
    public var alias: String? { string("alias") }

    /// The label's text: `label.text` when it is a string, else empty.
    public var label: String { text("label") ?? "" }

    /// The description's text, or nil when there is none (or it is not a string).
    public var descr: String? { text("descr") }
}

/// A person, system, container or component (`kind`, Mermaid's `typeC4Shape`: `person`,
/// `external_system_db`, `container_queue`, …), with its `elementId` (`element:` + its alias, or
/// `element:#` + its index for an alias that is not a string) and the `range` of the statement that
/// declared it first.
@_spi(Preview)
public struct C4Element: C4Record, Hashable, Sendable, CustomStringConvertible {
    public let elementId: String
    public let fields: [C4Field]
    public let range: SourceRange

    package init(_ elementId: String, _ fields: [C4Field], _ range: SourceRange) {
        self.elementId = elementId
        self.fields = fields
        self.range = range
    }

    /// Mermaid's `typeC4Shape.text`, or empty.
    public var kind: String { text("typeC4Shape") ?? "" }

    /// `techn.text` (containers and components), or nil.
    public var techn: String? { text("techn") }

    public var description: String { "C4Element(\(elementId), \(fields))" }
}

/// A boundary or deployment node (`elementId` `boundary:` + its alias, or `boundary:#` + its index), or
/// the unnamed `global` boundary the database starts with (index 0, `elementId` `boundary:global`,
/// never drawn), with the `range` of the statement that opened it first.
@_spi(Preview)
public struct C4Boundary: C4Record, Hashable, Sendable, CustomStringConvertible {
    public let elementId: String
    public let fields: [C4Field]
    public let range: SourceRange

    package init(_ elementId: String, _ fields: [C4Field], _ range: SourceRange) {
        self.elementId = elementId
        self.fields = fields
        self.range = range
    }

    /// `type.text` (`system`, `ENTERPRISE`, `node`, …), or nil.
    public var type: String? { text("type") }

    /// A deployment node's `nodeType` (`node`, `nodeL` or `nodeR`), or nil for a boundary.
    public var nodeType: String? { string("nodeType") }

    public var description: String { "C4Boundary(\(elementId), \(fields))" }
}

/// A relationship (`Rel`, `BiRel`, `Rel_U`, …), `elementId` `rel:` + its index, from the statement at `range`.
@_spi(Preview)
public struct C4Rel: C4Record, Hashable, Sendable, CustomStringConvertible {
    public let elementId: String
    public let fields: [C4Field]
    public let range: SourceRange

    package init(_ elementId: String, _ fields: [C4Field], _ range: SourceRange) {
        self.elementId = elementId
        self.fields = fields
        self.range = range
    }

    /// Mermaid's `type`: `rel`, `birel`, `rel_u`, `rel_d`, `rel_l`, `rel_r` or `rel_b`, or nil when a `$type` replaced it.
    public var type: String? { string("type") }

    /// `techn.text`, or nil.
    public var techn: String? { text("techn") }

    public var description: String { "C4Rel(\(elementId), \(fields))" }
}

/// The `c4:` settings merfolk draws with, Mermaid 12.2.0's defaults unless the source's configuration
/// sets them: the margins around the diagram (`diagramMarginX`, `diagramMarginY`), between elements
/// (`shapeMargin`) and inside them (`shapePadding`), an element's `width` and `height`, the extra indent
/// of a wrapped row (`nextLinePaddingX`), and `wrap` (an element's text wraps at its width). The
/// `<type>_bg_color` and `<type>_border_color` keys set are in `colors`.
@_spi(Preview)
public struct C4Settings: Hashable, Sendable, CustomStringConvertible {
    public let diagramMarginX: Double
    public let diagramMarginY: Double
    public let shapeMargin: Double
    public let shapePadding: Double
    public let width: Double
    public let height: Double
    public let nextLinePaddingX: Double
    public let wrap: Bool
    /// The per-type colours the configuration sets: empty, or one slot per `elementTypes` entry and
    /// key (`2 × type + 0` for `_bg_color`, `+ 1` for `_border_color`), nil where it is not set.
    package let colors: [Rgba?]

    package init(
        diagramMarginX: Double = 50.0, diagramMarginY: Double = 10.0, shapeMargin: Double = 50.0, shapePadding: Double = 20.0,
        width: Double = 216.0, height: Double = 60.0, nextLinePaddingX: Double = 0.0, wrap: Bool = true, colors: [Rgba?] = []
    ) {
        self.diagramMarginX = diagramMarginX
        self.diagramMarginY = diagramMarginY
        self.shapeMargin = shapeMargin
        self.shapePadding = shapePadding
        self.width = width
        self.height = height
        self.nextLinePaddingX = nextLinePaddingX
        self.wrap = wrap
        self.colors = colors
    }

    public var description: String { "C4Settings(width=\(width), height=\(height), wrap=\(wrap))" }

    /// The configured `<kind>_bg_color` (`border` false) or `<kind>_border_color`, else nil.
    package func color(_ kind: String, _ border: Bool) -> Rgba? {
        if colors.isEmpty { return nil }
        let units = Array(kind.utf16)
        guard let k = C4Settings.elementTypes.firstIndex(where: { Array($0.utf16) == units }) else { return nil }
        let slot = 2 * k + (border ? 1 : 0)
        return slot < colors.count ? colors[slot] : nil
    }

    static let standard = C4Settings()

    /// Mermaid's C4_ELEMENT_TYPES (c4ShapeAdapter.ts), in its order: each type, then its `external_` one.
    package static let elementTypes: [String] = [
        "person", "external_person", "system", "external_system", "system_db", "external_system_db",
        "system_queue", "external_system_queue", "container", "external_container", "container_db",
        "external_container_db", "container_queue", "external_container_queue", "component",
        "external_component", "component_db", "external_component_db", "component_queue",
        "external_component_queue",
    ]

    /// The `colors` slot of config key `key` (`<type>_bg_color` or `<type>_border_color`), else -1.
    static func colorSlot(_ key: String) -> Int {
        let units = Array(key.utf16)
        let borderSuffix = Array("_border_color".utf16)
        let bgSuffix = Array("_bg_color".utf16)
        let border = units.count >= borderSuffix.count && Array(units[(units.count - borderSuffix.count)...]) == borderSuffix
        let type: [UInt16]
        if border {
            type = Array(units[0..<(units.count - borderSuffix.count)])
        } else if units.count >= bgSuffix.count && Array(units[(units.count - bgSuffix.count)...]) == bgSuffix {
            type = Array(units[0..<(units.count - bgSuffix.count)])
        } else {
            return -1
        }
        guard let k = elementTypes.firstIndex(where: { Array($0.utf16) == type }) else { return -1 }
        return 2 * k + (border ? 1 : 0)
    }
}

/// A C4 diagram (`C4Context`, `C4Container`, `C4Component`, `C4Dynamic` or `C4Deployment`, its
/// `c4Type`): the `elements`, the `boundaries` (the `global` one first), the `rels`, the title
/// (`title`: Mermaid's C4 title, which both `title` and `accTitle` set), `accDescr`, how many elements
/// and boundaries a row holds (`shapeInRow`, `boundaryInRow`, after `UpdateLayoutConfig`), the
/// `settings`, the frontmatter `title` (not drawn: Mermaid's C4 renderer draws only its own) and the
/// source's `themeVariables`.
@_spi(Preview)
public struct C4Model: Hashable, Sendable, CustomStringConvertible {
    public let c4Type: String
    public let elements: [C4Element]
    public let boundaries: [C4Boundary]
    public let rels: [C4Rel]
    public let title: String?
    public let accDescr: String?
    public let shapeInRow: Double
    public let boundaryInRow: Double
    public let settings: C4Settings
    public let frontmatterTitle: String?
    public let themeVariables: [ThemeVariable]

    package init(
        _ c4Type: String, _ elements: [C4Element], _ boundaries: [C4Boundary], _ rels: [C4Rel], title: String? = nil,
        accDescr: String? = nil, shapeInRow: Double = 4.0, boundaryInRow: Double = 2.0, settings: C4Settings = C4Settings.standard,
        frontmatterTitle: String? = nil, themeVariables: [ThemeVariable] = []
    ) {
        self.c4Type = c4Type
        self.elements = elements
        self.boundaries = boundaries
        self.rels = rels
        self.title = title
        self.accDescr = accDescr
        self.shapeInRow = shapeInRow
        self.boundaryInRow = boundaryInRow
        self.settings = settings
        self.frontmatterTitle = frontmatterTitle
        self.themeVariables = themeVariables
    }

    /// C4 diagrams have no direction.
    public var direction: FlowDirection? { nil }

    /// True when there is nothing to draw yet.
    public var isEmpty: Bool { elements.isEmpty && boundaries.count <= 1 && rels.isEmpty && (title ?? "").isEmpty }

    // The row counts by their bits, as in Kotlin.
    public static func == (a: C4Model, b: C4Model) -> Bool {
        a.c4Type == b.c4Type && a.elements == b.elements && a.boundaries == b.boundaries && a.rels == b.rels && a.title == b.title
            && a.accDescr == b.accDescr && a.shapeInRow.bitPattern == b.shapeInRow.bitPattern
            && a.boundaryInRow.bitPattern == b.boundaryInRow.bitPattern && a.settings == b.settings
            && a.frontmatterTitle == b.frontmatterTitle && a.themeVariables == b.themeVariables
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(c4Type)
        hasher.combine(elements)
        hasher.combine(boundaries)
        hasher.combine(rels)
        hasher.combine(title)
        hasher.combine(accDescr)
        hasher.combine(shapeInRow.bitPattern)
        hasher.combine(boundaryInRow.bitPattern)
        hasher.combine(settings)
        hasher.combine(frontmatterTitle)
        hasher.combine(themeVariables)
    }

    public var description: String { "C4Model(\(c4Type), elements=\(elements), boundaries=\(boundaries), rels=\(rels))" }
}
