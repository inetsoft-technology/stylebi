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

package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.report.StyleFont;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleResolverToneTest {
   private static final Color GOOD_LIGHT = new Color(0x19766D);
   private static final Color GOOD_DARK = new Color(0x3FBFB2);

   private static VSCompositeFormat format() {
      VSCompositeFormat fmt = new VSCompositeFormat();
      fmt.getDefaultFormat().setForeground(new Color(0x222222));
      return fmt;
   }

   private static ResolvedRun resolveFirst(TitleRun run, CellBox box, boolean dark) {
      RichTitle rt = new RichTitle();
      rt.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      rt.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.setBox(box);
      cell.getRuns().add(run);
      rt.getCells().add(cell);
      ResolvedRichTitle resolved = RichTitleResolver.resolve(
         rt, format(), null, 400, 0, 0, dark, new FakeTextMeasurer());
      return resolved.getCells().get(0).getLines().get(0).getRuns().get(0);
   }

   private static ResolvedRun resolveFirst(TitleRun run, boolean dark) {
      return resolveFirst(run, null, dark);
   }

   private static TextRun text(RunColor fg) {
      TextRun run = new TextRun("r1", "Revenue");
      run.setForeground(fg);
      return run;
   }

   private static BadgeRun badge(RunColor bg, RunColor fg) {
      BadgeRun run = new BadgeRun("r1", "Up");
      run.setBackground(bg);
      run.setForeground(fg);
      return run;
   }

   private static Color rgb(int value) {
      return new Color(value);
   }

   @Test
   void aToneResolvesToItsInkInEachLook() {
      TextRun run = text(RunColor.tone(Tone.of("good")));
      assertEquals(GOOD_LIGHT, resolveFirst(run, false).getAwtColor());
      assertEquals(GOOD_DARK, resolveFirst(run, true).getAwtColor());
   }

   @Test
   void aBoxToneTextColourIsInherited() {
      CellBox box = new CellBox();
      box.setForeground(RunColor.tone(Tone.of("muted")));
      assertEquals(rgb(0xA8A5AD), resolveFirst(text(null), box, true).getAwtColor());
   }

   @Test
   void aBadgeWithNoColourIsTheNeutralPill() {
      BadgeRun run = badge(null, null);
      run.setLeading(SymbolShape.UP);
      ResolvedRun light = resolveFirst(run, false);
      assertEquals("badge", light.getKind());
      assertEquals(rgb(0xDEDCD8), light.getBadge().getAwtFill());
      assertEquals(rgb(0x555555), light.getAwtColor());
      assertEquals(light.getAwtColor(), light.getBadge().getSymbol().getAwtColor());

      ResolvedRun dark = resolveFirst(run, true);
      assertEquals(rgb(0x47454C), dark.getBadge().getAwtFill());
      assertEquals(rgb(0xCAC4D0), dark.getAwtColor());
      assertEquals(dark.getAwtColor(), dark.getBadge().getSymbol().getAwtColor());
   }

   @Test
   void aBadgeToneSetsFillAndInk() {
      RunColor bad = RunColor.tone(Tone.of("bad"));
      ResolvedRun run = resolveFirst(badge(bad, bad), true);
      assertEquals(rgb(0x463A31), run.getBadge().getAwtFill());
      assertEquals(rgb(0xE8954A), run.getAwtColor());
   }

   @Test
   void aToneBackgroundAloneTakesTheTonesInk() {
      ResolvedRun run = resolveFirst(badge(RunColor.tone(Tone.of("good")), null), false);
      assertEquals(GOOD_LIGHT, run.getAwtColor());
   }

   @Test
   void aFixedBackgroundAloneTakesTheInheritedInk() {
      ResolvedRun run = resolveFirst(badge(RunColor.fixed(rgb(0x123456)), null), false);
      assertEquals(rgb(0x123456), run.getBadge().getAwtFill());
      assertEquals(rgb(0x222222), run.getAwtColor());
   }

   @Test
   void aCustomColourIsTheSameInBothLooks() {
      TextRun run = text(RunColor.fixed(rgb(0x123456)));
      assertEquals(rgb(0x123456), resolveFirst(run, false).getAwtColor());
      assertEquals(rgb(0x123456), resolveFirst(run, true).getAwtColor());
   }

   @Test
   void anAutoSymbolPointsTheWayItsDriverGoes() {
      Object[] drivers = { 5, -3, 0, null, Double.NaN, Double.POSITIVE_INFINITY, "12.4",
                           "12.4%" };
      SymbolShape[] expected = { SymbolShape.UP, SymbolShape.DOWN, SymbolShape.FLAT,
                                 SymbolShape.FLAT, SymbolShape.FLAT, SymbolShape.FLAT,
                                 SymbolShape.UP, SymbolShape.FLAT };

      for(int i = 0; i < drivers.length; i++) {
         SymbolRun run = new SymbolRun("r1", SymbolShape.AUTO);
         run.setDriver("$(x)");
         run.getDriver().setRValue(drivers[i]);
         ResolvedRun resolved = resolveFirst(run, false);
         assertEquals("symbol", resolved.getKind());
         assertEquals(expected[i].svgPath(), resolved.getPath(), "driver " + drivers[i]);
      }

      assertEquals(SymbolShape.FLAT.svgPath(),
                   resolveFirst(new SymbolRun("r1", SymbolShape.AUTO), false).getPath());
   }

   @Test
   void aBadgesLeadingSymbolFollowsItsValueByDefault() {
      BadgeRun run = badge(null, null);
      run.setLeading(SymbolShape.AUTO);
      run.getValue().setRValue(0.124);
      assertEquals(SymbolShape.UP.svgPath(),
                   resolveFirst(run, false).getBadge().getSymbol().getPath());

      run.setDriver("x");
      run.getDriver().setRValue(-1);
      assertEquals(SymbolShape.DOWN.svgPath(),
                   resolveFirst(run, false).getBadge().getSymbol().getPath());
   }

   @Test
   void aBadgeForegroundBeatsItsBackgroundTone() {
      ResolvedRun run = resolveFirst(
         badge(RunColor.tone(Tone.of("good")), RunColor.fixed(rgb(0x123456))), false);
      assertEquals(rgb(0x123456), run.getAwtColor());
      assertEquals(Tone.of("good").fill(false), run.getBadge().getAwtFill());
   }

   @Test
   void aForegroundToneAloneKeepsTheNeutralFill() {
      ResolvedRun run = resolveFirst(badge(null, RunColor.tone(Tone.of("bad"))), true);
      assertEquals(rgb(0x47454C), run.getBadge().getAwtFill());
      assertEquals(rgb(0xE8954A), run.getAwtColor());
   }

   @Test
   void aToneColouredSymbolTakesItsInk() {
      SymbolRun run = new SymbolRun("r1", SymbolShape.UP);
      run.setForeground(RunColor.tone(Tone.of("good")));
      assertEquals(GOOD_DARK, resolveFirst(run, true).getAwtColor());
   }

   @Test
   void aNullBadgeValueShowsItsNullText() {
      BadgeRun run = badge(null, null);
      run.setLeading(SymbolShape.AUTO);
      run.setValue("$(total)");
      run.getValue().setRValue(null);
      ResolvedRun resolved = resolveFirst(run, false);
      assertEquals(TextRun.DEFAULT_NULL_TEXT, resolved.getText());
      assertEquals(SymbolShape.FLAT.svgPath(), resolved.getBadge().getSymbol().getPath());
   }
}
