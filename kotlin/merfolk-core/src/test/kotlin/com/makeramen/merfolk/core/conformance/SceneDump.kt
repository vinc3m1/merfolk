package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.LayoutPolicy
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.ParseMode
import com.makeramen.merfolk.core.Planner
import com.makeramen.merfolk.core.SceneBuilder
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.Theme
import com.makeramen.merfolk.core.Viewport
import com.makeramen.merfolk.core.WidthClass
import java.io.File

// The scene viewer's back end (tools/fixture-diff, `view --source`): any Mermaid source through the
// Kotlin core as the conformance runner draws a fixture (the lenient model, the test measurer,
// neo-lite), written as `scene.json` and, for a flowchart, `layout.json`. Test code, never published.
//
//   ./gradlew -q :merfolk-core:sceneDump -Pscene.source=FILE -Pscene.out=FILE [-Pscene.width=N]
//       [-Pscene.policy=adaptive|asAuthored|transcript] [-Pscene.now=MILLIS]
//
// (relative paths from the repo root; in main's own arguments an empty or `none` width, policy or now is unset).
// With no width the scene is the fixture's `scene.json` (unbounded, as authored); with a width it is
// what `adapt.json` draws for a case of that width (the policy defaults to adaptive). The output is
// `{"diagnostics": {"strict", "lenient"}, "scene" | null, "layout" | null, "error" | null}`.

internal object SceneDump {
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size < 2) {
            System.err.println("usage: SceneDump <source.mmd> <out.json> [width|none] [adaptive|asAuthored|transcript] [nowMillis]")
            kotlin.system.exitProcess(2)
        }
        val source = File(args[0]).readText(Charsets.UTF_8)
        val width = args.getOrNull(2)?.takeIf { it != "none" && it.isNotEmpty() }?.toDouble()
        val policy = when (args.getOrNull(3)?.takeIf { it.isNotEmpty() }) {
            null -> if (width == null) LayoutPolicy.AS_AUTHORED else LayoutPolicy.ADAPTIVE
            "adaptive" -> LayoutPolicy.ADAPTIVE
            "asAuthored" -> LayoutPolicy.AS_AUTHORED
            "transcript" -> LayoutPolicy.TRANSCRIPT
            else -> throw IllegalArgumentException("policy must be adaptive, asAuthored or transcript")
        }
        val now = args.getOrNull(4)?.takeIf { it.isNotEmpty() }?.toLong()?.toDouble()
        File(args[1]).writeText(Json.write(dump(source, width, policy, now)), Charsets.UTF_8)
    }

    fun dump(source: String, width: Double?, policy: LayoutPolicy, now: Double?): JsonValue {
        val merfolk = Merfolk()
        val strict = merfolk.parse(source, ParseMode.STRICT)
        val lenient = merfolk.parse(source, ParseMode.LENIENT)
        val out = LinkedHashMap<String, JsonValue>()
        out["diagnostics"] = JsonObject(
            mapOf("strict" to Fixtures.diagnosticsJson(strict.diagnostics), "lenient" to Fixtures.diagnosticsJson(lenient.diagnostics)),
        )
        out["scene"] = JsonNull
        out["layout"] = JsonNull
        out["error"] = JsonNull
        val model = lenient.model
        if (model == null) {
            out["error"] = JsonString("no model: the source does not parse")
            return JsonObject(out)
        }
        val viewport = if (width == null) Viewport.UNBOUNDED else Viewport(WidthClass.of(width))
        try {
            if (model is FlowchartModel) {
                val outcome = Planner(Theme.NEO_LITE).run(model, TestTextMeasurer(), viewport = viewport, policy = policy)
                val planned = outcome.planned
                if (planned == null) {
                    out["error"] = JsonString("layout failed: ${outcome.error}")
                } else {
                    out["layout"] = SceneJson.layout(planned)
                    out["scene"] = SceneJson.scene(SceneBuilder.build(planned, Theme.NEO_LITE))
                }
            } else {
                val result = merfolk.scene(model, TestTextMeasurer(), viewport = viewport, policy = policy, now = now)
                val scene = result.scene
                if (scene == null) {
                    out["error"] = JsonString("no scene")
                    out["sceneDiagnostics"] = Fixtures.diagnosticsJson(result.diagnostics)
                } else {
                    out["scene"] = SceneJson.scene(scene)
                }
            }
        } catch (e: Exception) {
            out["error"] = JsonString(e.toString())
        }
        return JsonObject(out)
    }
}
