// The class diagram model: preview tier (the struct itself; its parts are package access until their
// API settles). Port changes line by line to ClassModel.kt.
//
// The fields follow Mermaid 12.2.0's ClassDB (diagrams/class/classDb.ts and classTypes.ts, MIT,
// Copyright (c) 2014 - 2022 Knut Sveidqvist), in its order, as `model.json` writes them.

/// A relation end's marker, Mermaid's `relationType` (or none).
package enum ClassRelationType: Hashable, Sendable {
    case aggregation
    case extension_
    case composition
    case dependency
    case lollipop
    case none

    package var mermaidName: String {
        switch self {
        case .aggregation: "AGGREGATION"
        case .extension_: "EXTENSION"
        case .composition: "COMPOSITION"
        case .dependency: "DEPENDENCY"
        case .lollipop: "LOLLIPOP"
        case .none: "none"
        }
    }
}

/// A class member, as Mermaid's `ClassMember` parses it: `id` (the name, or for an attribute its
/// whole text without visibility and classifier), `isMethod`, `visibility` (`+`, `-`, `#`, `~` or
/// empty), `classifier` (`$` static, `*` abstract, or empty), and for a method its `parameters` and
/// `returnType` (nil for an attribute).
package struct ClassMemberModel: Hashable, Sendable {
    package let id: String
    package let isMethod: Bool
    package let visibility: String
    package let classifier: String
    package let parameters: String?
    package let returnType: String?

    package init(_ id: String, _ isMethod: Bool, _ visibility: String, _ classifier: String, _ parameters: String?, _ returnType: String?) {
        self.id = id
        self.isMethod = isMethod
        self.visibility = visibility
        self.classifier = classifier
        self.parameters = parameters
        self.returnType = returnType
    }

    /// This member with Mermaid's entity placeholders turned back (`ClassEntityText.decode`).
    package func decoded() -> ClassMemberModel {
        ClassMemberModel(
            ClassEntityText.decode(id), isMethod, visibility, classifier, parameters.map { ClassEntityText.decode($0) },
            returnType.map { ClassEntityText.decode($0) }
        )
    }

    /// Mermaid's `getDisplayDetails().displayText`: what the box shows.
    package var displayText: String {
        var text = visibility + ClassText.parseGenericTypes(id)
        if isMethod {
            text += "(" + ClassText.parseGenericTypes(MermaidLexing.jsTrim(parameters ?? "")) + ")"
            let r = returnType ?? ""
            if !r.isEmpty { text += " : " + ClassText.parseGenericTypes(r) }
        }
        return MermaidLexing.jsTrim(text)
    }

    /// Mermaid's `text` field: the display text with `\` before the visibility and `<`, `>` escaped.
    package var mermaidText: String {
        var t = (visibility.isEmpty ? "" : "\\" + visibility) + ClassText.parseGenericTypes(id)
        if isMethod {
            let r = returnType ?? ""
            t += "(" + ClassText.parseGenericTypes(parameters ?? "") + ")" + (r.isEmpty ? "" : " : " + ClassText.parseGenericTypes(r))
        }
        t = t.replacingAll("<", "&lt;").replacingAll(">", "&gt;")
        let units = Array(t.utf16)
        if MermaidSource.startsWith(units, "\\&lt;", 0) { t = "~" + utf16String(units[5...]) }
        return t
    }
}

extension String {
    /// Every `target` replaced with `with`, by UTF-16 units (Kotlin's `replace`).
    func replacingAll(_ target: String, _ with: String) -> String {
        let s = Array(self.utf16)
        let t = Array(target.utf16)
        if t.isEmpty { return self }
        var out: [UInt16] = []
        out.reserveCapacity(s.count)
        var i = 0
        while i < s.count {
            if i + t.count <= s.count && Array(s[i..<(i + t.count)]) == t {
                out.append(contentsOf: with.utf16)
                i += t.count
            } else {
                out.append(s[i])
                i += 1
            }
        }
        return utf16String(out)
    }
}

/// A class: Mermaid's `ClassNode`. `id` without its generic, `type` the generic (`Shape~T~` gives
/// `T`, empty for none), `label`, `cssClasses` as Mermaid keeps them, `parent` the namespace, `link`,
/// `linkTarget`, `haveCallback`, `tooltip`; `callback` and `callbackArgs` for `click … call` and
/// `callback`. `elementId` is `class:` + `id`; `range` the first mention.
package struct ClassNodeModel: Hashable, Sendable {
    package let id: String
    package let elementId: String
    package let type: String
    package let label: String
    package let cssClasses: String
    package let members: [ClassMemberModel]
    package let methods: [ClassMemberModel]
    package let annotations: [String]
    package let styles: [String]
    package let parent: String?
    package let link: String?
    package let linkTarget: String?
    package let haveCallback: Bool
    package let tooltip: String?
    package let callback: String?
    package let callbackArgs: [String]
    package let range: SourceRange
    /// Whether a `class A["label"]` set the label (Mermaid's setClassLabel writes `text` without escapes).
    package let labelSet: Bool

    /// Mermaid's `text`: the label, then the generic in `&lt;` and `&gt;` (`<` and `>` after `class A["l"]`).
    package var text: String {
        labelSet ? label + (type.isEmpty ? "" : "<\(type)>") : label + (type.isEmpty ? "" : "&lt;\(type)&gt;")
    }
}

/// A relation: Mermaid's `ClassRelation`. See ClassModel.kt for the fields.
package struct ClassRelationModel: Hashable, Sendable {
    package let id1: String
    package let id2: String
    package let elementId: String
    package let mermaidId: String
    package let type1: ClassRelationType
    package let type2: ClassRelationType
    package let dotted: Bool
    package let title1: String
    package let title2: String
    package let title: String?
    package let range: SourceRange
}

/// A note: `id` `note<n>`, `forClass` the class it is for as written (nil for a free note), `text`,
/// `parent` the namespace it is in. `elementId` `note:` + `id`.
package struct ClassNoteModel: Hashable, Sendable {
    package let id: String
    package let elementId: String
    package let forClass: String?
    package let text: String
    package let parent: String?
    package let range: SourceRange
}

/// A namespace: `id` its full dotted name, `label`, `parent`, `explicit`, `classes`, `notes` and
/// `children` (ids, in Mermaid's order). `elementId` `cluster:` + `id`.
package struct ClassNamespaceModel: Hashable, Sendable {
    package let id: String
    package let elementId: String
    package let label: String
    package let parent: String?
    package let explicit: Bool
    package let classes: [String]
    package let notes: [String]
    package let children: [String]
    package let range: SourceRange
}

/// A lollipop interface: `id` `interface<n>`, `label` its name, `classId` the class that provides it.
package struct ClassInterfaceModel: Hashable, Sendable {
    package let id: String
    package let elementId: String
    package let label: String
    package let classId: String
    package let range: SourceRange
}

/// The `class:` settings merfolk draws with.
package struct ClassConfig: Hashable, Sendable {
    package var themeVariables: [ThemeVariable] = []
    package var hideEmptyMembersBox = false
    package var hierarchicalNamespaces = true
    package var nodeSpacing: Double?
    package var rankSpacing: Double?

    package static let defaultConfig = ClassConfig()
}

/// A class diagram: classes with their members, methods, generics and annotations, relations with
/// their markers, cardinalities and labels, namespaces, notes, lollipop interfaces, `classDef`s,
/// `cssClass`, `style`, `click`, `link`, `callback`, `direction`, `accTitle` and `accDescr`, as
/// Mermaid 12.2.0's ClassDB holds them for `classDiagram` and `classDiagram-v2` (Mermaid draws both
/// with the same renderer). Its parts are package access while their API settles.
@_spi(Preview)
public struct ClassModel: Hashable, Sendable {
    package let dir: FlowDirection
    package let classes: [ClassNodeModel]
    package let relations: [ClassRelationModel]
    package let notes: [ClassNoteModel]
    package let namespaces: [ClassNamespaceModel]
    package let interfaces: [ClassInterfaceModel]
    package let classDefs: [FlowClassDef]
    package let accTitle: String?
    package let accDescr: String?
    package let title: String?
    package let config: ClassConfig

    package init(
        _ dir: FlowDirection, _ classes: [ClassNodeModel], _ relations: [ClassRelationModel], _ notes: [ClassNoteModel],
        _ namespaces: [ClassNamespaceModel], _ interfaces: [ClassInterfaceModel], _ classDefs: [FlowClassDef],
        _ accTitle: String? = nil, _ accDescr: String? = nil, _ title: String? = nil, _ config: ClassConfig = .defaultConfig
    ) {
        self.dir = dir
        self.classes = classes
        self.relations = relations
        self.notes = notes
        self.namespaces = namespaces
        self.interfaces = interfaces
        self.classDefs = classDefs
        self.accTitle = accTitle
        self.accDescr = accDescr
        self.title = title
        self.config = config
    }

    /// The direction the diagram is drawn in.
    public var direction: FlowDirection? { dir }

    /// True when there is nothing to draw: no class, note, interface or namespace.
    public var isEmpty: Bool { classes.isEmpty && notes.isEmpty && interfaces.isEmpty && namespaces.isEmpty }

    /// This model drawn in `direction`.
    package func withDirection(_ direction: FlowDirection) -> ClassModel {
        ClassModel(direction, classes, relations, notes, namespaces, interfaces, classDefs, accTitle, accDescr, title, config)
    }
}
