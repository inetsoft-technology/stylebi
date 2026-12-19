package inetsoft.uql.viewsheet.internal;

import inetsoft.graph.aesthetic.BluesColorFrame;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.aesthetic.TealColorFrame;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.sree.SreeEnv;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.graph.aesthetic.ColorPalettes;
import inetsoft.util.css.CSSDictionary;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSChartPaletteDefaultsTest {
   @AfterEach
   void reset() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
      VSChartPaletteDefaults.clearMemo();
      CSSDictionary.resetDictionaryCache();
   }

   @Test
   void gateOffReturnsFalseAndLeavesPaletteUntouched() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      assertFalse(VizContext.ofGate().modern);

      CategoricalColorFrame frame = new CategoricalColorFrame();
      VSChartPaletteDefaults.applyModernPalette(frame, VizContext.ofGate());
      // gate off => still the legacy head color
      assertEquals(CategoricalColorFrame.COLOR_PALETTE.get(0), frame.getColor(0));
   }

   @Test
   void gateOnSwapsToModernHeadAndDerivedTail() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      assertTrue(VizContext.ofGate().modern);

      Color[] modern = VSChartPaletteDefaults.modernPalette();
      assertEquals(40, modern.length, "8 modern + 32 derived tail = 40");
      assertEquals(new Color(0x0490FF), modern[0]);
      assertEquals(new Color(0x8ED604), modern[7]);
      // index 9+ is now derived from the head, not taken from the legacy list
      assertEquals(new Color(0x00788A), modern[8]);
      assertEquals(new Color(0x9F35A1), modern[39]);

      CategoricalColorFrame frame = new CategoricalColorFrame();
      VSChartPaletteDefaults.applyModernPalette(frame, VizContext.ofGate());
      assertEquals(new Color(0x0490FF), frame.getColor(0));
      assertEquals(new Color(0xFF5A35), frame.getColor(1));
   }

   // Regression: the value-based render path (getColor(Object)) resolves through the cached
   // unusedColors list, which is built lazily from defaultColors. If the frame was already used
   // (cache warm) before the palette swap, the swap must still take effect — setDefaultColors must
   // invalidate the cache. Without that, marks render the stale legacy palette while the color
   // dropdown (which reads defaultColors directly) shows modern.
   @Test
   void swapTakesEffectOnValuePathEvenWhenCacheAlreadyWarm() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");

      CategoricalColorFrame warmed = new CategoricalColorFrame();
      warmed.init("A", "B", "C");
      warmed.getColor("A");                       // warm the unusedColors cache from legacy
      VSChartPaletteDefaults.applyModernPalette(warmed, VizContext.ofGate());

      CategoricalColorFrame fresh = new CategoricalColorFrame();
      fresh.init("A", "B", "C");
      VSChartPaletteDefaults.applyModernPalette(fresh, VizContext.ofGate());   // never warmed

      // a warmed-then-swapped frame must render identically to a fresh-swapped frame — i.e. the
      // stale cache did not poison the render. Both go through the same brightness processing.
      assertEquals(fresh.getColor("A"), warmed.getColor("A"));
      assertEquals(fresh.getColor("B"), warmed.getColor("B"));
   }

   @Test
   void darkPaletteSwapsToDarkHeadAndDerivedTail() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      SreeEnv.setProperty("viewsheet.darkMode", "true");

      Color[] dark = VSChartPaletteDefaults.darkPalette();
      assertEquals(40, dark.length, "8 dark + 32 derived tail = 40");
      assertEquals(new Color(0x4FA5FF), dark[0]);
      assertEquals(new Color(0x9FEB28), dark[7]);
      assertEquals(new Color(0x008FA4), dark[8]);
      assertEquals(new Color(0xB352B4), dark[39]);

      CategoricalColorFrame frame = new CategoricalColorFrame();
      VSChartPaletteDefaults.applyModernPalette(frame, VizContext.ofGate());
      assertEquals(new Color(0x4FA5FF), frame.getColor(0));
      assertEquals(new Color(0xFF8367), frame.getColor(1));
   }

   @Test
   void darkInertWithoutModern() {
      // dark set but modern off => palette untouched (legacy head)
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      SreeEnv.setProperty("viewsheet.darkMode", "true");
      CategoricalColorFrame frame = new CategoricalColorFrame();
      VSChartPaletteDefaults.applyModernPalette(frame, VizContext.ofGate());
      assertEquals(CategoricalColorFrame.COLOR_PALETTE.get(0), frame.getColor(0));
   }

   @Test
   void spliceJoinsHeadAndTail() {
      Color[] head = { new Color(0x010203), new Color(0x040506) };
      Color[] tail = { new Color(0x070809) };
      Color[] result = VSChartPaletteDefaults.splice(head, tail);

      assertEquals(3, result.length);
      assertEquals(new Color(0x010203), result[0]);
      assertEquals(new Color(0x040506), result[1]);
      assertEquals(new Color(0x070809), result[2]);
   }

   @Test
   void fromFrameCopiesCompletePalette() {
      CategoricalColorFrame frame = new CategoricalColorFrame();
      Color[] declared = new Color[40];
      Arrays.fill(declared, new Color(0x123456));
      frame.setDefaultColors(declared);

      Color[] result = VSChartPaletteDefaults.fromFrame(frame, FALLBACK_FIXTURE);

      assertEquals(40, result.length);
      assertEquals(new Color(0x123456), result[0]);
      assertEquals(new Color(0x123456), result[39]);
   }

   @Test
   void fromFrameFallsBackWhenFrameIsNull() {
      Color[] result = VSChartPaletteDefaults.fromFrame(null, FALLBACK_FIXTURE);
      assertArrayEquals(FALLBACK_FIXTURE, result);
   }

   @Test
   void fromFrameFallsBackWhenPaletteIsShort() {
      CategoricalColorFrame frame = new CategoricalColorFrame();
      frame.setDefaultColors(new Color[] { new Color(0x111111), new Color(0x222222) });

      Color[] result = VSChartPaletteDefaults.fromFrame(frame, FALLBACK_FIXTURE);

      assertArrayEquals(FALLBACK_FIXTURE, result);
   }

   // A format.css declaring only indices 1-8 and 40 yields a 40-length array with null holes.
   // A null reaching Graphics.setColor would NPE mid-render, so this must fall back wholesale.
   @Test
   void fromFrameFallsBackWhenPaletteHasNullHole() {
      CategoricalColorFrame frame = new CategoricalColorFrame();
      Color[] declared = new Color[40];
      Arrays.fill(declared, new Color(0x123456));
      declared[11] = null;
      frame.setDefaultColors(declared);

      Color[] result = VSChartPaletteDefaults.fromFrame(frame, FALLBACK_FIXTURE);

      assertArrayEquals(FALLBACK_FIXTURE, result);
   }

   // fromFrame's javadoc calls the clone load-bearing - the fallback is a shared static constant,
   // so handing it out by reference would let one caller's mutation corrupt every other caller's
   // fallback. assertArrayEquals alone would pass with or without the clone; this is what would
   // actually catch its removal.
   @Test
   void fromFrameFallbackIsNotTheSameArrayAsTheFallbackItWasHanded() {
      CategoricalColorFrame shortFrame = new CategoricalColorFrame();
      shortFrame.setDefaultColors(new Color[] { new Color(0x111111), new Color(0x222222) });

      CategoricalColorFrame holedFrame = new CategoricalColorFrame();
      Color[] declared = new Color[40];
      Arrays.fill(declared, new Color(0x123456));
      declared[11] = null;
      holedFrame.setDefaultColors(declared);

      assertNotSame(FALLBACK_FIXTURE, VSChartPaletteDefaults.fromFrame(null, FALLBACK_FIXTURE));
      assertNotSame(FALLBACK_FIXTURE,
                    VSChartPaletteDefaults.fromFrame(shortFrame, FALLBACK_FIXTURE));
      assertNotSame(FALLBACK_FIXTURE,
                    VSChartPaletteDefaults.fromFrame(holedFrame, FALLBACK_FIXTURE));
   }

   private static final Color[] FALLBACK_FIXTURE = fallbackFixture();

   private static Color[] fallbackFixture() {
      Color[] colors = new Color[40];
      colors[0] = new Color(0x0490FF);
      colors[1] = new Color(0xFF5A35);

      for(int i = 2; i < colors.length; i++) {
         colors[i] = new Color(0x100000 + i);
      }

      return colors;
   }

   @Test
   void modernPaletteResolvesFromCss() {
      Color[] modern = VSChartPaletteDefaults.modernPalette();

      assertEquals(40, modern.length);
      assertEquals(new Color(0x0490FF), modern[0]);
      assertEquals(new Color(0x8ED604), modern[7]);
      assertEquals(new Color(0x00788A), modern[8]);
      assertEquals(new Color(0x9F35A1), modern[39]);
   }

   @Test
   void darkPaletteResolvesFromCss() {
      Color[] dark = VSChartPaletteDefaults.darkPalette();

      assertEquals(40, dark.length);
      assertEquals(new Color(0x4FA5FF), dark[0]);
      assertEquals(new Color(0x9FEB28), dark[7]);
      assertEquals(new Color(0x008FA4), dark[8]);
   }

   // The memo must not hand out a shared array, or one caller mutating it would corrupt every
   // subsequent chart in the org.
   @Test
   void resolvedPaletteIsACopy() {
      Color[] first = VSChartPaletteDefaults.modernPalette();
      first[0] = Color.MAGENTA;

      Color[] second = VSChartPaletteDefaults.modernPalette();

      assertEquals(new Color(0x0490FF), second[0]);
   }

   @Test
   void activePaletteFollowsDarkMode() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      assertEquals(new Color(0x0490FF), VSChartPaletteDefaults.activePalette(VizContext.ofGate())[0]);

      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertEquals(new Color(0x4FA5FF), VSChartPaletteDefaults.activePalette(VizContext.ofGate())[0]);
   }

   @Test
   void pickerPaletteIsLegacyWhenGateOff() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");

      Color[] picker = VSChartPaletteDefaults.pickerPalette(VizContext.ofGate());

      assertEquals(40, picker.length);
      assertEquals(CategoricalColorFrame.COLOR_PALETTE.get(0), picker[0]);
      assertEquals(CategoricalColorFrame.COLOR_PALETTE.get(39), picker[39]);
   }

   @Test
   void pickerPaletteFollowsGateAndDarkMode() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      assertEquals(new Color(0x0490FF), VSChartPaletteDefaults.pickerPalette(VizContext.ofGate())[0]);

      SreeEnv.setProperty("viewsheet.darkMode", "true");
      assertEquals(new Color(0x4FA5FF), VSChartPaletteDefaults.pickerPalette(VizContext.ofGate())[0]);
   }

   @Test
   void seedPaletteIsTotalAcrossTheMark() {
      assertEquals(VSChartPaletteDefaults.modernPalette()[0],
                   VSChartPaletteDefaults.seedPalette(VizContext.of(VizMark.MODERN_LIGHT))[0],
                   "a marked context seeds the modern palette");
      assertEquals(VSChartPaletteDefaults.legacyPalette()[0],
                   VSChartPaletteDefaults.seedPalette(VizContext.of((VizMark) null))[0],
                   "an unmarked context seeds the classic legacy palette");
   }

   // Repeated calls with unchanged CSS must resolve to the same colors every time, but resolve()
   // clones on both a memo hit and a miss, so no caller can ever mutate the shared cached entry.
   @Test
   void repeatedResolveReturnsEqualButDistinctArrays() {
      Color[] first = VSChartPaletteDefaults.modernPalette();
      Color[] second = VSChartPaletteDefaults.modernPalette();

      assertArrayEquals(first, second);
      assertNotSame(first, second, "resolve() must clone on every call, even a memo hit");
   }

   // Reflects into VSChartPaletteDefaults' own memo field only - not CSSDictionary's - to prove
   // clearMemo() actually discards the cached entry rather than being a no-op. A colors-only
   // assertion could pass either way, since defaults.css and the fallback agree on every value.
   //
   // A companion case - an unchanged memo stamp resolves from the memo while a bumped CSS
   // timestamp forces a genuine re-resolve without calling clearMemo() - is not covered here.
   // CSSDictionary.getOrgScopedCSSLastModified throttles to a 10-second real-clock window via its
   // private ORG_LAST_CHECK/ORG_LAST_MODIFIED maps, and resetDictionaryCache() does not clear
   // them, so observing a stamp change would require either a sleep past that window or reflecting
   // into those private statics - both out of bounds here.
   @Test
   void clearMemoDiscardsTheCachedEntry() throws Exception {
      VSChartPaletteDefaults.modernPalette();

      Field memoField = VSChartPaletteDefaults.class.getDeclaredField("MEMO");
      memoField.setAccessible(true);
      Map<?, ?> memo = (Map<?, ?>) memoField.get(null);
      assertFalse(memo.isEmpty(), "a resolve() call must populate the memo");

      VSChartPaletteDefaults.clearMemo();
      assertTrue(memo.isEmpty(), "clearMemo() must discard every cached entry");

      Color[] resolved = VSChartPaletteDefaults.modernPalette();
      assertFalse(memo.isEmpty(), "the next resolve() call must repopulate the memo");
      assertEquals(new Color(0x0490FF), resolved[0]);
   }

   // Guards against defaults.css and the Java fallback drifting apart.
   @Test
   void cssMatchesTheJavaFallback() throws Exception {
      assertPaletteMatches("MODERN_FALLBACK", "Modern");
      assertPaletteMatches("DARK_FALLBACK", "Modern Dark");
   }

   private void assertPaletteMatches(String fieldName, String paletteName) throws Exception {
      Field field = VSChartPaletteDefaults.class.getDeclaredField(fieldName);
      field.setAccessible(true);
      Color[] fallback = (Color[]) field.get(null);
      CategoricalColorFrame css = ColorPalettes.getPalette(paletteName);

      assertEquals(40, fallback.length, fieldName + " must declare all forty slots");

      for(int i = 0; i < fallback.length; i++) {
         assertEquals(fallback[i], css.getDefaultColor(i),
                      paletteName + " index " + (i + 1) + " must match " + fieldName);
      }
   }

   @Test
   void hiddenNamesAreEmptyForAClassicChart() {
      assertTrue(VSChartPaletteDefaults.hiddenPaletteNames(VizContext.of((VizMark) null)).isEmpty(),
                 "a classic chart keeps every palette it has today");
   }

   @Test
   void hiddenNamesAreTheNineRampsForAModernChart() {
      Set<String> hidden = VSChartPaletteDefaults.hiddenPaletteNames(VizContext.of(VizMark.MODERN_LIGHT));

      assertEquals(Set.of("Pastel", "Heat 8", "Heat 16", "Heat 24",
                          "Blue", "Green", "Red", "Orange", "Gray"), hidden);
   }

   @Test
   void hiddenNamesAreTheSameUnderADarkMark() {
      assertEquals(VSChartPaletteDefaults.hiddenPaletteNames(VizContext.of(VizMark.MODERN_LIGHT)),
                   VSChartPaletteDefaults.hiddenPaletteNames(VizContext.of(VizMark.MODERN_DARK)),
                   "dark is a modifier of modern, not a different palette set");
   }

   // The five kept names must never appear in the hidden set.
   @Test
   void hiddenNamesNeverCoverTheKeptFive() {
      Set<String> hidden = VSChartPaletteDefaults.hiddenPaletteNames(VizContext.of(VizMark.MODERN_LIGHT));

      for(String kept : new String[]{ "Default", "Soft", "Modern", "Modern Dark", "Contrast" }) {
         assertFalse(hidden.contains(kept), kept + " must stay offered to a modern chart");
      }
   }

   @Test
   void hiddenNamesFollowTheGateWhenThereIsNoAssembly() {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      assertTrue(VSChartPaletteDefaults.hiddenPaletteNames(VizContext.ofGate()).isEmpty());

      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      assertEquals(9, VSChartPaletteDefaults.hiddenPaletteNames(VizContext.ofGate()).size());
   }

   @Test
   void authoredCompanionWinsOverDerivation() {
      CategoricalColorFrame modern = ColorPalettes.getPalette("Modern");
      // slot 6 is the one authored value the rule does not reproduce - a deliberate hand-tune,
      // so it proves the authored layer is consulted first
      assertEquals(new Color(0xFFE7C7),
                   VSChartPaletteDefaults.companionColor(modern, "Modern", 5, false));
   }

   @Test
   void anUnnamedFrameStillGetsDerivedCompanions() {
      CategoricalColorFrame frame = new CategoricalColorFrame();
      frame.setDefaultColor(0, new Color(0x0490FF));
      assertEquals(new Color(0x97BEEB),
                   VSChartPaletteDefaults.companionColor(frame, null, 0, false));
   }

   @Test
   void anIndexBeyondTheAuthoredPaletteFallsThroughToDerivation() {
      CategoricalColorFrame modern = ColorPalettes.getPalette("Modern");
      // Modern-soft declares 8; Modern declares 40, so slot 9 must derive
      assertNotNull(VSChartPaletteDefaults.companionColor(modern, "Modern", 8, false));
   }

   @Test
   void authoredCompanionsAgreeWithTheRuleExceptTheHandTunedSlot() {
      // the drift guard: authored hexes ARE the rule's output, so the two cannot silently
      // diverge. Light slot 6 (Amber) is exempt - its rule target is outside sRGB and the
      // designer lowered lightness as well as chroma. An exemption list of one is the point.
      assertCompanionsAgree("Modern", false, 5);
      assertCompanionsAgree("Modern Dark", true, -1);
   }

   private void assertCompanionsAgree(String name, boolean dark, int exemptIndex) {
      CategoricalColorFrame base = ColorPalettes.getPalette(name);
      CategoricalColorFrame authored = ColorPalettes.getCompanionPalette(name);

      for(int i = 0; i < authored.getColorCount(); i++) {
         if(i == exemptIndex) {
            continue;
         }

         assertEquals(base.getCompanionColor(i, dark), authored.getDefaultColor(i),
                      name + " index " + (i + 1) + " must equal the rule's output");
      }
   }

   @Test
   void modernChartsSeedTealAndClassicChartsSeedBlues() {
      assertInstanceOf(TealColorFrame.class,
                       VSChartPaletteDefaults.defaultLinearFrame(VizContext.of(VizMark.MODERN_LIGHT)));
      assertInstanceOf(TealColorFrame.class,
                       VSChartPaletteDefaults.defaultLinearFrame(VizContext.of(VizMark.MODERN_DARK)));
      assertInstanceOf(BluesColorFrame.class,
                       VSChartPaletteDefaults.defaultLinearFrame(VizContext.LEGACY));
      // not LEGACY, but still not modern: an unmarked assembly builds a fresh non-modern context,
      // so a resolver that identity-compares against the LEGACY singleton would wrongly seed Teal
      assertInstanceOf(BluesColorFrame.class,
                       VSChartPaletteDefaults.defaultLinearFrame(VizContext.of((VizMark) null)));
   }

   @Test
   void aNullContextSeedsTheLegacyRamp() {
      assertInstanceOf(BluesColorFrame.class, VSChartPaletteDefaults.defaultLinearFrame(null));
   }

   @Test
   void aClassicChartHidesNoRamps() {
      assertTrue(VSChartPaletteDefaults.hiddenLinearFrames(VizContext.LEGACY).isEmpty());
   }

   @Test
   void aModernChartHidesTheLegacyFamiliesOnly() {
      Set<String> hidden = VSChartPaletteDefaults.hiddenLinearFrames(VizContext.of(VizMark.MODERN_LIGHT));

      assertEquals(28, hidden.size(), "six single hue, nine diverging, twelve multi-hue, and Heat");

      // the single-hue family, succeeded by Amber and Teal
      assertTrue(hidden.containsAll(Set.of("BluesColorModel", "GreensColorModel", "GreysColorModel",
                                           "OrangesColorModel", "PurplesColorModel", "RedsColorModel")));
      // the diverging family, succeeded by Variance
      assertTrue(hidden.containsAll(Set.of("BrBGColorModel", "PiYGColorModel", "PRGnColorModel",
                                           "PuOrColorModel", "RdBuColorModel", "RdGyColorModel",
                                           "RdYlGnColorModel", "SpectralColorModel",
                                           "RdYlBuColorModel")));
      // Heat, succeeded by Amber
      assertTrue(hidden.contains("HeatColorModel"));

      // multi-hue has no house successor but no longer fits beside the house ramps
      assertTrue(hidden.containsAll(Set.of("BuGnColorModel", "BuPuColorModel", "GnBuColorModel",
                                           "OrRdColorModel", "PuBuColorModel", "PuBuGnColorModel",
                                           "PuRdColorModel", "RdPuColorModel", "YlGnBuColorModel",
                                           "YlGnColorModel", "YlOrBrColorModel",
                                           "YlOrRdColorModel")));
      // the house ramps are never hidden from the charts they were built for
      assertFalse(hidden.contains("AmberColorModel"));
      assertFalse(hidden.contains("TealColorModel"));
      assertFalse(hidden.contains("VarianceColorModel"));
      // Custom has no house successor and is kept for brand matching and one-offs
      assertFalse(hidden.contains("GradientColorModel"));
   }

   private static final VizContext LIGHT = VizContext.of(VizMark.MODERN_LIGHT);
   private static final VizContext DARK = VizContext.of(VizMark.MODERN_DARK);

   @Test
   void aClassicChartPicksFromTheRawLegacyList() {
      Color[] palette = VSChartPaletteDefaults.staticPalette(VizContext.LEGACY);
      assertEquals(new Color(0x518DB9), palette[0]);
      assertEquals(new Color(0xB9DBF4), palette[1]);
   }

   @Test
   void aModernChartPicksFromItsMarksPalette() {
      assertEquals(new Color(0x0490FF), VSChartPaletteDefaults.staticPalette(LIGHT)[0]);
      assertEquals(new Color(0x4FA5FF), VSChartPaletteDefaults.staticPalette(DARK)[0]);
   }

   @Test
   void reseatKeepsThePalettePosition() {
      assertEquals(new Color(0x0490FF),
                   VSChartPaletteDefaults.reseatStaticColor(new Color(0x518DB9), LIGHT));
      assertEquals(new Color(0xFF5A35),
                   VSChartPaletteDefaults.reseatStaticColor(new Color(0xB9DBF4), LIGHT));
      assertEquals(new Color(0xB9DBF4),
                   VSChartPaletteDefaults.reseatStaticColor(new Color(0xFF5A35), VizContext.LEGACY));
      assertEquals(new Color(0x518DB9),
                   VSChartPaletteDefaults.reseatStaticColor(new Color(0x4FA5FF), VizContext.LEGACY));
      assertEquals(new Color(0x4FA5FF),
                   VSChartPaletteDefaults.reseatStaticColor(new Color(0x0490FF), DARK));
   }

   @Test
   void reseatLeavesOtherColoursAlone() {
      Color[] others = { Color.RED, GraphUtil.OLD_COLOR_PALETTE_DEFAULT_COLOR,
                         GraphUtil.MAP_DEFAULT_COLOR, null };

      for(VizContext ctx : new VizContext[] { VizContext.LEGACY, LIGHT, DARK }) {
         for(Color other : others) {
            assertSame(other, VSChartPaletteDefaults.reseatStaticColor(other, ctx));
         }
      }
   }

   @Test
   void theThreeListsShareNoColour() throws Exception {
      Color[][] lists = {
         CategoricalColorFrame.COLOR_PALETTE.toArray(new Color[0]),
         fallback("MODERN_FALLBACK"), fallback("DARK_FALLBACK")
      };

      for(int i = 0; i < lists.length; i++) {
         assertEquals(lists[i].length, Set.of(lists[i]).size(), "repeat within list " + i);

         for(int j = i + 1; j < lists.length; j++) {
            for(Color c : lists[j]) {
               assertFalse(Arrays.asList(lists[i]).contains(c), c + " in lists " + i + " and " + j);
            }
         }
      }
   }

   @Test
   void theMapRegionTintIsSlotOneOverTheCard() {
      assertEquals(0xB3DDFF, VSChartPaletteDefaults.mapRegionColor(LIGHT).getRGB() & 0xFFFFFF);
      assertEquals(0x3A5371, VSChartPaletteDefaults.mapRegionColor(DARK).getRGB() & 0xFFFFFF);
   }

   @Test
   void onlyModernSeedValuesCountAsModern() {
      for(int rgb : new int[] { 0x0490FF, 0x4FA5FF, 0x85827A, 0x7E7B86, 0xB3DDFF, 0xA6D0F0, 0x3A5371 }) {
         assertTrue(VSChartPaletteDefaults.isModernChartColor(new Color(rgb)), Integer.toHexString(rgb));
      }

      for(Color c : new Color[] { new Color(0x518DB9), new Color(0xFBD29A), Color.RED }) {
         assertFalse(VSChartPaletteDefaults.isModernChartColor(c), c.toString());
      }
   }

   @Test
   void directionTokensFollowTheMark() {
      assertEquals(new Color(0x1C857B), VSChartPaletteDefaults.directionUp(LIGHT));
      assertEquals(new Color(0xAD6119), VSChartPaletteDefaults.directionDown(LIGHT));
      assertEquals(new Color(0x767676), VSChartPaletteDefaults.directionNeutral(LIGHT));
      assertEquals(new Color(0x3FBFB2), VSChartPaletteDefaults.directionUp(DARK));
      assertEquals(new Color(0xE8954A), VSChartPaletteDefaults.directionDown(DARK));
      assertEquals(new Color(0xA8A5AD), VSChartPaletteDefaults.directionNeutral(DARK));
      assertTrue(VSChartPaletteDefaults.isNeutralToken(new Color(0x767676)));
      assertTrue(VSChartPaletteDefaults.isNeutralToken(new Color(0xA8A5AD)));
      assertFalse(VSChartPaletteDefaults.isNeutralToken(new Color(0x1C857B)));
      assertFalse(VSChartPaletteDefaults.isNeutralToken(null));
   }

   @Test
   void directionTokensClearThreeToOneOnTheCard() {
      assertContrast(LIGHT, 4.48, 4.67, 4.54);
      assertContrast(DARK, 5.81, 5.51, 5.40);
   }

   private static void assertContrast(VizContext ctx, double up, double down, double neutral) {
      Color card = VSObjectChromeDefaults.cardComposite(ctx);
      double[] actual = {
         contrast(VSChartPaletteDefaults.directionUp(ctx), card),
         contrast(VSChartPaletteDefaults.directionDown(ctx), card),
         contrast(VSChartPaletteDefaults.directionNeutral(ctx), card) };
      double[] expected = { up, down, neutral };

      for(int i = 0; i < 3; i++) {
         assertTrue(actual[i] >= 3.0, "token " + i + " is " + actual[i]);
         assertEquals(expected[i], actual[i], 0.01, "token " + i);
      }
   }

   private static double contrast(Color a, Color b) {
      double la = luminance(a);
      double lb = luminance(b);
      return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
   }

   private static double luminance(Color c) {
      double[] v = { c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0 };

      for(int i = 0; i < 3; i++) {
         v[i] = v[i] <= 0.03928 ? v[i] / 12.92 : Math.pow((v[i] + 0.055) / 1.055, 2.4);
      }

      return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2];
   }

   private static Color[] fallback(String name) throws Exception {
      Field field = VSChartPaletteDefaults.class.getDeclaredField(name);
      field.setAccessible(true);
      return (Color[]) field.get(null);
   }
}
