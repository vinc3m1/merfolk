# Class diagrams: what merfolk supports

Every feature of Mermaid's class diagrams, and what merfolk does with it. The statuses are explained in [the index](README.md#statuses); features every diagram type shares (frontmatter, directives, the global settings, labels, links, limits) are on [the common features page](common.md).

- **Date**: 2026-12-09T02:43-08:00
- **Revised**: 2026-12-09T03:22-08:00 (review fixes: `classDef` applies only to the classes before it in Mermaid; member and annotation text smaller than Mermaid's; every theme colour by what it does; names `style` and `classDef` cannot take; `name : Type` one member at a time; a diagram whose statements make nothing; examples Mermaid accepts)
- **Revised**: 2026-12-09T04:04-08:00 (each reason given in the index's three words: deliberate, not yet, not decided yet)
- **Revised**: 2026-12-09T04:10-08:00 (Ignored means Mermaid uses it and merfolk does not: the settings Mermaid does nothing with either (useWidth outside Gantt charts, a layout or look the type's renderer never reads, the secure keys a diagram cannot set, and the rest each row already said) are Supported, and the shared settings say what Mermaid does with them)
- **Revised**: 2026-12-09T04:12-08:00 (each row about a source Mermaid and merfolk both reject says so first, so it is counted as rejected by both, not as a supported feature)
- **Revised**: 2026-12-09T04:15-08:00 (the header sums up what is not Supported in one row per status, Drawn differently, Data only, Ignored and Not supported, each named exactly, in place of rows that mixed them; Where it is drawn differently is now Layout)
- **Revised**: 2026-12-09T04:21-08:00 (the corpus figure after the harvest read page blocks as a browser does: 604 sources, 535 accepted and 69 rejected)

| | |
|---|---|
| What it is | Classes with their attributes and methods, and the relations between them, as in a UML class diagram. |
| Starts with | `classDiagram`, `classDiagram-v2` |
| Mermaid 12.2.0 calls it | stable |
| Reads the same as Mermaid | [604 of 604](../../conformance/fixtures/mermaid-class/) sources harvested from Mermaid's own repository, in both Kotlin and Swift. On every one, merfolk's strict parser accepts or rejects as Mermaid 12.2.0 does (535 accepted, 69 rejected), and on the 535 it reads the same diagram: the same classes with their labels, generic types, annotations, attributes and methods (visibility, parameters, return types, the `$` and `*` markers), relations with their two ends' markers, line style, cardinalities and labels, notes, namespaces, lollipop interfaces, `classDef`s, styles, CSS classes, links, callbacks, tooltips, the direction and the accessibility text, as Mermaid's database holds them. Labels are compared as Mermaid's HTML sanitiser would write merfolk's. No settings are compared: Mermaid's class database holds none, so a source's `hideEmptyMembersBox`, `hierarchicalNamespaces` or theme is not part of the check, and neither is the frontmatter title. This checks reading only. Drawing is checked against merfolk's own golden images (three class scenes: notes, namespaces, every relation) and a one-off side-by-side audit (see [the index](README.md#what-reads-the-same-as-mermaid-means)). |
| Layout | merfolk lays the classes out with its own layered layout (a port of Pele's), not ELK or dagre, so positions and the routes of relations differ from Mermaid's; the class boxes, compartments, markers and palette colours follow Mermaid's default look. Member lines, relation labels and notes are drawn at seven eighths of the app's font size (12 points at merfolk's default of 14) and annotations at four fifths (11 points), where Mermaid draws them at the class name's size. A `classDef` styles every class that carries its name, wherever the lines are; Mermaid's styles only the classes that carry the name when the `classDef` line is read ([below](#classes)). Notes and namespaces take the nearest colours merfolk's look has, and some theme colours are read differently ([below](#theme-colours)). Text is never read as Markdown or HTML. In a view of fixed width a diagram running across can be turned to run down ([below](#at-a-phones-width)). |
| Drawn differently | Positions (merfolk's layered layout, not ELK); the class box, its members and their visibility and classifier marks, generics, labels and annotations, drawn in merfolk's smaller member text; namespaces and notes; `\n` in a label; `stroke-dasharray`, `font-size` and `font-style`; `classDef`, `cssClass`, `:::` and `classDef default`; the theme colours `primaryTextColor`, `primaryColor`, `mainBkg` and `edgeLabelBackground`; `nodeSpacing` and `rankSpacing`; settings of the wrong kind; the frontmatter title (not drawn); a diagram whose statements make nothing (an empty placeholder); HTML, Markdown emphasis, math and entity codes (drawn as written); and the turned, packed layouts at a phone's width. |
| Data only | `click`, `link` and `callback`, their tooltips, link targets and callback arguments: handed to the app's tap handler, never opened or called. |
| Ignored | The previous appearance (`theme`, `look`), `font-weight` and other CSS properties, note, namespace and class text colours, `padding`, `htmlLabels`, `titleTopMargin`, `dividerMargin`, `textHeight`, `arrowMarkerAbsolute`, `useMaxWidth`, `theme`, `look` and `layout` in the `class:` section, and a `state:` section in a class diagram. |
| Not supported | A class styled by the web page's CSS; settings from the web page (`mermaid.initialize`); more than 2,000 classes, notes and lollipop interfaces, 500 relations, 10,000 attributes and methods or 1,000 namespaces, or namespaces nested 64 deep (the diagram fails). |
| More | [Mermaid's page](https://mermaid.js.org/syntax/classDiagram.html) · [merfolk's class design](../design/2026-11-22-class-diagrams.md) · [Differences from Mermaid](../differences-from-mermaid.md) · [diagnostic codes](../../conformance/diagnostics.md#class-diagrams) |

The tables follow the headings of Mermaid 12.2.0's class diagram page, then list [every class setting](#settings), the syntax [Mermaid's page leaves out](#not-in-mermaids-docs), what happens [at a phone's width](#at-a-phones-width) and [the size limits](#limits).

"Mermaid rejects it" below means Mermaid 12.2.0 fails the whole diagram. merfolk's strict parser (`Merfolk.validate`, `merfolk check`) rejects it too, with the code given; merfolk's views parse leniently and draw the rest of the diagram without the broken statement.

## Default theme, look and layout

| Feature | Example | Status | Details |
|---|---|---|---|
| Mermaid 12's default appearance (`redux-color` theme, `neo` look) | `classDiagram`, then `class A` | Supported | merfolk's one look, neo-lite, is this appearance: each class takes its fill and outline from the `redux-color` palette in the order the classes are first named, with the `neo` look's outlines and shadows. Text is in the app's font ([common features](common.md#look-light-and-dark-fonts)). |
| Laid out by ELK | `classDiagram`, then `class A` | Drawn differently | merfolk lays every class diagram out with its own layered layout. The classes, relations and namespaces are the same; where they sit, and how relations bend, differ. Why: deliberate ([layout](../differences-from-mermaid.md#flowcharts-and-other-graphs-peles-layered-layout-not-elk-or-dagre)). |
| The previous appearance | `config:` `theme: default`, `look: classic`, `layout: dagre` | Ignored | Info `MF2008` for each key. merfolk draws one look in light and dark ([why](../differences-from-mermaid.md#one-look)), and lays out every class diagram itself. |

## Class

| Feature | Example | Status | Details |
|---|---|---|---|
| A class box in three compartments | `class BankAccount`, `BankAccount : +deposit(amount)` | Drawn differently | The name in bold and centred, then the attributes, then the methods, left-aligned, with a line between each, as Mermaid draws them. The text inside is smaller than Mermaid's: merfolk draws attributes and methods at seven eighths of the name's size (12 points beside a 14-point name) and annotations at four fifths (11 points); Mermaid draws them all at the name's size. Why: deliberate, these are the sizes of Pele's class renderer, which merfolk's class scene follows ([visual audit](../research/2026-11-22-visual-audit.md), row 19). The name is drawn as written: Mermaid's page says the first letter is capitalised, but Mermaid 12.2.0 leaves it as written too. |

## Define a class

| Feature | Example | Status | Details |
|---|---|---|---|
| The `class` keyword | `class Animal` | Supported | |
| Classes named by a relation | `Vehicle <\|-- Car` | Supported | Both classes are made. |
| Names with Unicode letters, digits, `_` and `-` | `class Ünïcödé_name-1`, `class 日本` | Supported | |

### Class labels

| Feature | Example | Status | Details |
|---|---|---|---|
| A label in brackets | `class Animal["Animal with a label"]` | Supported | The label is drawn; relations and members still use the name. |
| Symbols in a label | `class Car["Car with *! symbols"]` | Supported | |
| A name in backquotes | ``class `Animal Class!` `` | Supported | Spaces and symbols in the name itself. A keyword stays a keyword inside the quotes, as in Mermaid's lexer: Mermaid rejects ``class `link` ``, and so does merfolk (`MF1003`). |
| A label on a generic class | `class Square~Shape~["Square"]` | Drawn differently | merfolk draws the label and the generic, `Square<Shape>`; Mermaid draws the label alone, `Square`, though its database holds `Square<Shape>` as the class's text. Why: not yet; no decision records it. |

## Defining members of a class

| Feature | Example | Status | Details |
|---|---|---|---|
| One member at a time, after `:` | `BankAccount : +String owner` | Drawn differently | In merfolk's smaller member text ([the class box](#class)). |
| `name : Type` one member at a time | `Student : -idCard : IdCard` | Supported | Rejected, as in Mermaid. The member after the first `:` ends at the next `:`, so Mermaid rejects it, and so does merfolk (`MF1003`). Inside braces, as Mermaid's own `direction` example writes it, `-idCard : IdCard` is one attribute, drawn as written in both. |
| Members in braces | `class BankAccount{` … `}` | Drawn differently | In merfolk's smaller member text ([the class box](#class)). |
| A method or an attribute, by its `()` | `+deposit(amount)` | Drawn differently | A member with `(` and `)` is a method, drawn in the third compartment; any other is an attribute. In merfolk's smaller member text ([the class box](#class)). |
| A member that names an undeclared class | `Ghost : +int x` | Supported | The class is made, as in Mermaid. |
| An empty body | `class A {` `}`, `class B {}` | Supported | |
| A member Mermaid cannot read as a method | `run)`, `(x)` | Supported | Mermaid rejects it (its database throws), and so does merfolk (`MF1302`). The views leave the member out. |
| A body left open | `class A {` with no `}` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). The views keep the members read so far. |
| `{` inside a body | `class A {` `x {` `}` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

### Return type

| Feature | Example | Status | Details |
|---|---|---|---|
| A return type after the `()` | `+deposit(amount) bool` | Drawn differently | Drawn `+deposit(amount) : bool`, as Mermaid draws it. In merfolk's smaller member text ([the class box](#class)). |

### Generic types

| Feature | Example | Status | Details |
|---|---|---|---|
| A generic class | `class Square~Shape~` | Supported | Drawn `Square<Shape>`; relations and members name it `Square`. |
| Generic members, parameters and return types | `List~int~ position`, `getPoints() List~int~` | Drawn differently | Drawn `List<int>`, as Mermaid draws it. In merfolk's smaller member text ([the class box](#class)). |
| Nested generics | `+getDistanceMatrix() List~List~int~~` | Drawn differently | Drawn `List<List<int>>`, as Mermaid draws it. In merfolk's smaller member text ([the class box](#class)). |
| Generics with a comma | `class Map~K, V~`, `+get(K key) List~K, V~` | Drawn differently | Mermaid's page says these are not supported, but Mermaid 12.2.0 reads and draws `Map<K, V>`, and so does merfolk. A member's is in merfolk's smaller member text ([the class box](#class)). |
| One class declared with two generics | `class A~T~` then `class A~U~` | Supported | One class, `A<T>`: the first generic is kept, as in Mermaid. |

### Visibility

| Feature | Example | Status | Details |
|---|---|---|---|
| Public, private, protected, package | `+name`, `-name`, `#name`, `~name` | Drawn differently | Drawn before the name, as written, as Mermaid draws them. In merfolk's smaller member text ([the class box](#class)). |
| Abstract, with `*` | `someAbstractMethod()*`, `someAbstractMethod() int*` | Drawn differently | In italics, without the `*`. An attribute ending in `*` is drawn in italics too, as in Mermaid. In merfolk's smaller member text ([the class box](#class)). |
| Static, with `$` | `someStaticMethod()$`, `String someField$` | Drawn differently | Underlined, without the `$`, as in Mermaid. In merfolk's smaller member text ([the class box](#class)). |

## Defining relationship

Mermaid's page lists eight relations. Each is drawn with Mermaid's marker and line; dashed lines are 2 on and 2 off, as Mermaid's `neo` look draws them. The golden images show all eight.

| Feature | Example | Status | Details |
|---|---|---|---|
| Inheritance | `classA <\|-- classB` | Supported | An open triangle at `classA`. |
| Composition | `classC *-- classD` | Supported | A filled diamond. |
| Aggregation | `classE o-- classF` | Supported | An open diamond. |
| Association | `classG <-- classH` | Supported | An arrowhead. |
| Link (solid) | `classI -- classJ` | Supported | A plain line. |
| Dependency | `classK <.. classL` | Supported | A dashed line with an arrowhead. |
| Realization | `classM <\|.. classN` | Supported | A dashed line with an open triangle. |
| Link (dashed) | `classO .. classP` | Supported | A plain dashed line. |
| The marker at the other end | `classA --\|> classB`, `classC --* classD`, `classE --o classF`, `classK ..> classL` | Supported | Every marker can be written after the line instead. |
| A class related to itself | `A --> A : self` | Supported | A loop beside the box. Several loops on one class are spread apart, with their labels side by side. |

### Labels on relations

| Feature | Example | Status | Details |
|---|---|---|---|
| A label | `classA <\|-- classB : implements` | Drawn differently | Drawn on the line, as Mermaid draws it, but on a grey patch (merfolk's `edgeLabelBackground`, light grey in light mode) where Mermaid puts class relation labels on white (its `mainBkg`), and at seven eighths of the font size. Why: not yet; no decision records it. |
| A `:` inside a label | `A --> B : has: many` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |

### Two-way relations

| Feature | Example | Status | Details |
|---|---|---|---|
| The same marker at both ends | `Animal <\|--\|> Zebra`, `A *--* B`, `C o..o D`, `E <..> F` | Supported | |
| Different markers at the two ends | `G <\|..> H`, `S o--\|> T` | Supported | |

### Lollipop interfaces

| Feature | Example | Status | Details |
|---|---|---|---|
| An interface on a class | `bar ()-- foo`, `foo --() bar` | Supported | A line from the class to a small circle, with the interface's name beside it. |
| The same interface name on two classes | `Class01 --() bar`, `Class02 --() bar` | Supported | Each class gets its own `bar`, as Mermaid's page says. |
| A circle at both ends | `A ()--() B` | Supported | A line between the two classes with a circle at each end, as Mermaid draws it. |
| An interface on a class in a namespace | `namespace N {` `class A` `}`, then `A --() Payable` | Drawn differently | merfolk draws the interface inside the namespace, beside its class; Mermaid draws every interface outside the namespaces. Why: deliberate, it keeps the interface by its class ([class design](../design/2026-11-22-class-diagrams.md#layout-and-scene)). |

## Define namespace

| Feature | Example | Status | Details |
|---|---|---|---|
| A namespace | `namespace BaseShapes {` `class Triangle` `}` | Drawn differently | A box around its classes, with its name at the top. merfolk fills it white and outlines it in light grey (its `mainBkg` and `edgeLabelBackground`); Mermaid fills it pale grey with a dark outline (its `clusterBkg` and `nodeBorder`). merfolk puts the name at the left of the top edge, moved along it to keep clear of relations coming in; Mermaid centres it. Why: not yet for the colours, which need namespace colours in merfolk's palette ([class design](../design/2026-11-22-class-diagrams.md#layout-and-scene)); deliberate for the name ([visual audit](../research/2026-11-22-visual-audit.md), row 18). |
| Notes in a namespace | `namespace N {` `note for A "x"` `}` | Supported | Drawn inside it. |
| A relation or member inside a namespace | `namespace N {` `A --> B` `}` | Supported | Mermaid rejects it (only classes, notes and namespaces go inside), and so does merfolk (`MF1003`). |
| An empty namespace | `namespace N {` `}` | Supported | Mermaid rejects it, and so does merfolk (`MF1003`). |
| A namespace left open | `namespace N {` with no `}` | Supported | Mermaid rejects it, and so does merfolk (`MF1005`). The views close it at the end and keep its classes in it. |

### Namespace labels

| Feature | Example | Status | Details |
|---|---|---|---|
| A label in brackets | `namespace Auth["Authentication Service"] {` | Supported | The label is drawn; the name is used for nesting. |

### Nested namespaces

| Feature | Example | Status | Details |
|---|---|---|---|
| Dot notation | `namespace Company.Engineering.Backend {` | Supported | Each part is its own box inside the one before, named by its own part (`Company`, `Engineering`, `Backend`), as Mermaid draws them. The parents are made when needed. |
| Namespaces inside namespaces | `namespace Platform {` `namespace Auth {` … `}` `}` | Supported | |
| Compact rendering | `class:` `hierarchicalNamespaces: false` | Supported | Only the namespaces the source declares are drawn, each as one box named in full (`Company.Engineering.Backend`); a class in a parent that was only made for the dots goes to the nearest declared namespace around it. |

## Cardinality / multiplicity on relations

| Feature | Example | Status | Details |
|---|---|---|---|
| Cardinality at either end or both | `Customer "1" --> "*" Ticket`, `Student "1" --> "1..*" Course` | Supported | Drawn beside each end of the line, in smaller text. Any text in the quotes. |
| Cardinality and a label | `Galaxy --> "many" Star : Contains` | Supported | |

## Annotations on classes

| Feature | Example | Status | Details |
|---|---|---|---|
| Inline with the class | `class Shape <<interface>>` | Drawn differently | Drawn `«interface»` above the name, as Mermaid draws it, but at four fifths of the font size where Mermaid draws it at the name's size ([the class box](#class)). |
| On a separate line | `<<interface>> Shape` | Drawn differently | As inline. |
| In the class body | `class Shape{` `<<interface>>` … `}` | Drawn differently | As inline. |
| On a separate line before the class exists | `<<interface>> Shape`, then `class Shape` | Supported | Mermaid rejects it (its database throws), and so does merfolk (`MF1301`). The views skip the statement. |
| Two or more annotations on one class | `<<interface>>` and `<<service>>` in one body | Drawn differently | merfolk draws every annotation, each on its own line; Mermaid draws only the first. Why: not yet; no decision records it. |
| An annotation as a member line | `Shape : <<interface>>` | Drawn differently | merfolk takes it as the annotation and draws `«interface»` above the name. Mermaid's HTML sanitiser first removes `<interface>` as an unknown tag, so Mermaid draws a member `<>`. Why: deliberate, the sanitiser is not ported ([DOMPurify](../differences-from-mermaid.md#dompurify-is-not-ported)). Write the annotation in the body or after `class`. |

## Comments

| Feature | Example | Status | Details |
|---|---|---|---|
| `%%` comment on its own line | `%% This whole line is a comment` | Supported | Class syntax in the comment is ignored too. |
| `%%` comment after a statement | `A --> B %% why` | Supported | Mermaid's page says a comment needs its own line, but Mermaid 12.2.0 ends the statement at `%%`, and so does merfolk. |

## Setting the direction of the diagram

| Feature | Example | Status | Details |
|---|---|---|---|
| `direction` | `direction RL` | Supported | `TB`, `BT`, `LR` or `RL`, followed by merfolk's layout. With two, the last one counts, as in Mermaid. |

## Interaction

Mermaid's page shows these with a web page around the diagram. merfolk never opens a link or runs anything: the views hand what the source says to the app, in each tap event (`MermaidTapEvent`) and in `MermaidDiagram.elements`, and the app decides. Why: deliberate ([links](../../README.md#links-in-diagrams-open-them-yourself-carefully)).

| Feature | Example | Status | Details |
|---|---|---|---|
| `click … href` | `click Shape2 href "https://www.github.com" "Tooltip"` | Data only | Never opened. The tap event carries it as `link`, cleaned as Mermaid cleans it (`javascript:` and other unsafe schemes become `about:blank`), with `linkTarget` (`_blank` unless the source names another). |
| `link` | `link Shape "https://www.github.com" "Tooltip"` | Data only | As `click … href`. |
| `click … call` | `click Shape4 call callbackFunction() "Tooltip"` | Data only | Never called. The tap event carries `callback` and `callbackArguments` (the class's name when there are none, as Mermaid passes it). Mermaid runs it only with `securityLevel: 'loose'`. |
| `callback` | `callback Shape3 "callbackFunction" "Tooltip"` | Data only | As `click … call`. |
| Tooltips | the last quoted text of each line above | Data only | Nothing shows on hover or press; the tap event carries it as `tooltip`. |
| A link or callback before its class is declared | `link A "https://example.com"`, then `class A` | Supported | Dropped with no note, as Mermaid drops it: its page says to write these after the classes. |

## Notes

| Feature | Example | Status | Details |
|---|---|---|---|
| A note | `note "This is a general note"` | Drawn differently | A box of text, as in Mermaid, but merfolk's is paler (its palette's yellow, `#FEFCE8`, with a 1-wide `#FACC15` outline) with a folded corner and no shadow, and its text at seven eighths of the font size; Mermaid's is `#FFF5AD` with a 2-wide outline and a shadow. Why: not yet, it needs Mermaid's note colours in merfolk's palette ([visual audit](../research/2026-11-22-visual-audit.md), row 14). |
| A note for a class | `note for MyClass "This is a note for a class"` | Drawn differently | As a note, joined to its class by a dotted line, as Mermaid joins it. |
| A note for a class that does not exist | `note for Missing "x"` | Supported | Drawn alone, with no line, as in Mermaid. |
| `\n` for a new line | `note "line1\nline2"` | Drawn differently | merfolk starts a new line there, as Mermaid's page says; Mermaid 12.2.0 draws `\n` as written. The same holds in class labels and relation labels. Why: not yet; no decision records it. Use `<br>`, which both draw as a new line. |
| `<br>` for a new line | `note for Duck "can fly<br>can swim"` | Supported | |

## Styling

### Styling a node

| Feature | Example | Status | Details |
|---|---|---|---|
| `style` | `style Animal fill:#f9f,stroke:#333,stroke-width:4px` | Supported | `fill`, `stroke`, `stroke-width` and `color` are drawn as Mermaid draws them, the compartment lines in the outline's colour and width. An app can drop source colours ([`sourceStyles`](../theming.md#sourcestyles)). |
| `stroke-dasharray` | `style Mineral fill:#bbf,stroke-dasharray: 5 5` | Drawn differently | merfolk dashes the outline and draws the compartment lines solid; Mermaid dashes both. Why: not yet; no decision records it. |
| `font-size` and `font-style` | `style A fill:#ff0,font-style:italic,font-size:24px` | Drawn differently | The name at that size and in italics, as in Mermaid; the members at seven eighths of that size and annotations at four fifths ([the class box](#class)). |
| `font-weight` | `style A fill:#ff0,font-weight:normal` | Ignored | No note. merfolk keeps names bold and members regular; Mermaid applies it. Why: not yet; no decision records it. |
| Other CSS properties | `style A fill:#ff0,opacity:0.5` | Ignored | No note. Mermaid applies them as CSS. Why: not decided yet ([smaller differences](../differences-from-mermaid.md#smaller-differences)). |
| A value that is not a colour or size | `style A fill:notacolor,stroke:#f00` | Supported | The declaration is left out and the others apply, as Mermaid leaves it out: both draw `A` in its palette fill with a red outline. No note in a class diagram (a flowchart warns with `MF4002`). |
| A first property with a `-` in its name | `style A font-size:30px` | Supported | Rejected, as in Mermaid. Mermaid's grammar takes a `-` in a `style` or `classDef` only after a `:`, so Mermaid rejects this, and so does merfolk (`MF1003`). Put another property first: `style A fill:#fff,font-size:30px`. |
| A class whose name is not plain letters, digits and `_` | `style my-class fill:#f00`, `style com.ex.Foo fill:#f00`, ``style `A b` fill:#f00``, `style 日本 fill:#f00` | Supported | Rejected, as in Mermaid. Mermaid's grammar takes only ASCII letters, digits and `_` after `style`, so Mermaid rejects these, and so does merfolk (`MF1003`). Give the class a `classDef` instead: `cssClass "com.ex.Foo" red` or `class com.ex.Foo:::red`, with `classDef red fill:#f00` after it. |
| A style on a namespace or a note | `style N fill:#f00` | Supported | Accepted and changes nothing, as in Mermaid, whose page says notes and namespaces cannot be styled. |

### Classes

| Feature | Example | Status | Details |
|---|---|---|---|
| `classDef` | `classDef someclass fill:#f96` | Drawn differently | Its properties as for `style`. merfolk applies a `classDef` to every class that carries its name, wherever the lines are. Mermaid 12.2.0 applies it only to the classes that carry the name when it reads the `classDef` line: a class declared, or given the name with `:::` or `cssClass`, after that line gets nothing from it (`classDef foo fill:#f96`, then `class A:::foo`: merfolk fills `A` orange, Mermaid leaves it in its palette colour). Put every `classDef` after the classes and their `:::` and `cssClass` lines, and both draw the same. Where a class's `style` and `classDef` lines set one property, the later line wins in Mermaid, and in merfolk too when the `classDef`s come last. The reading check does not see this: merfolk reads the same styles into each class as Mermaid's database holds. Why: not yet; no decision records it. |
| Several names in one `classDef` | `classDef first,second fill:#f96` | Drawn differently | Mermaid's own example, `classDef firstClassName,secondClassName font-size:12pt;`, starts with a `-` property, so Mermaid rejects it, and so does merfolk (`MF1003`). Each name is applied as [`classDef`](#classes) says. |
| `cssClass` | `cssClass "Animal" someclass` | Drawn differently | As [`classDef`](#classes): in Mermaid the `classDef` must come after this line to style the class. |
| `cssClass` for several classes | `cssClass "nodeId1,nodeId2" someclass` | Drawn differently | As [`classDef`](#classes): in Mermaid the `classDef` must come after this line to style the class. |
| `;` at the end of a `cssClass` | `cssClass "nodeId1" className;` | Supported | Rejected, as in Mermaid. Shown on Mermaid's page, but Mermaid rejects it, and so does merfolk (`MF1004`). |
| `:::` after the name | `class Animal:::someclass` | Drawn differently | As [`classDef`](#classes): in Mermaid the `classDef` must come after this line to style the class. A dotted or dashed class name is fine here (`class com.ex.Foo:::red`). |
| `:::` with a body | `class Animal:::someclass {` … `}` | Drawn differently | As [`classDef`](#classes): in Mermaid the `classDef` must come after this line to style the class. |
| A `classDef` name that is not plain letters, digits and `_` | `classDef my-cls fill:#f00`, `class A:::my-cls`, `cssClass "A" my-cls` | Supported | Rejected, as in Mermaid. Mermaid's grammar takes only ASCII letters, digits and `_` in these names, so Mermaid rejects them, and so does merfolk (`MF1003`). Use `my_cls`. |
| `:::` in a relation | `A:::foo --> B` | Supported | Rejected, as in Mermaid. Mermaid's page says this is not allowed: Mermaid rejects it, and so does merfolk (`MF1003`). |

### Default class

| Feature | Example | Status | Details |
|---|---|---|---|
| `classDef default` | `classDef default fill:#f96,color:red` | Drawn differently | merfolk applies it to every class. Mermaid 12.2.0 applies it only to the classes declared before the line, so a class declared after it keeps its palette colour; put it after the classes. It does not always give way to a class's own `style` or `classDef`: in Mermaid the later line wins, and so in merfolk when the `classDef`s come last (`class A`, `style A fill:#ff0`, then `classDef default fill:#f96`: both fill `A` orange). Why: not yet; no decision records it ([`classDef`](#classes)). |

### CSS classes

| Feature | Example | Status | Details |
|---|---|---|---|
| A class styled by the web page's CSS | `class Animal:::styleClass` with `.styleClass > * > g { fill: #ff0000; }` on the page | Not supported | merfolk draws natively, with no CSS: a CSS class with no `classDef` changes nothing, with no note. A source's `themeCSS` is ignored with info `MF2008`. Why: deliberate ([theming design](../design/2026-11-01-theming-and-look.md)). Use `classDef`, or recolour from the app ([theming guide](../theming.md)). |

### Theme colours

Mermaid's page has no heading for these.

| Feature | Example | Status | Details |
|---|---|---|---|
| `lineColor`, `titleColor` | `themeVariables:` `lineColor: '#0000ff'` | Supported | `lineColor` colours relations, markers and note lines, and `titleColor` namespace names, in both. Each class's fill and outline come from the palette, in order, in both; use `classDef` or `style` for one class. |
| `primaryTextColor` | `themeVariables:` `primaryTextColor: '#ff0000'` | Drawn differently | Both colour class names, members, relation labels and interface names with it. merfolk colours note text with it too; Mermaid keeps note text in `noteTextColor`. Why: not yet ([class design](../design/2026-11-22-class-diagrams.md#layout-and-scene), "Colours"). |
| `primaryColor` | `themeVariables:` `primaryColor: '#ff0000'` | Drawn differently | Neither changes the class fills with it. merfolk derives its `edgeLabelBackground` from it, so it recolours merfolk's relation-label patches and namespace outlines; in a Mermaid 12.2.0 class diagram it changes nothing that shows. Why: not yet (as `edgeLabelBackground`). |
| `mainBkg` | `themeVariables:` `mainBkg: '#ff0000'` | Drawn differently | Mermaid fills the patch behind relation labels with it. merfolk fills namespaces and the circles of lollipop interfaces with it instead. Why: not yet ([class design](../design/2026-11-22-class-diagrams.md#layout-and-scene), "Colours"). |
| `edgeLabelBackground` | `themeVariables:` `edgeLabelBackground: '#ff0000'` | Drawn differently | merfolk paints the patch behind relation labels and the namespace outlines with it. In a Mermaid 12.2.0 class diagram it changes nothing that shows. Why: not yet; neo-lite has no namespace colours, so merfolk uses the nearest it has ([class design](../design/2026-11-22-class-diagrams.md#layout-and-scene), "Colours"). |
| Note, namespace and class text colours | `themeVariables:` `noteBkgColor: '#00ff00'`, also `noteBorderColor`, `noteTextColor`, `clusterBkg`, `nodeBorder`, `classText`, `textColor` | Ignored | No note. Mermaid colours a note's fill, outline and text with `noteBkgColor`, `noteBorderColor` and `noteTextColor`; a namespace's fill with `clusterBkg` and its outline with `nodeBorder`; and class names, members, relation labels and interface names with `classText`, which follows `textColor` when it is not set. merfolk draws these in its own colours. Why: not yet ([class design](../design/2026-11-22-class-diagrams.md#layout-and-scene), "Colours"). |
| `clusterBorder` | `themeVariables:` `clusterBorder: '#ff0000'` | Supported | No note, and no change: Mermaid 12.2.0 outlines namespaces with `nodeBorder`, so it changes nothing there either. |

## Configuration

### Members box

| Feature | Example | Status | Details |
|---|---|---|---|
| `hideEmptyMembersBox` | `config:` `class:` `hideEmptyMembersBox: true` | Supported | A class with no attributes and no methods is drawn as its name alone. |

## Settings

Every key of the `class:` section of Mermaid 12.2.0's configuration, set in the frontmatter (`config:` `class:` …) or a directive (`%%{init: {"class": {…}}}%%`). A directive's top-level `config` key does not reach them: Mermaid moves it to `classDiagram`, which is not a settings key, and drops it, and so does merfolk (info `MF2008`).

Mermaid 12.2.0's class renderer reads several of these from the `state:` section by mistake (`classRenderer-v3-unified.ts`), so in Mermaid the `class:` keys `nodeSpacing`, `rankSpacing`, `titleTopMargin` and `useMaxWidth` change nothing; merfolk reads the `class:` keys, as Mermaid's configuration describes them.

| Feature | Example | Status | Details |
|---|---|---|---|
| `hideEmptyMembersBox` | `hideEmptyMembersBox: true` | Supported | [Above](#members-box). |
| `hierarchicalNamespaces` | `hierarchicalNamespaces: false` | Supported | [Compact rendering](#nested-namespaces). |
| `hideEmptyMembersBox` or `hierarchicalNamespaces` as text or a number | `hideEmptyMembersBox: "true"`, `hierarchicalNamespaces: 0` | Drawn differently | merfolk takes only `true` and `false`, and keeps the default for anything else, with no note. Mermaid tests the value as JavaScript does, so the text `"true"` hides the empty compartments and `0` turns compact rendering on. Why: not yet; no decision records it. Write `true` or `false`. |
| `nodeSpacing` | `nodeSpacing: 100` | Drawn differently | The space between classes side by side in merfolk's layout. In Mermaid 12.2.0 it changes nothing (above), and ELK, its default layout for class diagrams, does not read it. merfolk takes 0 to 2,000 (0 is the default, 40); a number outside is moved to the nearer end, with warning `MF2008`. Why: deliberate, merfolk follows the setting as documented. |
| `rankSpacing` | `rankSpacing: 80` | Drawn differently | The space between rows of classes in merfolk's layout (56 by default, more when relations have cardinalities). As `nodeSpacing`. |
| `padding` | `padding: 10` | Ignored | Info `MF2008`. Mermaid 12.2.0 uses it for the space inside class boxes and between compartments; merfolk keeps its own. Why: not yet; no decision records it. |
| `htmlLabels` | `htmlLabels: true` | Ignored | Info `MF2008`. merfolk's labels are text either way ([HTML in labels](common.md#labels-and-text)). |
| `titleTopMargin` | `titleTopMargin: 10` | Ignored | Info `MF2008`. The room above a frontmatter title, which merfolk does not draw ([below](#not-in-mermaids-docs)); in Mermaid 12.2.0 it changes nothing (above). |
| `diagramPadding` | `diagramPadding: 30` | Supported | Info `MF2008`. Mermaid 12.2.0's class renderer pads the diagram by a fixed 8 and does not read it either. |
| `dividerMargin`, `textHeight` | `dividerMargin: 20` | Ignored | Info `MF2008`. Only Mermaid's older class renderer read them; Mermaid 12.2.0 does not use them. |
| `arrowMarkerAbsolute` | `arrowMarkerAbsolute: true` | Ignored | Info `MF2008`. In Mermaid it only changes how the SVG refers to its arrowheads. |
| `useMaxWidth` | `useMaxWidth: false` | Ignored | Info `MF2008`. merfolk's views always fit the diagram to their width, scaling down but never below readable text. In Mermaid it decides whether the picture scales down to the width of the page. |
| `useWidth` | `useWidth: 600` | Supported | Info `MF2008`. Mermaid 12.2.0 reads `useWidth` only for Gantt charts, so it changes nothing here either. |
| `theme` | `theme: default` | Ignored | Info `MF2008`. merfolk draws one look; light or dark comes from the system or the app. This is the key `mermaid.initialize({ class: { theme: 'default' } })` sets, as Mermaid's page shows. |
| `look` | `look: classic` | Ignored | Info `MF2008`. In Mermaid it sets the look for this type alone, as the global `look` does for every type. |
| `layout` | `layout: dagre` | Ignored | Info `MF2008`. In Mermaid it chooses the layout for this type alone, as the global `layout` does for every type. |
| Settings from the web page (`mermaid.initialize`) | `mermaid.initialize({ layout: 'dagre', class: { look: 'classic' } })` | Not supported | An app has no merfolk call that sets Mermaid's diagram settings for every diagram. Each diagram takes its settings from its own frontmatter or `%%{init}%%` directive; the app sets colours, font and size with `MermaidStyle` and layout with `MermaidOptions`. Why: not decided yet; no decision records it. |

## Not in Mermaid's docs

Syntax Mermaid 12.2.0's grammar takes, or what it does with a source, that its class page does not describe.

| Feature | Example | Status | Details |
|---|---|---|---|
| `classDiagram-v2` | `classDiagram-v2` | Supported | The same diagram as `classDiagram`. |
| `accTitle` and `accDescr` | `accTitle: Shapes` | Supported | The screen reader's label and description for the diagram ([common features](common.md#accessibility)). Each class is its own element too, read with its annotations, generic, attributes and methods, as are notes, interfaces, relations and namespaces. |
| A description over several lines | `accDescr {` … `}` | Supported | |
| A frontmatter title | `---` `title: Animal example` `---` | Drawn differently | Not drawn; used as the diagram's accessibility label when there is no `accTitle`. Mermaid draws it above the diagram. Why: not decided yet ([frontmatter title](../differences-from-mermaid.md#a-frontmatter-title-is-not-drawn-in-seven-families)). |
| A `title` statement | `title Shapes`, `title: Shapes` | Supported | Class diagrams have none. Mermaid reads `title Shapes` as a class name on its own line, which makes nothing, and `title: Shapes` as a member `Shapes` of a class named `title`; merfolk does the same. Use the frontmatter title. With nothing else in the diagram, see [a diagram whose statements make nothing](#not-in-mermaids-docs). |
| A class name alone on a line | `Animal` | Supported | Accepted and makes nothing, as in Mermaid. Declare it with `class Animal`. With nothing else in the diagram, see the next row. |
| A diagram whose statements make nothing | `classDiagram`, then `Animal` (or `title Shapes`) | Drawn differently | Mermaid accepts it and draws an empty picture. merfolk's views show their empty placeholder, and `Merfolk.validate` (and `merfolk check`) fails it with `MF5002`, as for any diagram with nothing to draw ([common features](common.md#reading-a-source)). |
| A diagram with only its header | `classDiagram` | Supported | Rejected, as in Mermaid. Unlike most types, Mermaid rejects a class diagram with no statement after the header, and so does merfolk (`MF1003`). |
| Names with dots | `class com.example.Foo` | Supported | One class named `com.example.Foo`. |
| Names that start with a digit | `class 1st` | Supported | |
| Keywords as names | `class link`, `class note` | Supported | Mermaid rejects them, and so does merfolk (`MF1003`). Names that only start with a keyword, such as `notes`, `linked` or `Style`, are fine. |
| `;` between statements | `A --> B; B --> C` | Supported | Rejected, as in Mermaid. Not a separator in class diagrams: Mermaid rejects it, and so does merfolk (`MF1004`). One statement per line. |
| `#` comments | `# a comment` | Supported | Rejected, as in Mermaid. Not a comment in class diagrams: Mermaid rejects it, and so does merfolk (`MF1003`). |
| `direction` anywhere in a line | `x direction LR y` | Supported | Mermaid's lexer takes any line holding `direction LR` (or `TB`, `BT`, `RL`) as the direction statement, and so does merfolk. |
| A link target | `link A "https://example.com" _self`, `click B href "https://…" "Tip" _top` | Data only | `_self`, `_blank`, `_parent` or `_top`, handed to the app as `linkTarget`. |
| Callback arguments | `click A call cb("x", 2)` | Data only | Handed to the app as `callbackArguments`, split as Mermaid splits them (`x`, `2`). |
| `click` with a callback but no `call` | `click A cb` | Supported | Rejected, as in Mermaid. Flowcharts take this; class diagrams do not. Mermaid rejects it, and so does merfolk (`MF1003`). |
| The `state:` section in a class diagram | `config:` `state:` `nodeSpacing: 300` | Ignored | No note. Mermaid 12.2.0 applies the `state:` section's `nodeSpacing` and `rankSpacing` (with `layout: dagre`), `titleTopMargin` and `useMaxWidth` to class diagrams by mistake ([settings](#settings)); merfolk does not. |
| `<br>` in names, labels and notes | `class A["one<br>two"]`, `A --> B : x<br>y` | Supported | A new line, as in Mermaid. In a member, `<br>` is drawn as written, as Mermaid draws it. |
| HTML in names and relation labels | `class A["<b>Bold</b>"]`, `A --> B : <b>uses</b>` | Drawn differently | Drawn as written, tags and all. Mermaid draws class names and relation labels as HTML, so the tags format the text. In members Mermaid draws tags as written too, so there merfolk is the same. Why: deliberate, no HTML engine ([HTML in labels](../differences-from-mermaid.md#html-in-labels-is-drawn-as-text)). |
| Markdown emphasis in names, members and labels | `+__init__()`, `+**id** int`, `A --> B : **uses**` | Drawn differently | Drawn as written. Mermaid reads every class name, member and relation label as Markdown, so `**id**` and `__init__` are drawn in bold, and `__init__` loses its underscores (`init`). Why: not yet; no decision records it. |
| A Markdown string | ``class A["`**Bold** label`"]`` | Supported | Drawn as written, backquotes and all, as Mermaid draws it: class diagrams have no Markdown strings. |
| Math | `class A["$$x^2$$"]` | Drawn differently | Drawn as the source text. Mermaid draws `$$…$$` with KaTeX. Why: not yet; no decision records it. |
| Entity codes | `A : +String fish #amp; chips`, `A --> B : I #9829; you` | Drawn differently | Read as Mermaid reads them, and drawn as written: merfolk shows `#9829;` where Mermaid shows ♥. Why: not decided yet ([entity codes](../differences-from-mermaid.md#entity-codes-are-drawn-as-written)). Write the character itself where you can. |

## At a phone's width

Mermaid draws one picture and the page scales it. merfolk's views change the layout for the view's width, with `MermaidAdaptation.ADAPTIVE` (the default; Swift `.adaptive`) in a view of fixed width, which is the usual case. `MermaidAdaptation.AS_AUTHORED` (Swift `.asAuthored`), or a view that can grow sideways, draws the diagram as written. The scene reports the steps it took (`flipDirection`, `compactSpacing`, `wrapParts`). Each is taken only when the diagram is wider than the widest layout the view can show with text at 11 points or more. Why: deliberate ([at a phone's width](../differences-from-mermaid.md#at-a-phones-width)).

| Feature | Example | Status | Details |
|---|---|---|---|
| Turned to run down | `direction LR` with many classes, in a narrow view | Drawn differently | `flipDirection`: a diagram running across (`LR` or `RL`) is laid out top to bottom when that widest layout is under 640 points and running down is narrower. Once turned, it stays turned while the source streams in. |
| A namespace's room for its name given up | relations crossing into a namespace, in a narrow view | Drawn differently | `compactSpacing`: merfolk widens a namespace that relations cross into, so its name can sit beside them; when the diagram is too wide, it gives that room up if that makes the diagram narrower. |
| Unconnected parts in rows | several groups of classes with no relation between them | Drawn differently | `wrapParts`: the groups are moved into rows that fit the view, instead of one long row. |

## Limits

Mermaid has no size limits on a class diagram. merfolk has these defaults, which an app can change (`Limits`, set for the views with `MermaidConfiguration.limits`). Past one, the diagram fails: the views draw nothing, and `merfolk check` says it fails. The source-length limit and the work budget on [the common features page](common.md#limits) apply too. Why: deliberate, to bound the work on a phone ([render limits](../design/2026-12-01-render-limits.md)).

| Feature | Example | Status | Details |
|---|---|---|---|
| More than 2,000 classes, notes and lollipop interfaces | 2,001 `class` lines | Not supported | Error `MF3002`. |
| More than 500 relations | 501 `A --> B` lines | Not supported | Error `MF3003`. |
| More than 10,000 attributes and methods | 10,001 members | Not supported | Error `MF3010`. |
| Namespaces nested more than 64 deep | `namespace n0.n1.…n64 {` | Not supported | Error `MF3007`. Each part of a dotted name counts as a level. |
| More than 1,000 namespaces | 1,001 `namespace` blocks | Not supported | Error `MF3008`. A parent made for a dotted name counts. |
