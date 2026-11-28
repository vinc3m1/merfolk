package com.makeramen.merfolk.core.conformance

import com.makeramen.merfolk.core.FlowchartModel
import com.makeramen.merfolk.core.Limits
import com.makeramen.merfolk.core.Merfolk
import com.makeramen.merfolk.core.Scene
import com.makeramen.merfolk.core.SceneBuilder
import com.makeramen.merfolk.core.TestTextMeasurer
import com.makeramen.merfolk.core.Theme
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The cross-language differential's Kotlin side (tools/xfuzz/README.md): runs every input in
 * `<dir>/inputs/<id>/` (`source.mmd`, `steps.json`, `viewports.json`, `input.json`) through every stage
 * the conformance runner has, serialised with the corpus's canonical writer, so the Swift side's must be
 * byte-identical. By default it writes `<dir>/kotlin.tsv`: `id<TAB>stage<TAB>digest` per line, sorted, the
 * digest the first 16 hex digits of the SHA-256 of the stage's canonical JSON. With `--full` it writes
 * `<dir>/kotlin/<id>.json` instead, every stage in full, to see what differs. Errors a stage throws go to
 * `<dir>/kotlin/<id>.errors.txt` (not compared) and stand in the JSON as `{"error": "<stage> failed"}`.
 *
 * Port changes line by line to swift/Tests/MerfolkCoreTests/Conformance/DifferentialTests.swift.
 */
object DifferentialDump {
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size == 1 || (args.size == 2 && args[1] == "--full")) { "usage: DifferentialDump <dir> [--full]" }
        val dir = File(args[0])
        val full = args.size == 2
        val ids = (File(dir, "inputs").listFiles() ?: emptyArray()).filter { it.isDirectory }.map { it.name }.sorted()
        val out = File(dir, Fixtures.LANGUAGE)
        out.mkdirs()
        val started = System.nanoTime()
        // 512 KB: the stack of an iOS secondary thread, as the fuzzers use.
        val threads = ThreadFactory { r -> Thread(null, r, "xfuzz", 512L * 1024).apply { isDaemon = true } }
        val pool = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors(), threads)
        val failed = AtomicInteger()
        val digests = arrayOfNulls<String>(ids.size)
        for ((i, id) in ids.withIndex()) {
            pool.execute {
                val errors = StringBuilder()
                val json = outputs(File(File(dir, "inputs"), id), errors) as JsonObject
                if (full) {
                    File(out, "$id.json").writeText(Json.write(json), Charsets.UTF_8)
                } else {
                    val lines = StringBuilder()
                    for (stage in json.members.keys.sorted()) {
                        lines.append(id).append('\t').append(stage).append('\t').append(digest(Json.write(json.members.getValue(stage)))).append('\n')
                    }
                    digests[i] = lines.toString()
                }
                val errorFile = File(out, "$id.errors.txt")
                if (errors.isNotEmpty()) {
                    failed.incrementAndGet()
                    errorFile.writeText(errors.toString(), Charsets.UTF_8)
                } else {
                    errorFile.delete()
                }
            }
        }
        pool.shutdown()
        pool.awaitTermination(1, TimeUnit.DAYS)
        // An input whose worker died (out of memory) has a line that cannot match, so it shows as a divergence.
        if (!full) File(dir, "${Fixtures.LANGUAGE}.tsv").writeText(ids.indices.joinToString("") { digests[it] ?: "${ids[it]}\tdump\tfailed\n" }, Charsets.UTF_8)
        val seconds = (System.nanoTime() - started) / 1e9
        println("xfuzz dump (${Fixtures.LANGUAGE}): ${ids.size} inputs in ${"%.1f".format(seconds)} s, ${failed.get()} with a stage error")
    }

    /** The first 16 hex digits of the SHA-256 of [text]'s UTF-8 bytes. */
    fun digest(text: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder()
        for (k in 0 until 8) sb.append("%02x".format(bytes[k].toInt() and 0xff))
        return sb.toString()
    }

    /** Every stage's output for the input in [inputDir], as one object keyed by stage. */
    internal fun outputs(inputDir: File, errors: StringBuilder): JsonValue {
        val meta = Json.parse(File(inputDir, "input.json").readText(Charsets.UTF_8)) as JsonObject
        val now = (meta.members["now"] as? JsonNumber)?.token?.toLong()?.toDouble()
        val fixture = Fixtures.Fixture(inputDir.name, inputDir, emptyList(), emptyList(), null, null, Limits(), emptyMap(), now)
        val result = LinkedHashMap<String, JsonValue>()
        fun stage(name: String) {
            result[name] = try {
                Fixtures.produce(fixture, name)
            } catch (e: Throwable) {
                if (e is VirtualMachineError && e !is StackOverflowError) throw e
                errors.append(name).append(": ").append(e.toString()).append('\n')
                JsonObject(mapOf("error" to JsonString("$name failed")))
            }
        }
        stage("diagnostics")
        stage("model")
        stage("estimate")
        stage("stream")
        val model = try {
            Fixtures.parseSource(fixture).lenient.model
        } catch (e: Throwable) {
            errors.append("parse: ").append(e.toString()).append('\n')
            null
        }
        if (model != null) {
            stage("sceneDiagnostics")
            if (model is FlowchartModel) stage("layout")
            val scene = try {
                if (model is FlowchartModel) {
                    SceneBuilder.build(Fixtures.plan(fixture), Theme.NEO_LITE)
                } else {
                    Merfolk(fixture.limits).scene(model, TestTextMeasurer(), now = fixture.now).scene
                }
            } catch (e: Throwable) {
                errors.append("scene: ").append(e.toString()).append('\n')
                null
            }
            if (scene != null) {
                stage("scene")
                result["hits"] = hits(scene)
            }
            stage("adapt")
        }
        return JsonObject(result)
    }

    /** What a tap hits: at each element's bounds centre, exactly and within 8 points, and on a 6 by 6 grid. */
    internal fun hits(scene: Scene): JsonValue {
        fun id(s: String?): JsonValue = if (s == null) JsonNull else JsonString(s)
        val centres = ArrayList<JsonValue>()
        for (e in scene.elements) {
            val x = e.bounds.x + e.bounds.width / 2.0
            val y = e.bounds.y + e.bounds.height / 2.0
            centres.add(JsonArray(listOf(id(scene.hitTest(x, y, 0.0)), id(scene.hitTest(x, y, 8.0)))))
        }
        val grid = ArrayList<JsonValue>()
        for (j in 0 until 6) {
            for (i in 0 until 6) {
                grid.add(id(scene.hitTest(scene.width * (i + 0.5) / 6.0, scene.height * (j + 0.5) / 6.0, 4.0)))
            }
        }
        return JsonObject(mapOf("centres" to JsonArray(centres), "grid" to JsonArray(grid)))
    }
}
