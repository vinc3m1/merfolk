// The requirement diagram model: preview tier. Port changes line by line to RequirementModel.kt.
//
// The model keeps what Mermaid 12.2.0's RequirementDB holds after a parse (diagrams/requirement/
// requirementDb.ts): the requirements and the elements, each by name in the order first declared (a
// name declared again keeps its first fields), with the classes and styles the database gave them;
// the relationships in source order; the classDefs; the direction and the accessibility texts. Element
// ids come from the source (names, the relationship's place), which a line appended later never changes.

/// A requirement (`requirement`, `functionalRequirement`, … `designConstraint`).
///
/// `name` is its name as written (a quoted name without its quotes); `elementId` the scene element's
/// id, `requirement:` + `name`; `type` Mermaid's name for the kind (`Requirement`, `Functional
/// Requirement`, `Interface Requirement`, `Performance Requirement`, `Physical Requirement` or `Design
/// Constraint`); `requirementId`, `text`, `risk` (`Low`, `Medium`, `High`) and `verifyMethod`
/// (`Analysis`, `Demonstration`, `Inspection`, `Test`) its fields, `""` for none (Mermaid draws `text`
/// as Markdown); `classes` its classes, `default` first, as Mermaid's database lists them; `styles` its
/// style declarations (`fill:#f9f`), from `style` and from its classes, in the order the database added them.
@_spi(Preview)
public struct Requirement: Hashable, Sendable, CustomStringConvertible {
    public let name: String
    public let elementId: String
    public let type: String
    public let requirementId: String
    public let text: String
    public let risk: String
    public let verifyMethod: String
    public let classes: [String]
    public let styles: [String]
    public let range: SourceRange

    package init(
        _ name: String, _ elementId: String, _ type: String, _ requirementId: String, _ text: String, _ risk: String, _ verifyMethod: String,
        _ classes: [String], _ styles: [String], _ range: SourceRange
    ) {
        self.name = name
        self.elementId = elementId
        self.type = type
        self.requirementId = requirementId
        self.text = text
        self.risk = risk
        self.verifyMethod = verifyMethod
        self.classes = classes
        self.styles = styles
        self.range = range
    }

    public var description: String { "Requirement(\(elementId), \(type))" }
}

/// An element (`element`): `name`, `type` and `docRef` (`""` for none), its `classes` and `styles` as
/// for a `Requirement`. `elementId` is `element:` + `name`.
@_spi(Preview)
public struct RequirementElement: Hashable, Sendable, CustomStringConvertible {
    public let name: String
    public let elementId: String
    public let type: String
    public let docRef: String
    public let classes: [String]
    public let styles: [String]
    public let range: SourceRange

    package init(
        _ name: String, _ elementId: String, _ type: String, _ docRef: String, _ classes: [String], _ styles: [String], _ range: SourceRange
    ) {
        self.name = name
        self.elementId = elementId
        self.type = type
        self.docRef = docRef
        self.classes = classes
        self.styles = styles
        self.range = range
    }

    public var description: String { "RequirementElement(\(elementId))" }
}

/// A relationship from `source` to `target` (names, as written; `a <- copies - b` is from `b` to `a`):
/// `type` is `contains`, `copies`, `derives`, `satisfies`, `verifies`, `refines` or `traces`.
/// `elementId` is `relationship:` + its place among the relationships (0 first).
@_spi(Preview)
public struct RequirementRelationship: Hashable, Sendable, CustomStringConvertible {
    public let type: String
    public let source: String
    public let target: String
    public let elementId: String
    public let range: SourceRange

    package init(_ type: String, _ source: String, _ target: String, _ elementId: String, _ range: SourceRange) {
        self.type = type
        self.source = source
        self.target = target
        self.elementId = elementId
        self.range = range
    }

    public var description: String { "RequirementRelationship(\(source) -\(type)-> \(target))" }
}

/// A `classDef`: its `id`, `styles`, and the `textStyles` Mermaid's database keeps (those with `color`, `fill` as `bgFill`).
@_spi(Preview)
public struct RequirementClassDef: Hashable, Sendable, CustomStringConvertible {
    public let id: String
    public let styles: [String]
    public let textStyles: [String]

    package init(_ id: String, _ styles: [String], _ textStyles: [String]) {
        self.id = id
        self.styles = styles
        self.textStyles = textStyles
    }

    public var description: String { "RequirementClassDef(\(id))" }
}

/// A requirement diagram (`requirementDiagram`): `requirements` and `elements` in the order first
/// declared, `relationships` in source order, `classDefs` in first-definition order, the `direction`
/// (`TB` unless a `direction` statement says otherwise), `accTitle`, `accDescr`, the frontmatter `title`
/// and the source's `themeVariables`.
@_spi(Preview)
public struct RequirementModel: Hashable, Sendable, CustomStringConvertible {
    public let direction: FlowDirection
    public let requirements: [Requirement]
    public let elements: [RequirementElement]
    public let relationships: [RequirementRelationship]
    public let classDefs: [RequirementClassDef]
    public let accTitle: String?
    public let accDescr: String?
    public let title: String?
    public let themeVariables: [ThemeVariable]

    package init(
        _ direction: FlowDirection, _ requirements: [Requirement], _ elements: [RequirementElement],
        _ relationships: [RequirementRelationship], classDefs: [RequirementClassDef] = [], accTitle: String? = nil, accDescr: String? = nil,
        title: String? = nil, themeVariables: [ThemeVariable] = []
    ) {
        self.direction = direction
        self.requirements = requirements
        self.elements = elements
        self.relationships = relationships
        self.classDefs = classDefs
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.title = title
        self.themeVariables = themeVariables
    }

    public var isEmpty: Bool { requirements.isEmpty && elements.isEmpty }

    public var description: String {
        "RequirementModel(\(direction), requirements=\(requirements), elements=\(elements), relationships=\(relationships))"
    }
}
