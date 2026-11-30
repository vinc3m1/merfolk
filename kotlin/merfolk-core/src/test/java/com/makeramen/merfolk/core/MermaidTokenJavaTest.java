package com.makeramen.merfolk.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

// The style values from Java, as a Java host writes them: tokens made by name, the constants and the
// palette slots as static members, a style from its constructor and withers, the presets, the open
// values' constants and options with the clock as plain values. It compiles only if Java can reach
// each of them.
class MermaidTokenJavaTest {
    @Test
    void tokensAreMadeByNameAndReachedAsStaticMembers() {
        MermaidToken pie = new MermaidToken("pie1");
        assertEquals("pie1", pie.getName());
        assertEquals("pie1", pie.toString());
        assertEquals(new MermaidToken("primaryColor"), MermaidToken.PRIMARY_COLOR);
        assertEquals("borderColorArray[3]", MermaidToken.borderColor(3).getName());
        assertEquals("bkgColorArray[2]", MermaidToken.clusterFill(2).getName());
    }

    @Test
    void aStyleIsBuiltFromJava() {
        Map<MermaidToken, MermaidColor> colors = new HashMap<>();
        colors.put(MermaidToken.PRIMARY_COLOR, new MermaidColor(0xff336699, 0xff99ccff));
        colors.put(new MermaidToken("pie1"), new MermaidColor(0xffff0000));
        MermaidStyle style = new MermaidStyle()
            .withColorScheme(MermaidColorScheme.DARK)
            .withFont(new MermaidFont.Named("Inter"))
            .withFontSize(16.0)
            .withColors(colors)
            .withSourceStyles(MermaidSourceStyles.THEME_FROM_HOST)
            .withContrast(MermaidContrast.HIGH)
            .withMinFontSize(11.0);
        assertEquals(MermaidSourceStyles.THEME_FROM_HOST, style.getSourceStyles());
        assertEquals(MermaidContrast.HIGH, style.getContrast());
        assertEquals(new MermaidColor(1, 2, 3, 4), new MermaidColor(1, 2, 3, 4));
        assertEquals(new MermaidToken("pie3"), MermaidToken.pie(3));
        assertEquals(MermaidToken.borderColor(2), MermaidToken.gitBranch(2));
        assertEquals(MermaidToken.ACTOR_BKG, new MermaidToken("actorBkg"));
        assertEquals(MermaidColorScheme.DARK, style.getColorScheme());
        assertEquals("named:5:Inter", style.getFont().getKey());
        assertEquals(16.0, style.getFontSize());
        assertEquals(new MermaidColor(0xffff0000, 0xffff0000), style.getColors().get(new MermaidToken("pie1")));
        assertEquals(MermaidStyle.DARK, new MermaidStyle(MermaidColorScheme.DARK));
        assertEquals(MermaidStyle.AUTOMATIC, new MermaidStyle());
        assertNotEquals(MermaidStyle.LIGHT, MermaidStyle.DARK);
        assertEquals(MermaidFont.System.INSTANCE, MermaidStyle.LIGHT.getFont());
    }

    @Test
    void openValuesAndOptionsFromJava() {
        assertEquals("readable", MermaidFit.READABLE.getId());
        assertEquals("asAuthored", MermaidAdaptation.AS_AUTHORED.getId());
        MermaidZoom zoom = new MermaidZoom(MermaidFit.WIDTH);
        assertEquals(MermaidFit.WIDTH, zoom.getFit());
        assertEquals(MermaidZoom.FIXED, zoom.withGestures(MermaidGestures.NONE).withDoubleTap(false));
        assertEquals(MermaidZoom.FIXED, new MermaidZoom(MermaidFit.WIDTH, MermaidZoom.DEFAULT_MIN_TEXT_SIZE, MermaidGestures.NONE, MermaidPan.ONE_FINGER, false));
        assertEquals("panAndZoom", MermaidZoom.INLINE.getGestures().getId());
        assertEquals("twoFingers", MermaidZoom.INLINE.withPan(MermaidPan.TWO_FINGERS).getPan().getId());
        MermaidOptions options = new MermaidOptions(MermaidAdaptation.AS_AUTHORED);
        assertNull(options.getNow());
        assertNull(options.getTimeZoneId());
        MermaidOptions clocked = options.withNow(1715862896789L, "Asia/Tokyo");
        assertEquals(Long.valueOf(1715862896789L), clocked.getNow());
        assertEquals("Asia/Tokyo", clocked.getTimeZoneId());
        assertEquals("Asia/Tokyo", clocked.withNow(0L).getTimeZoneId());
    }
}
