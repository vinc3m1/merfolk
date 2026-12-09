package com.makeramen.merfolk.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.os.Bundle;
import com.makeramen.merfolk.core.DiagramType;
import com.makeramen.merfolk.core.MermaidBounds;
import com.makeramen.merfolk.core.MermaidDiagram;
import com.makeramen.merfolk.core.MermaidElement;
import com.makeramen.merfolk.core.MermaidRenderException;
import com.makeramen.merfolk.core.MermaidState;
import com.makeramen.merfolk.core.MermaidStyle;
import com.makeramen.merfolk.core.MermaidViewportSnapshot;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

// The diagram's drawing and rendering from Java, as a Java host writes them: the extensions are
// static methods of MermaidDiagrams (and MermaidValues), the core's values are plain classes. It
// compiles only if Java can reach each of them.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 36, qualifiers = "w360dp-h800dp-xhdpi")
public class MermaidDiagramsJavaTest {
    private static final String PIE = "pie\n  accTitle: Pets\n  \"Dogs\" : 3\n  \"Cats\" : 2\n";

    private Context context;
    private ExecutorService worker;

    @Before
    public void setUp() {
        context = Robolectric.buildActivity(Activity.class).setup().get();
        worker = Executors.newSingleThreadExecutor();
    }

    @After
    public void tearDown() {
        worker.shutdownNow();
    }

    /** renderBlocking on a thread of the host's own, as a Java host calls it. */
    private MermaidDiagram render(String source) throws Exception {
        return worker.submit(() -> MermaidDiagrams.renderBlocking(MermaidDiagram.Companion, context, source)).get();
    }

    @Test
    public void renderBlockingAndBitmapBlockingFromJava() throws Exception {
        MermaidDiagram diagram = render(PIE);
        assertEquals(DiagramType.PIE, diagram.getType());
        assertFalse(diagram.isPartial());
        assertEquals("Pets", MermaidDiagrams.getAccessibilityLabel(diagram));
        assertEquals("Pets", MermaidDiagrams.getContentDescription(diagram));
        // The whole diagram at the display density (xhdpi: 2 pixels a dp), then at a scale of 1.
        float density = context.getResources().getDisplayMetrics().density;
        Bitmap bitmap = worker.submit(() -> MermaidDiagrams.bitmapBlocking(diagram, context)).get();
        assertEquals((int) Math.ceil(diagram.getWidth() * density), bitmap.getWidth());
        assertEquals((int) Math.ceil(diagram.getHeight() * density), bitmap.getHeight());
        Bitmap small = worker.submit(() -> MermaidDiagrams.bitmapBlocking(diagram, context, MermaidStyle.LIGHT, false, 1f)).get();
        assertEquals((int) Math.ceil(diagram.getWidth()), small.getWidth());
        assertTrue("something drawn", drawn(small));
        // draw into the host's own canvas.
        Bitmap target = Bitmap.createBitmap(small.getWidth(), small.getHeight(), Bitmap.Config.ARGB_8888);
        MermaidDiagrams.draw(diagram, new Canvas(target), context, MermaidStyle.LIGHT, false);
        assertTrue("drawn into the host's canvas", drawn(target));
    }

    @Test
    public void theCoreValuesFromJava() throws Exception {
        MermaidDiagram diagram = render(PIE);
        MermaidState state = new MermaidState.Ready(diagram);
        assertSame(diagram, state.getDiagram());
        assertSame(diagram, new MermaidState.Failed(java.util.Collections.emptyList(), diagram).getDiagram());
        MermaidElement slice = diagram.getElements().get(0);
        MermaidBounds bounds = slice.getBounds();
        assertEquals(bounds.getLeft() + bounds.getWidth(), bounds.getRight(), 0.0);
        RectF rect = MermaidValues.toRectF(bounds);
        assertEquals((float) bounds.getBottom(), rect.bottom, 0f);
        Bundle saved = MermaidValues.toBundle(new MermaidViewportSnapshot(2.0, 10.0, 20.0));
        assertEquals(new MermaidViewportSnapshot(2.0, 10.0, 20.0), MermaidValues.fromBundle(MermaidViewportSnapshot.Companion, saved));
        assertNotEquals(new MermaidViewportSnapshot(2.0, 10.0, 21.0), MermaidValues.fromBundle(MermaidViewportSnapshot.Companion, saved));
    }

    @Test
    public void aFailedRenderThrowsTheCheckedException() throws Exception {
        try {
            MermaidDiagrams.renderBlocking(MermaidDiagram.Companion, context, "venn-beta\n  set A");
            fail("expected a failure");
        } catch (MermaidRenderException e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("MF1001"));
            assertFalse(e.getFailure().getDiagnostics().isEmpty());
        }
    }

    private static boolean drawn(Bitmap bitmap) {
        for (int y = 0; y < bitmap.getHeight(); y += 2) {
            for (int x = 0; x < bitmap.getWidth(); x += 2) {
                int pixel = bitmap.getPixel(x, y);
                if (Color.alpha(pixel) != 0) return true;
            }
        }
        return false;
    }
}
