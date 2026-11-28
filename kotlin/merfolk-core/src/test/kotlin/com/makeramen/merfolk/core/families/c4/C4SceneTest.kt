package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

// The C4 diagram scene, where a fixture alone would not say what is wrong. Same cases, in the same
// order, as swift/Tests/MerfolkCoreTests/Families/C4/C4SceneTests.swift.
class C4SceneTest {
    private fun scene(source: String, width: Double?, policy: LayoutPolicy = LayoutPolicy.ADAPTIVE): Scene {
        val model = assertNotNull(Merfolk().parse(source).model)
        val viewport = if (width == null) Viewport.UNBOUNDED else Viewport(WidthClass.of(width))
        return assertNotNull(Merfolk().scene(model, TestTextMeasurer(), viewport = viewport, policy = policy).scene)
    }

    /** Every text op's box, with the element whose group holds it. */
    private fun texts(s: Scene): List<Pair<String, Box>> {
        val out = ArrayList<Pair<String, Box>>()
        for (op in s.ops) {
            when (op) {
                is DrawOp.Group -> for (inner in op.ops) if (inner is DrawOp.Text) out.add(op.elementId to inner.box)
                is DrawOp.Text -> out.add("" to op.box)
                else -> {}
            }
        }
        return out
    }

    private fun crosses(a: Box, b: Box): Boolean = a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height

    private fun inside(a: Box, b: Box): Boolean {
        val e = 1e-9
        return a.x >= b.x - e && a.y >= b.y - e && a.x + a.width <= b.x + b.width + e && a.y + a.height <= b.y + b.height + e
    }

    /** Every text on the canvas; adaptive, each boundary's texts inside its box and no label over another element's text. */
    private fun checkTexts(s: Scene, what: String) {
        val canvas = Box(0.0, 0.0, s.width, s.height)
        val all = texts(s)
        for ((id, b) in all) assertTrue(inside(b, canvas), "$what: a text of '$id' $b is off the ${s.width} × ${s.height} canvas")
        if (s.report.adaptations.isEmpty()) return
        val covered = ArrayList<Pair<String, Box>>()
        for (e in s.elements) {
            if (e.kind == ElementKind.EDGE) continue
            val label = e.labelBounds ?: continue
            covered.add(e.id to label)
            if (e.kind == ElementKind.CLUSTER) {
                val rect = (e.hitShape as HitShape.RoundedRect).box
                assertTrue(inside(label, rect), "$what: the texts of ${e.id} $label reach out of its box $rect")
            }
        }
        val edges = s.elements.filter { it.kind == ElementKind.EDGE }.map { it.id }.toSet()
        for ((id, b) in all) {
            if (id !in edges) continue
            for ((other, label) in covered) assertTrue(!crosses(b, label), "$what: the label of $id $b covers the text of $other $label")
        }
    }

    private val context = """
        C4Context
          title System Context diagram for Internet Banking System
          Enterprise_Boundary(b0, "Bank") {
            Person(customer, "Banking Customer", "A customer of the bank, with personal bank accounts.")
            System(banking, "Internet Banking System", "Allows customers to view their accounts and make payments.")
            SystemDb_Ext(mainframe, "Mainframe Banking System", "Stores the core banking information.")
          }
          System_Ext(mail, "E-mail system", "The internal Microsoft Exchange e-mail system.")
          Rel(customer, banking, "Uses")
          Rel(banking, mainframe, "Reads and writes", "XML/HTTPS")
          Rel(banking, mail, "Sends e-mails", "SMTP")
          Rel_Back(customer, mail, "Sends e-mails to")
          UpdateRelStyle(customer, banking, ${'$'}textColor="blue", ${'$'}lineColor="blue")
    """.trimIndent()

    private val container = """
        C4Container
          title Containers of the Internet Banking System
          Person(customer, "Customer", "A customer of the bank")
          Container_Boundary(c1, "Internet Banking") {
            Container(spa, "Single-Page App", "JavaScript, Angular", "The banking functions in the browser")
            Container(api, "API Application", "Java, Spring MVC", "Banking functions over a JSON API")
            ContainerDb(db, "Database", "SQL Database", "Users, hashed credentials, access logs")
            ContainerQueue(events, "Events", "Kafka", "Account events")
          }
          System_Ext(bank, "Mainframe Banking System", "The core banking information")
          Rel(customer, spa, "Uses", "HTTPS")
          BiRel(spa, api, "Calls", "JSON/HTTPS")
          Rel(api, db, "Reads from and writes to", "JDBC")
          Rel(api, events, "Publishes to")
          Rel(api, bank, "Uses", "XML/HTTPS")
          UpdateLayoutConfig(${'$'}c4ShapeInRow="2", ${'$'}c4BoundaryInRow="1")
    """.trimIndent()

    @Test
    fun onAPhoneNoLabelCoversAnElementsText() {
        // The demo's samples: one column of elements, so most lines cross elements.
        for ((name, source) in listOf("context" to context, "container" to container)) {
            for (width in listOf(320.0, 360.0, 600.0)) {
                val s = scene(source, width)
                assertEquals(listOf(Adaptations.WRAP_ROWS), s.report.adaptations, "$name at $width")
                checkTexts(s, "$name at $width")
            }
        }
    }

    @Test
    fun aBoundaryTextWiderThanItsContentsStaysInItsBox() {
        val source = "C4Context\nSystemQueue_Ext(e0, \"beta\", \"Café\")\n" +
            "Node_R(b1, \"a very long boundary name that should wrap across several lines here\", \"HTTPS/JSON\", " +
            "\"a very long description that should wrap across several lines here\") {\n  SystemDb(e2, \"Orders\")\n}\n"
        for (width in listOf(320.0, 600.0)) checkTexts(scene(source, width), "adaptive at $width")
        // As authored the name is centred on the narrower box, past its left edge: the canvas grows left.
        val authored = scene(source, 360.0, LayoutPolicy.AS_AUTHORED)
        assertEquals(emptyList(), authored.report.adaptations)
        checkTexts(authored, "as authored")
    }

    @Test
    fun aRelBackIsReadTheWayItsArrowPoints() {
        val s = scene(context, null, LayoutPolicy.AS_AUTHORED)
        assertEquals("E-mail system to Banking Customer: Sends e-mails to", s.elements.first { it.id == "rel:3" }.accessibilityLabel)
        assertEquals("Internet Banking System to E-mail system: Sends e-mails [SMTP]", s.elements.first { it.id == "rel:2" }.accessibilityLabel)
    }

    @Test
    fun anOffsetMovesALabelAtMostTheDiagramsSize() {
        val source = "C4Context\nPerson(a, \"Customer\")\nSystem(b, \"Shop\")\nRel(a, b, \"Uses\")\n" +
            "UpdateRelStyle(a, b, ${'$'}offsetX=\"100000000000\", ${'$'}offsetY=\"-100000000000\")\n"
        val plain = scene("C4Context\nPerson(a, \"Customer\")\nSystem(b, \"Shop\")\nRel(a, b, \"Uses\")\n", null, LayoutPolicy.AS_AUTHORED)
        val s = scene(source, null, LayoutPolicy.AS_AUTHORED)
        assertTrue(s.width <= 2.0 * plain.width + 1.0 && s.height <= 2.0 * plain.height + 1.0, "${s.width} × ${s.height} for ${plain.width} × ${plain.height}")
        checkTexts(s, "unbounded")
        for (e in s.elements) assertTrue(inside(e.bounds, Box(0.0, 0.0, s.width, s.height)), "${e.id} ${e.bounds}")
        assertEquals(s.width, Merfolk().estimatedSize(source).width)
        assertEquals(emptyList(), scene(source, 1600.0).report.adaptations)
    }
}
