package com.makeramen.merfolk.core

// The info diagram model: preview tier. Port changes line by line to InfoModel.swift.
//
// Mermaid 12.2.0's info database (diagrams/info/infoDb.ts) holds only the version it draws; its
// Langium grammar (packages/parser/src/language/info/info.langium) also reads `showInfo`, `title`,
// `accTitle` and `accDescr`, which the database drops. The model keeps what the grammar read, for
// accessibility, and the version merfolk follows (Merfolk.MERMAID_VERSION), which is what it draws.

/**
 * An info diagram (`info`): the [version] it draws (`v` + version: the Mermaid version merfolk
 * follows, as Mermaid's info database gives its own), whether the source says [showInfo] (Mermaid
 * draws the same either way), the [title], [accTitle] and [accDescr] its grammar read (the last of
 * each; null for none or an empty one), the frontmatter title ([frontmatterTitle]), the source's
 * `themeVariables`, and the [range] of the `info` header, the version's element.
 */
@MerfolkPreview
public class InfoModel internal constructor(
    public val version: String,
    public val range: SourceRange,
    public val showInfo: Boolean = false,
    public val title: String? = null,
    public val accTitle: String? = null,
    public val accDescr: String? = null,
    public val frontmatterTitle: String? = null,
    public val themeVariables: List<ThemeVariable> = emptyList(),
) : DiagramModel {
    /** Info diagrams have no direction. */
    override val direction: FlowDirection? get() = null

    /** Never: an info diagram always draws its version. */
    override val isEmpty: Boolean get() = false

    /** The element id of the version text. */
    public val elementId: String get() = ELEMENT_ID

    /** What the diagram's screen reader label is: `accTitle`, else the `title` statement's, else the frontmatter's. */
    public val accessibilityTitle: String?
        get() = accTitle ?: title ?: frontmatterTitle

    override fun equals(other: Any?): Boolean =
        other is InfoModel && version == other.version && range == other.range && showInfo == other.showInfo &&
            title == other.title && accTitle == other.accTitle && accDescr == other.accDescr &&
            frontmatterTitle == other.frontmatterTitle && themeVariables == other.themeVariables

    override fun hashCode(): Int {
        var result = version.hashCode()
        result = 31 * result + range.hashCode()
        result = 31 * result + showInfo.hashCode()
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + (accTitle?.hashCode() ?: 0)
        result = 31 * result + (accDescr?.hashCode() ?: 0)
        result = 31 * result + (frontmatterTitle?.hashCode() ?: 0)
        result = 31 * result + themeVariables.hashCode()
        return result
    }

    override fun toString(): String = "InfoModel(v$version" + (if (showInfo) ", showInfo" else "") +
        (if (title == null) "" else ", title=$title") + ")"

    internal companion object {
        /** The version text's element id. */
        const val ELEMENT_ID: String = "node:version"
    }
}
