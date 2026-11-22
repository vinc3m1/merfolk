package com.makeramen.merfolk.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

// The C4 diagram scene, where a fixture alone would not say what is wrong. Same cases, in the same
// order, as swift/Tests/MerfolkCoreTests/C4SceneTests.swift.
class C4SceneTest {
    private fun scene(source: String, width: Double?, policy: LayoutPolicy = LayoutPolicy.ADAPTIVE): Scene {
        val model = assertNotNull(Merfolk().parse(source).model)
        val viewport = if (width == null) Viewport.UNBOUNDED else Viewport(WidthClass.of(width))
        return assertNotNull(Merfolk().scene(model, TestTextMeasurer(), viewport = viewport, policy = policy).scene)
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

    @Test
    fun aRelBackIsReadTheWayItsArrowPoints() {
        val s = scene(context, null, LayoutPolicy.AS_AUTHORED)
        assertEquals("E-mail system to Banking Customer: Sends e-mails to", s.elements.first { it.id == "rel:3" }.accessibilityLabel)
        assertEquals("Internet Banking System to E-mail system: Sends e-mails [SMTP]", s.elements.first { it.id == "rel:2" }.accessibilityLabel)
    }
}
