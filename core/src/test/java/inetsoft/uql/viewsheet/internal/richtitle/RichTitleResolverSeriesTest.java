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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleResolverSeriesTest {
   private static final Font F10 = new Font("Dialog", Font.PLAIN, 10);
   private static final Color BLUE = new Color(0x1d4ed8);
   private static final SeriesKey WEST = SeriesKey.value("Region", "West");
   private static final SeriesKey NORTH = SeriesKey.value("Region", "North");
   private static final SeriesColors COLORS = key -> WEST.equals(key) ? BLUE : null;

   private final RichTitle title = new RichTitle();
   private final TitleCell cell = new TitleCell(0, 0);
   private int nextId = 1;

   RichTitleResolverSeriesTest() {
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getCells().add(cell);
   }

   private TextRun text(String value, SeriesKey series) {
      TextRun run = new TextRun("r" + nextId++, value);
      run.setFont(F10);
      run.setForeground(RunColor.series(series));
      cell.getRuns().add(run);
      return run;
   }

   private SymbolRun symbol(SymbolShape shape, String tooltip) {
      SymbolRun run = new SymbolRun("r" + nextId++, shape);
      run.setFont(F10);
      run.setTooltipValue(tooltip);
      cell.getRuns().add(run);
      return run;
   }

   private static VSCompositeFormat format(Color fg) {
      VSCompositeFormat fmt = new VSCompositeFormat();
      fmt.getUserDefinedFormat().setForeground(fg);
      return fmt;
   }

   private Map<String, RunContent> content(VSCompositeFormat fmt, boolean dark,
                                           SeriesColors colors, boolean export)
   {
      return RichTitleResolver.content(title, fmt, dark, colors, export);
   }

   @Test
   void aSeriesRunTakesTheTableColour() {
      TextRun word = text("West", WEST);
      SymbolRun dot = new SymbolRun("r" + nextId++, SymbolShape.DOT);
      dot.setForeground(RunColor.series(WEST));
      cell.getRuns().add(dot);
      Map<String, RunContent> c = content(null, false, COLORS, false);
      assertEquals(BLUE, c.get(word.getId()).getColor());
      assertEquals(BLUE, c.get(dot.getId()).getColor());
   }

   @Test
   void anAbsentSeriesTakesTheInheritedColour() {
      TextRun word = text("North", NORTH);
      Color gray = new Color(0x333333);
      Map<String, RunContent> c = content(format(gray), false, COLORS, false);
      assertEquals(gray, c.get(word.getId()).getColor());
   }

   @Test
   void aRuleColourBeatsTheSeriesColour() {
      TextRun word = text("West", WEST);
      RunHighlight rule = new RunHighlight();
      rule.setName("r");
      rule.setRunForeground(RunColor.fixed(Color.RED));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("r", rule);
      word.setHighlightGroup(group);
      word.setMatchName("r");
      Map<String, RunContent> c = content(null, false, COLORS, false);
      assertEquals(Color.RED, c.get(word.getId()).getColor());
   }

   @Test
   void aBadgeIgnoresASeriesForeground() {
      BadgeRun badge = new BadgeRun("r" + nextId++, "OK");
      badge.setForeground(RunColor.series(WEST));
      cell.getRuns().add(badge);
      Map<String, RunContent> c = content(null, false, COLORS, false);
      assertEquals(Tone.NEUTRAL.ink(false), c.get(badge.getId()).getColor());
   }

   @Test
   void anInfoSymbolCarriesItsTooltipAndLabel() {
      text("Net revenue retention", null);
      SymbolRun info = symbol(SymbolShape.INFO, "Trailing twelve months");
      text(" 112%", null);
      RunContent rc = content(null, false, COLORS, false).get(info.getId());
      assertEquals(SymbolShape.INFO, rc.getShape());
      assertEquals(RunKind.SYMBOL, rc.getKind());
      assertEquals("Trailing twelve months", rc.getTooltip());
      assertEquals("Net revenue retention", rc.getLabel());
   }

   @Test
   void aLabelStopsAtThePreviousInfo() {
      text("A", null);
      SymbolRun first = symbol(SymbolShape.INFO, "one");
      text("B", null);
      SymbolRun second = symbol(SymbolShape.INFO, "two");
      Map<String, RunContent> c = content(null, false, COLORS, false);
      assertEquals("A", c.get(first.getId()).getLabel());
      assertEquals("B", c.get(second.getId()).getLabel());
   }

   @Test
   void anInfoAtTheCellStartHasNoLabel() {
      SymbolRun info = symbol(SymbolShape.INFO, "one");
      text("A", null);
      assertNull(content(null, false, COLORS, false).get(info.getId()).getLabel());
   }

   @Test
   void anInfoSymbolDefaultsToTheMutedTone() {
      SymbolRun info = symbol(SymbolShape.INFO, "tip");
      assertEquals(Tone.MUTED.ink(false),
                   content(format(Color.BLUE), false, COLORS, false).get(info.getId()).getColor());
      assertEquals(Tone.MUTED.ink(true),
                   content(null, true, COLORS, false).get(info.getId()).getColor());
      info.setForeground(RunColor.fixed(Color.RED));
      assertEquals(Color.RED, content(null, false, COLORS, false).get(info.getId()).getColor());
   }

   @Test
   void aBlankTooltipLeavesNoEntry() {
      SymbolRun info = symbol(SymbolShape.INFO, "  ");
      assertFalse(content(null, false, COLORS, false).containsKey(info.getId()));
   }

   @Test
   void anExportLeavesInfoOutAndClosesUp() {
      SymbolRun info = symbol(SymbolShape.INFO, "tip");
      TextRun rest = text("112%", null);
      Map<String, RunContent> screen = content(null, false, COLORS, false);
      Map<String, RunContent> export = content(null, false, COLORS, true);
      assertTrue(screen.containsKey(info.getId()));
      assertFalse(export.containsKey(info.getId()));
      int screenX = x(RichTitleLayout.layout(title, screen, 400, new FakeTextMeasurer()), rest);
      int exportX = x(RichTitleLayout.layout(title, export, 400, new FakeTextMeasurer()), rest);
      assertEquals(8 + 3, screenX - exportX);
   }

   private static int x(ResolvedRichTitle rt, TextRun run) {
      ResolvedRun last = null;

      for(ResolvedRun r : rt.getCells().get(0).getLines().get(0).getRuns()) {
         last = r;
      }

      assertEquals(run.getValue().getDValue(), last.getText());
      return last.getX();
   }

   @Test
   void anAutoColumnHoldingOnlyAnInfoCollapsesInAnExport() {
      RichTitle rt = new RichTitle();
      rt.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      rt.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.END));
      rt.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell a = new TitleCell(0, 0);
      TextRun word = new TextRun("t1", "Revenue");
      word.setFont(F10);
      a.getRuns().add(word);
      TitleCell b = new TitleCell(0, 1);
      SymbolRun info = new SymbolRun("i1", SymbolShape.INFO);
      info.setTooltipValue("tip");
      b.getRuns().add(info);
      rt.getCells().add(a);
      rt.getCells().add(b);
      int screen = RichTitleLayout.layout(
         rt, RichTitleResolver.content(rt, null, false, COLORS, false), 400,
         new FakeTextMeasurer()).getColumnWidths()[1];
      int export = RichTitleLayout.layout(
         rt, RichTitleResolver.content(rt, null, false, COLORS, true), 400,
         new FakeTextMeasurer()).getColumnWidths()[1];
      assertTrue(screen > 0);
      assertEquals(0, export);
   }

   @Test
   void anInfoTakesAMatchedRuleColour() {
      SymbolRun info = symbol(SymbolShape.INFO, "tip");
      info.setForeground(RunColor.fixed(Color.GREEN));
      RunHighlight rule = new RunHighlight();
      rule.setName("r");
      rule.setRunForeground(RunColor.fixed(Color.RED));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight("r", rule);
      info.setHighlightGroup(group);
      info.setMatchName("r");
      assertEquals(Color.RED, content(null, false, COLORS, false).get(info.getId()).getColor());
   }

   @Test
   void anInfoFollowsAPresentSeriesAndIsMutedForAnAbsentOne() {
      SymbolRun info = symbol(SymbolShape.INFO, "tip");
      info.setForeground(RunColor.series(WEST));
      assertEquals(BLUE, content(null, false, COLORS, false).get(info.getId()).getColor());
      info.setForeground(RunColor.series(NORTH));
      assertEquals(Tone.MUTED.ink(false),
                   content(null, false, COLORS, false).get(info.getId()).getColor());
   }

   @Test
   void anInfoIgnoresTheCellBoxColour() {
      SymbolRun info = symbol(SymbolShape.INFO, "tip");
      CellBox box = new CellBox();
      box.setForeground(RunColor.fixed(Color.MAGENTA));
      cell.setBox(box);
      assertEquals(Tone.MUTED.ink(false),
                   content(null, false, COLORS, false).get(info.getId()).getColor());
   }

   @Test
   void aNullSeriesTableMeansNone() {
      TextRun word = text("West", WEST);
      Color gray = new Color(0x333333);
      assertEquals(gray, content(format(gray), false, null, false).get(word.getId()).getColor());
   }
}
