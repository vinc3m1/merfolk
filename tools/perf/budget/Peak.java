// Runs one input of a probe bundle (tools/perf/budget/inputs.py) in a process of its own, for
// docs/design/2026-12-01-render-limits.md, section "Sizing the budget":
//
//  - peak (the default): the Kotlin render-limits probe's stages once (Budget.probe, one timed round,
//    quick), so memory.py can find the smallest Java heap (-Xmx) it completes in: the peak of what a
//    render keeps alive, on the JVM or on Android's runtime. The lenient parse, then the as-authored
//    and the adaptive scene, each on its own Control at the views' budget, with the model kept alive
//    across the scenes, as a view keeps it. No Scale inputs, unlike the probe.
//  - cold: one view render as a fresh process's first (the lenient parse and the adaptive scene at
//    390 points, on one Control at the views' budget), then the same again: the thread CPU time and
//    wall time of each. On Android's runtime with its JIT on, the first is a first render before
//    merfolk's code is compiled; the interpreter (-Xint) gives the worst case, the probe's compiled
//    runs the best.
//
//   javac -cp <core classes>:<bench classes>:<kotlin-stdlib.jar> -d <dir> tools/perf/budget/Peak.java
//   java -Xmx64m -XX:+UseSerialGC -cp <dir>:<same> Peak <bundle.tsv> <line>       (exit 0: fits, 3: out of memory)
//   java -cp <dir>:<same> Peak <bundle.tsv> <line> cold                            (prints units, cpu and wall ns, twice)

import com.makeramen.merfolk.core.Control;
import com.makeramen.merfolk.core.DiagramModel;
import com.makeramen.merfolk.core.LayoutPolicy;
import com.makeramen.merfolk.core.Merfolk;
import com.makeramen.merfolk.core.ParseMode;
import com.makeramen.merfolk.core.TestTextMeasurer;
import com.makeramen.merfolk.core.Theme;
import com.makeramen.merfolk.core.Viewport;
import com.makeramen.merfolk.core.WidthClass;
import com.makeramen.merfolk.core.bench.Budget;
import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.InputStreamReader;

public class Peak {
    public static void main(String[] args) throws Exception {
        // java.io, not java.nio.file, which Android has only from API 26.
        String line = null;
        int want = Integer.parseInt(args[1]);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(args[0]), "UTF-8"))) {
            for (int i = 0; i <= want; i++) line = r.readLine();
        }
        String[] cols = line.split("\t", 3);
        Budget.Input input = new Budget.Input(cols[0], Budget.INSTANCE.unescape(cols[1]), Budget.INSTANCE.unescape(cols[2]));
        line = null;
        cols = null;
        if (args.length > 2 && args[2].equals("cold")) {
            Merfolk merfolk = new Merfolk();
            Viewport phone = new Viewport(WidthClass.Companion.of(390.0), Viewport.DEFAULT_MIN_TEXT_SIZE, false);
            for (int round = 0; round < 2; round++) {
                long c0 = Budget.INSTANCE.cpuNow();
                long t0 = System.nanoTime();
                Control control = new Control(Budget.VIEW_BUDGET, null);
                DiagramModel model = merfolk.parse(input.getSource(), ParseMode.LENIENT, control).getModel();
                int ops = 0;
                if (model != null) {
                    com.makeramen.merfolk.core.Scene scene = merfolk.scene(model, new TestTextMeasurer(), Theme.Companion.getNEO_LITE(), control,
                        phone, LayoutPolicy.ADAPTIVE, null, null).getScene();
                    ops = scene == null ? 0 : scene.getOps().size();
                }
                long t1 = System.nanoTime();
                long c1 = Budget.INSTANCE.cpuNow();
                System.out.println((round == 0 ? "first" : "second") + "\t" + control.getWorkUsed() + "\t" + (c1 - c0) + "\t" + (t1 - t0) + "\t" + ops);
            }
            return;
        }
        // A ballast of 16 MB kept alive throughout: HotSpot raises an -Xmx under 8 MB to 8 MB, so without
        // it every render needing less would look the same (on macOS arm64 it also sizes the heap in 8 MB
        // steps; ART does not). memory.py subtracts a trivial input's need.
        byte[] ballast = new byte[16 << 20];
        try {
            Budget.Stage[] stages = Budget.INSTANCE.probe(input, 1, true);
            // The units of a view render: the parse and the larger of its two scenes.
            long render = stages[0].getUnits() + Math.max(stages[1].getUnits(), stages[2].getUnits());
            System.out.println("ok\t" + render + "\t" + ballast.length);
        } catch (OutOfMemoryError e) {
            System.out.println("oom");
            System.exit(3);
        }
    }
}
