/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.uql.viewsheet.internal;

import inetsoft.graph.aesthetic.BluesColorFrame;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.aesthetic.ColorValueColorFrame;
import inetsoft.graph.aesthetic.LinearColorFrame;
import inetsoft.graph.aesthetic.TealColorFrame;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.uql.viewsheet.graph.ChartInfo;
import inetsoft.uql.viewsheet.graph.aesthetic.ColorPalettes;
import inetsoft.uql.viewsheet.graph.aesthetic.LinearColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.TealColorFrameWrapper;
import inetsoft.uql.viewsheet.graph.aesthetic.VisualFrameWrapper;
import inetsoft.util.css.CSSDictionary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Gated modern default categorical chart palette (visualization Phase 8). Rides the org-scoped
 * modern gate; applied to a chart's color frame, whose default colors are serialized as part of
 * the frame (CategoricalColorFrameWrapper.writeContents()/parseContents()). User series colors and
 * a customer format.css ChartPalette rule still win (checked before defaults in
 * CategoricalColorFrame.getColor). The palettes resolve from the Modern/Modern Dark ChartPalette
 * rules in defaults.css (or an org's format.css override), with the head constants below as the
 * fallback when a CSS declaration is missing or incomplete.
 */
public final class VSChartPaletteDefaults {
   private VSChartPaletteDefaults() {
   }

   public static Color[] modernPalette() {
      return resolve(MODERN_NAME, MODERN_FALLBACK);
   }

   public static Color[] darkPalette() {
      return resolve(DARK_NAME, DARK_FALLBACK);
   }

   /**
    * The palette a modern chart renders. Does not check the modern gate; callers do.
    */
   public static Color[] activePalette(VizContext ctx) {
      return ctx.dark ? darkPalette() : modernPalette();
   }

   /**
    * The list a static colour pick draws from: the mark's palette for a modern chart, the raw
    * legacy list otherwise.
    */
   public static Color[] staticPalette(VizContext ctx) {
      return ctx != null && ctx.modern ? activePalette(ctx) :
         CategoricalColorFrame.COLOR_PALETTE.toArray(new Color[0]);
   }

   /**
    * True for the first colour of the classic, Modern or Modern Dark palette: the colour a static
    * colour frame holds until an author picks another.
    */
   public static boolean isFirstSlotColor(Color color) {
      return color != null && (color.equals(CategoricalColorFrame.COLOR_PALETTE.get(0)) ||
         color.equals(modernPalette()[0]) || color.equals(darkPalette()[0]));
   }

   /**
    * True for the second colour of the Modern or Modern Dark palette: the slot a modern Gantt
    * milestone takes.
    */
   public static boolean isModernSecondSlotColor(Color color) {
      return color != null && (color.equals(modernPalette()[1]) || color.equals(darkPalette()[1]) ||
         color.equals(MODERN_FALLBACK[1]) || color.equals(DARK_FALLBACK[1]));
   }

   /**
    * The colour at the same palette position in the context's static palette. A colour in no
    * known palette, or null, is returned unchanged.
    */
   public static Color reseatStaticColor(Color color, VizContext ctx) {
      if(color == null) {
         return null;
      }

      Color[] target = staticPalette(ctx);
      List<Color[]> lists = List.of(
         target, CategoricalColorFrame.COLOR_PALETTE.toArray(new Color[0]), modernPalette(),
         darkPalette(), MODERN_FALLBACK, DARK_FALLBACK);

      for(Color[] list : lists) {
         int index = Arrays.asList(list).indexOf(color);

         if(index >= 0) {
            return list == target ? color : target[index % target.length];
         }
      }

      return color;
   }

   /**
    * The map region tint: the first palette colour at 30% over the card.
    */
   public static Color mapRegionColor(VizContext ctx) {
      Color slot = activePalette(ctx)[0];
      return VSObjectChromeDefaults.flattenOver(
         new Color(slot.getRed(), slot.getGreen(), slot.getBlue(), 77),
         VSObjectChromeDefaults.cardComposite(ctx));
   }

   /**
    * The map region tint a light card showed before the card became white: the same 30% of the
    * first palette colour, over the card tint. Stored values keep it, so it still counts as a
    * modern seed value.
    */
   private static Color mapRegionColorOverTint(VizContext ctx) {
      Color slot = activePalette(ctx)[0];
      return VSObjectChromeDefaults.flattenOver(
         new Color(slot.getRed(), slot.getGreen(), slot.getBlue(), 77),
         VSObjectChromeDefaults.cardTintOver(VSObjectChromeDefaults.pageBackground(ctx)));
   }

   /**
    * True for a colour a modern seed writes: a palette member, the axis line, or the map tint.
    */
   public static boolean isModernChartColor(Color color) {
      if(color == null) {
         return false;
      }

      for(Color[] list : new Color[][] {
         modernPalette(), darkPalette(), MODERN_FALLBACK, DARK_FALLBACK })
      {
         if(Arrays.asList(list).contains(color)) {
            return true;
         }
      }

      for(VizContext ctx : new VizContext[] {
         VizContext.of(VizMark.MODERN_LIGHT), VizContext.of(VizMark.MODERN_DARK) })
      {
         if(color.equals(VSChartChromeDefaults.axisLineColor(ctx)) ||
            color.equals(mapRegionColor(ctx)) || color.equals(mapRegionColorOverTint(ctx)))
         {
            return true;
         }
      }

      return false;
   }

   /**
    * The 40 colors a chart color picker should offer for the current gate state.
    */
   public static Color[] pickerPalette(VizContext ctx) {
      return seedPalette(ctx);
   }

   /**
    * The categorical palette a chart should hold for the given context: total across the mark, so
    * it is safe to write unconditionally at Modernize, Revert, or creation. Never touches a frame
    * itself - callers write the result on, so nothing is clobbered by calling this alone.
    */
   public static Color[] seedPalette(VizContext ctx) {
      return ctx.modern ? activePalette(ctx) : legacyPalette();
   }

   /**
    * The classic 40-color palette, honoring a customer's format.css Default ChartPalette rule
    * (unlike the raw COLOR_PALETTE constant, which does not).
    */
   static Color[] legacyPalette() {
      return fromFrame(getPaletteSafely(DEFAULT_NAME), LEGACY_FALLBACK);
   }

   public static void applyModernPalette(CategoricalColorFrame frame, VizContext ctx) {
      if(frame != null && ctx.modern) {
         frame.setDefaultColors(activePalette(ctx));
      }
   }

   /**
    * The fallback of a "use column values as colors" frame, for a value that is not a color, is
    * the first slot of a modern chart's palette. Like the categorical overload, it acts only on a
    * modern chart; a classic chart keeps the frame's own default.
    */
   public static void applyModernPalette(ColorValueColorFrame frame, VizContext ctx) {
      if(frame != null && ctx.modern) {
         frame.setDefaultColor(activePalette(ctx)[0]);
      }
   }

   /**
    * Palette names a picker should mark hidden for the given context. A modern chart is not
    * offered the single-hue ramps; a classic chart keeps everything. Never removes a name from
    * resolution - getPalette must still answer for every one of these.
    */
   public static Set<String> hiddenPaletteNames(VizContext ctx) {
      return ctx.modern ? MODERN_HIDDEN : Set.of();
   }

   /**
    * The linear colour frames a picker hides, by client model name.
    *
    * Hidden at family granularity. Amber and Teal succeed the single hues and Heat; Variance
    * succeeds the diverging set. The multi-hue family is hidden too: it has no house member, but
    * its ColorBrewer look no longer fits beside the house ramps. Custom stays, kept for brand
    * matching and one-offs. Greys and Purples go with their family and have no individual
    * successor - the linear analogue of the categorical Gray, which likewise has no individual
    * successor and is retired the same way.
    *
    * Hiding is a display concern. Nothing here is removed from resolution, so a chart already on any
    * of these keeps rendering it and keeps showing it selected.
    */
   public static Set<String> hiddenLinearFrames(VizContext ctx) {
      if(ctx == null || !ctx.modern) {
         return Set.of();
      }

      return HIDDEN_LINEAR_FRAMES;
   }

   private static final Set<String> HIDDEN_LINEAR_FRAMES = Set.of(
      // single hue, succeeded by Amber and Teal
      "BluesColorModel", "GreensColorModel", "GreysColorModel",
      "OrangesColorModel", "PurplesColorModel", "RedsColorModel",
      // diverging, succeeded by Variance
      "BrBGColorModel", "PiYGColorModel", "PRGnColorModel", "PuOrColorModel",
      "RdBuColorModel", "RdGyColorModel", "RdYlBuColorModel", "RdYlGnColorModel",
      "SpectralColorModel",
      // multi-hue, left without a successor: the ColorBrewer look no longer fits beside the house
      // ramps, and Custom covers brand matching
      "BuGnColorModel", "BuPuColorModel", "GnBuColorModel", "OrRdColorModel",
      "PuBuColorModel", "PuBuGnColorModel", "PuRdColorModel", "RdPuColorModel",
      "YlGnBuColorModel", "YlGnColorModel", "YlOrBrColorModel", "YlOrRdColorModel",
      // Heat, succeeded by Amber
      "HeatColorModel");

   /**
    * The linear colour frame a chart's measure-to-colour binding is born on.
    *
    * A modern chart takes the house sequential ramp; everything else keeps the ColorBrewer ramp that
    * has been the default since 12.3. There is no dark branch: one stop table is tuned to clear both
    * the light canvas and the dark surface, which is what lets the frame be persisted by class name
    * at all.
    *
    * A null context seeds legacy rather than throwing. A seed site that cannot name its context is a
    * site that should not silently modernize a chart.
    */
   public static LinearColorFrame defaultLinearFrame(VizContext ctx) {
      return ctx != null && ctx.modern ? new TealColorFrame() : new BluesColorFrame();
   }

   /**
    * Whether a wrapper holds the seeded Teal: exactly Teal, not the author's pick. The rule for
    * the stored darkDirection and DivergingRamps.followsMarkDirection; DivergingRamps.substitute
    * keeps its own, which reads a render clone and tolerates a null wrapper.
    */
   public static boolean isSeededTeal(VisualFrameWrapper wrapper) {
      return wrapper instanceof TealColorFrameWrapper &&
         !((TealColorFrameWrapper) wrapper).isAuthorRamp() &&
         wrapper.getVisualFrame() != null &&
         wrapper.getVisualFrame().getClass() == TealColorFrame.class;
   }

   /**
    * Let a contour's seeded Teal draw in reverse on a dark mark. A classic chart and an author's
    * ramp are left alone.
    */
   public static void markDarkDirection(VisualFrameWrapper wrapper, VizContext ctx) {
      if(ctx != null && ctx.modern && isSeededTeal(wrapper)) {
         ((LinearColorFrameWrapper) wrapper).setDarkDirection(true);
      }
   }

   /**
    * Write the default ramp onto a contour, and mark its dark direction when asked.
    */
   public static void seedContourRamp(ChartInfo info, VizContext ctx, boolean stamp) {
      info.setColorFrame(defaultLinearFrame(ctx));

      if(stamp) {
         markDarkDirection(info.getColorFrameWrapper(), ctx);
      }
   }

   /** The colour of a rising candle, stock bar or waterfall step on the mark's card. */
   public static Color directionUp(VizContext ctx) {
      boolean dark = ctx != null && ctx.dark;
      return token(dark, TOKEN_UP, dark ? DIRECTION_UP_DARK : DIRECTION_UP);
   }

   /** The colour of a falling candle, stock bar or waterfall step on the mark's card. */
   public static Color directionDown(VizContext ctx) {
      boolean dark = ctx != null && ctx.dark;
      return token(dark, TOKEN_DOWN, dark ? DIRECTION_DOWN_DARK : DIRECTION_DOWN);
   }

   /** The neutral colour, such as a waterfall Total, on the mark's card. */
   public static Color directionNeutral(VizContext ctx) {
      boolean dark = ctx != null && ctx.dark;
      return token(dark, TOKEN_NEUTRAL, dark ? DIRECTION_NEUTRAL_DARK : DIRECTION_NEUTRAL);
   }

   /** True for either neutral token. */
   public static boolean isNeutralToken(Color c) {
      return token(false, TOKEN_NEUTRAL, DIRECTION_NEUTRAL).equals(c) ||
         token(true, TOKEN_NEUTRAL, DIRECTION_NEUTRAL_DARK).equals(c);
   }

   /**
    * A non-series color of the modern look, by slot, from the mark's "Modern-tokens" or
    * "Modern Dark-tokens" set in defaults.css or an org's format.css. The fallback is what the
    * code seeded before the set existed, used when the rule or its slot is missing or unreadable.
    */
   static Color token(boolean dark, int slot, Color fallback) {
      Color[] tokens = resolveTokens(dark ? DARK_NAME : MODERN_NAME);
      Color color = slot >= 1 && slot <= tokens.length ? tokens[slot - 1] : null;
      return color != null ? color : fallback;
   }

   /**
    * A token set's slots, memoized per org until the CSS changes, with a hole where a slot is not
    * declared. Shares resolve()'s memo for the same reasons: getPalette locks on its own class,
    * and a broken format.css must not fail the render.
    */
   private static Color[] resolveTokens(String name) {
      String orgID = OrganizationManager.getInstance().getCurrentOrgID();
      long ts = CSSDictionary.getOrgScopedCSSLastModified(CSSDictionary.getDictionary());
      String memoKey = orgID + "|tokens|" + name;
      String stamp = memoKey + "|" + ts;
      Memo memo = MEMO.get(memoKey);

      if(memo != null && memo.stamp().equals(stamp)) {
         return memo.colors();
      }

      CategoricalColorFrame frame = getTokenPaletteSafely(name);
      Color[] resolved = NO_COMPANIONS;

      if(frame != null) {
         resolved = new Color[frame.getColorCount()];

         for(int i = 0; i < resolved.length; i++) {
            resolved[i] = frame.getDefaultColor(i);
         }
      }

      MEMO.put(memoKey, new Memo(stamp, resolved));
      return resolved;
   }

   /**
    * The companion of a slot: the authored palette when one declares this index, otherwise the
    * rule applied to the base. A null or absent authored entry falls through to derivation - the
    * loader sizes a palette to its highest declared index, so a partial override leaves holes
    * that must not read as absent. paletteName may be null for a frame with no registered name.
    */
   public static Color companionColor(CategoricalColorFrame base, String paletteName, int index,
                                      boolean dark)
   {
      if(base == null || index < 0) {
         return null;
      }

      if(paletteName != null) {
         Color[] authored = companionPalette(paletteName);

         if(index < authored.length && authored[index] != null) {
            return authored[index];
         }
      }

      return base.getCompanionColor(index, dark);
   }

   /**
    * The companion of a colour rather than of a slot: the authored companion when the colour is a
    * member of the active palette, otherwise the rule applied to the colour itself. Keying on
    * colour rather than index lets a caller that holds only a resolved colour - a brushed mark, a
    * target band - reach the same answer a slot lookup would give.
    */
   public static Color companionOf(Color base, VizContext ctx) {
      if(base == null) {
         return null;
      }

      CategoricalColorFrame active = new CategoricalColorFrame();
      active.setDefaultColors(activePalette(ctx));

      for(int i = 0; i < active.getColorCount(); i++) {
         if(base.equals(active.getDefaultColor(i))) {
            return companionColor(active, ctx.dark ? DARK_NAME : MODERN_NAME, i, ctx.dark);
         }
      }

      CategoricalColorFrame holder = new CategoricalColorFrame();
      holder.setDefaultColor(0, base);
      return companionColor(holder, null, 0, ctx.dark);
   }

   /**
    * Authored companion colors by index, memoized per org until the CSS changes - empty when the
    * set declares no companion. Shares resolve()'s memo for the same two reasons: getPalette locks
    * on its own class, and a broken format.css must not fail the render.
    */
   private static Color[] companionPalette(String name) {
      String orgID = OrganizationManager.getInstance().getCurrentOrgID();
      long ts = CSSDictionary.getOrgScopedCSSLastModified(CSSDictionary.getDictionary());
      String memoKey = orgID + "|companion|" + name;
      String stamp = memoKey + "|" + ts;
      Memo memo = MEMO.get(memoKey);

      if(memo != null && memo.stamp().equals(stamp)) {
         return memo.colors();
      }

      Color[] resolved = companionColors(name);
      MEMO.put(memoKey, new Memo(stamp, resolved));
      return resolved;
   }

   /**
    * Never handed out - companionColor reads one immutable Color out of it - so it is memoized
    * without a defensive copy, unlike resolve()'s palette.
    */
   private static Color[] companionColors(String name) {
      CategoricalColorFrame authored = getCompanionPaletteSafely(name);

      if(authored == null) {
         return NO_COMPANIONS;
      }

      Color[] colors = new Color[authored.getColorCount()];

      for(int i = 0; i < colors.length; i++) {
         colors[i] = authored.getDefaultColor(i);
      }

      return colors;
   }

   /**
    * A palette's head followed by its tail. The tail is derived from the head rather than taken
    * from the legacy list. ChartTailDerivation, in test sources, is the authority on the values,
    * and ChartTailDerivationTest re-derives and compares.
    *
    * Unlike the legacy splice this replaced, the result is only as long as what it is handed, and
    * fromFrame silently returns a short palette below COLOR_PALETTE.size() - so the callers below
    * check the length rather than leaving the invariant to cssMatchesTheJavaFallback alone.
    */
   static Color[] splice(Color[] head, Color[] tail) {
      List<Color> palette = new ArrayList<>(Arrays.asList(head));
      palette.addAll(Arrays.asList(tail));
      return palette.toArray(new Color[0]);
   }

   /**
    * splice, with the full-palette length pinned at class-init. A head or tail edited to the wrong
    * length fails here, next to the constants, rather than as a short palette much later.
    */
   private static Color[] spliceFull(Color[] head, Color[] tail) {
      Color[] palette = splice(head, tail);

      if(palette.length != CategoricalColorFrame.COLOR_PALETTE.size()) {
         throw new IllegalStateException(
            "a modern palette must declare " + CategoricalColorFrame.COLOR_PALETTE.size()
               + " colors, got " + palette.length);
      }

      return palette;
   }

   /**
    * Colors copied out of a palette frame by index, or the given fallback when the frame is
    * absent, short, or has undeclared holes. Copies rather than aliases - the frame is a shared
    * per-org cached instance, and the fallback is a shared static constant that legacyPalette()
    * hands straight to a caller without resolve()'s clone.
    */
   static Color[] fromFrame(CategoricalColorFrame frame, Color[] fallback) {
      if(frame == null) {
         return fallback.clone();
      }

      int count = frame.getColorCount();

      if(count < CategoricalColorFrame.COLOR_PALETTE.size()) {
         return fallback.clone();
      }

      Color[] colors = new Color[count];

      for(int i = 0; i < count; i++) {
         colors[i] = frame.getDefaultColor(i);

         if(colors[i] == null) {
            return fallback.clone();
         }
      }

      return colors;
   }

   /**
    * Named palette colors, memoized per org until the CSS changes. ColorPalettes.getPalette
    * locks on its own class, so memoizing keeps concurrent chart renders off that monitor.
    */
   private static Color[] resolve(String name, Color[] fallback) {
      String orgID = OrganizationManager.getInstance().getCurrentOrgID();
      long ts = CSSDictionary.getOrgScopedCSSLastModified(CSSDictionary.getDictionary());
      String memoKey = orgID + "|" + name;
      String stamp = orgID + "|" + name + "|" + ts;
      Memo memo = MEMO.get(memoKey);

      if(memo != null && memo.stamp().equals(stamp)) {
         return memo.colors().clone();
      }

      Color[] resolved = fromFrame(getPaletteSafely(name), fallback);
      MEMO.put(memoKey, new Memo(stamp, resolved));
      return resolved.clone();
   }

   /**
    * A broken or unreadable format.css should fall back to the head constants, not fail the
    * render. ColorPalettes.getPalette can throw (or NPE) when parsing a malformed ChartPalette
    * rule breaks its lazy load for the current org.
    */
   private static CategoricalColorFrame getPaletteSafely(String name) {
      try {
         return ColorPalettes.getPalette(name);
      }
      catch(Exception ex) {
         LOG.debug("Failed to resolve palette " + name, ex);
         return null;
      }
   }

   /**
    * The same guard, routed through the companion accessor so the reserved suffix stays enforced
    * in ColorPalettes rather than being spelled out here.
    */
   private static CategoricalColorFrame getCompanionPaletteSafely(String name) {
      try {
         return ColorPalettes.getCompanionPalette(name);
      }
      catch(Exception ex) {
         LOG.debug("Failed to resolve companion palette " + name, ex);
         return null;
      }
   }

   /** The same guard for a token set. */
   private static CategoricalColorFrame getTokenPaletteSafely(String name) {
      try {
         return ColorPalettes.getTokenPalette(name);
      }
      catch(Exception ex) {
         LOG.debug("Failed to resolve token palette " + name, ex);
         return null;
      }
   }

   static void clearMemo() {
      MEMO.clear();
   }

   private record Memo(String stamp, Color[] colors) {
   }

   private static final String MODERN_NAME = "Modern";
   private static final String DARK_NAME = "Modern Dark";
   private static final String DEFAULT_NAME = "Default";
   private static final Set<String> MODERN_HIDDEN =
      Set.of("Pastel", "Heat 8", "Heat 16", "Heat 24", "Blue", "Green", "Red", "Orange", "Gray");
   private static final Map<String, Memo> MEMO = new ConcurrentHashMap<>();
   private static final Color DIRECTION_UP = new Color(0x1C857B);
   private static final Color DIRECTION_UP_DARK = new Color(0x3FBFB2);
   private static final Color DIRECTION_DOWN = new Color(0xAD6119);
   private static final Color DIRECTION_DOWN_DARK = new Color(0xE8954A);
   private static final Color DIRECTION_NEUTRAL = new Color(0x767676);
   private static final Color DIRECTION_NEUTRAL_DARK = new Color(0xA8A5AD);
   private static final Color[] NO_COMPANIONS = new Color[0];
   // the slots of a token set
   static final int TOKEN_UP = 1;
   static final int TOKEN_DOWN = 2;
   static final int TOKEN_NEUTRAL = 3;
   static final int TOKEN_CARD = 4;
   static final int TOKEN_TEXT = 5;
   private static final Color[] LEGACY_FALLBACK =
      CategoricalColorFrame.COLOR_PALETTE.toArray(new Color[0]);
   private static final Logger LOG = LoggerFactory.getLogger(VSChartPaletteDefaults.class);

   private static final Color[] MODERN_HEAD = {
      new Color(0x0490FF), new Color(0xFF5A35), new Color(0x241C4F), new Color(0x03D9B3),
      new Color(0x9A2DDC), new Color(0xFFB020), new Color(0xE5197E), new Color(0x8ED604)
   };

   private static final Color[] DARK_HEAD = {
      new Color(0x4FA5FF), new Color(0xFF8367), new Color(0x49447D), new Color(0x2DEEC6),
      new Color(0xAE41F5), new Color(0xFFCB82), new Color(0xFE3290), new Color(0x9FEB28)
   };

   private static final Color[] MODERN_TAIL = {
      new Color(0x00788A), new Color(0x9E9000), new Color(0xF77FE4), new Color(0x00A956),
      new Color(0xA25100), new Color(0x00A2A0), new Color(0x2FC1FF), new Color(0xFF8B93),
      new Color(0x405CD4), new Color(0x836600), new Color(0xAEBF00), new Color(0xBF60D1),
      new Color(0xB02B80), new Color(0xBC9FFF), new Color(0x1C8000), new Color(0x007E57),
      new Color(0xFF915F), new Color(0xC87800), new Color(0x007B70), new Color(0x00CAD7),
      new Color(0x009DC2), new Color(0x0071AB), new Color(0xBF272B), new Color(0xE65078),
      new Color(0x86B3FF), new Color(0x757CFC), new Color(0xE4A700), new Color(0xD1B000),
      new Color(0x706F00), new Color(0x7C9C00), new Color(0x913DB3), new Color(0x9F35A1)
   };

   private static final Color[] DARK_TAIL = {
      new Color(0x008FA4), new Color(0x8E8100), new Color(0xFFA7EF), new Color(0x2FC16A),
      new Color(0xC06200), new Color(0x00BBB9), new Color(0x84D5FF), new Color(0xD2485A),
      new Color(0x5575E5), new Color(0xC99D00), new Color(0x9FAF00), new Color(0xD37BE5),
      new Color(0xC44B94), new Color(0x8C63D8), new Color(0x369725), new Color(0x009668),
      new Color(0xFFB596), new Color(0xE78A00), new Color(0x009386), new Color(0x00E4F2),
      new Color(0x00B5DF), new Color(0x0087CB), new Color(0xFD716A), new Color(0xFFB0BE),
      new Color(0xABCBFF), new Color(0x8D98FF), new Color(0xFFBD1F), new Color(0xECC700),
      new Color(0xD2D226), new Color(0x6F8C00), new Color(0xA459C5), new Color(0xB352B4)
   };

   // Declared after the four arrays above on purpose - spliceFull reads them at class-init.
   private static final Color[] MODERN_FALLBACK = spliceFull(MODERN_HEAD, MODERN_TAIL);
   private static final Color[] DARK_FALLBACK = spliceFull(DARK_HEAD, DARK_TAIL);
}
