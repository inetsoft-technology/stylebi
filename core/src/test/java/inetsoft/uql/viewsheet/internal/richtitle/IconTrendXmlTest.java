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
import inetsoft.test.*;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Font;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * How icon and trend runs are stored, compared and hidden.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class IconTrendXmlTest {
   @Test
   void everyIconFieldRoundTrips() throws Exception {
      IconRun icon = fullIcon();
      RichTitle title = titleOf(new TextRun("r1", "MRR"), icon, new TextRun("r3", "new"));
      String xml = write(title);
      RichTitle parsed = parse(xml);
      IconRun read = assertInstanceOf(IconRun.class, parsed.getRuns().get(1));

      assertEquals("r2", read.getId());
      assertEquals("Envelope", read.getName());
      assertEquals("mail", read.getIconName());
      assertSame(IconShape.MAIL, read.getIcon());
      assertEquals(24, read.getSize());
      assertTrue(read.isCircle());
      assertCommon(read);
      assertEquals(title, parsed);
      assertEquals(title.hashCode(), parsed.hashCode());
      assertEquals(xml, write(parsed));
   }

   @Test
   void everyTrendFieldRoundTrips() throws Exception {
      for(TrendRun.Type type : TrendRun.Type.values()) {
         for(int width : new int[] { TrendRun.FILL, 80 }) {
            TrendRun trend = fullTrend();
            trend.setType(type);
            trend.setWidth(width);
            RichTitle title = titleOf(trend);
            String xml = write(title);
            RichTitle parsed = parse(xml);
            TrendRun read = assertInstanceOf(TrendRun.class, parsed.getRuns().get(0));

            assertEquals("r2", read.getId());
            assertEquals("Envelope", read.getName());
            assertEquals(type, read.getType());
            assertFalse(read.isEndDot());
            assertEquals(width, read.getWidth());
            assertEquals(width == 0, read.isFill());
            assertEquals(48, read.getHeight());
            assertCommon(read);
            assertEquals(title, parsed);
            assertEquals(xml, write(parsed));
         }
      }
   }

   @Test
   void onlyTheKindsOwnNameIsWrittenByDefault() throws Exception {
      String xml = write(titleOf(new IconRun("r1", "mail"),
                                 new TrendRun("r2", TrendRun.Type.LINE)));

      assertTrue(xml.contains("<icon id=\"r1\" icon=\"mail\"></icon>\n" +
                              "<trend id=\"r2\" type=\"line\"></trend>\n"), xml);
      List<TitleRun> runs = parse(xml).getRuns();
      IconRun icon = (IconRun) runs.get(0);
      assertEquals(16, icon.getSize());
      assertFalse(icon.isCircle());
      assertNull(icon.getForeground());
      TrendRun trend = (TrendRun) runs.get(1);
      assertTrue(trend.isEndDot());
      assertTrue(trend.isFill());
      assertEquals(32, trend.getHeight());
      assertNull(trend.getForeground());
   }

   @Test
   void attributesComeInTheirOrder() {
      String xml = write(titleOf(fullIcon(), fullTrend()));
      String rest = " font=\"Roboto-BOLD-13\" fg=\"#aa3300\" breakBefore=\"true\" " +
         "hideWhenEmpty=\"true\"><driver><![CDATA[$(d)]]></driver><HighlightGroup";

      assertTrue(xml.contains("<icon id=\"r2\" name=\"Envelope\" icon=\"mail\" size=\"24\" " +
                              "circle=\"true\"" + rest), xml);
      assertTrue(xml.contains("<trend id=\"r2\" name=\"Envelope\" type=\"bars\" " +
                              "endDot=\"false\" width=\"80\" height=\"48\"" + rest), xml);
   }

   @Test
   void theBareElementsTakeTheDefaults() throws Exception {
      IconRun icon = (IconRun) run("<icon id=\"a\"/>");
      assertEquals("", icon.getIconName());
      assertNull(icon.getIcon());
      assertEquals(16, icon.getSize());
      assertFalse(icon.isCircle());

      TrendRun trend = (TrendRun) run("<trend id=\"a\"/>");
      assertEquals(TrendRun.Type.AREA, trend.getType());
      assertTrue(trend.isEndDot());
      assertTrue(trend.isFill());
      assertEquals(32, trend.getHeight());
      assertEquals(TrendRun.Type.AREA, new TrendRun("a", null).getType());
   }

   @Test
   void anUnknownIconIsKeptAndDrawsNothing() throws Exception {
      for(String name : new String[] { "rocket", "", "MAIL", "Mail", " mail", "../x",
                                       "a \"b\" <c> & 'd'" })
      {
         IconRun icon = new IconRun("r1", name);
         IconRun read = (IconRun) parse(write(titleOf(icon))).getRuns().get(0);
         assertEquals(name, read.getIconName());
         assertNull(read.getIcon(), name);
         assertEquals(icon, read);
      }

      assertEquals("", new IconRun("r1", null).getIconName());
   }

   @Test
   void anUnknownTypeReadsAsArea() throws Exception {
      for(String type : new String[] { "pie", "", "LINE" }) {
         assertEquals(TrendRun.Type.AREA,
                      ((TrendRun) run("<trend id=\"a\" type=\"" + type + "\"/>")).getType(), type);
      }
   }

   @Test
   void sizesStayInTheirRange() throws Exception {
      Map<String, Integer> sizes = Map.of("8", 8, "7", 8, "0", 8, "-5", 8, "64", 64, "65", 64,
                                          "10000", 64, "24", 24, "abc", 16, "", 16);

      for(Map.Entry<String, Integer> size : sizes.entrySet()) {
         assertEquals(size.getValue(), ((IconRun) run(
            "<icon id=\"a\" icon=\"mail\" size=\"" + size.getKey() + "\"/>")).getSize(),
                      size.getKey());
      }

      Map<String, Integer> widths = Map.of("0", 0, "-1", 0, "1", 24, "24", 24, "80", 80,
                                           "1000", 1000, "100000", 1000, "abc", 0, "", 0);

      for(Map.Entry<String, Integer> width : widths.entrySet()) {
         assertEquals(width.getValue(), ((TrendRun) run(
            "<trend id=\"a\" width=\"" + width.getKey() + "\"/>")).getWidth(), width.getKey());
      }

      Map<String, Integer> heights = Map.of("0", 12, "-1", 12, "12", 12, "50", 50, "200", 200,
                                            "100000", 200, "abc", 32, "", 32);

      for(Map.Entry<String, Integer> height : heights.entrySet()) {
         assertEquals(height.getValue(), ((TrendRun) run(
            "<trend id=\"a\" height=\"" + height.getKey() + "\"/>")).getHeight(),
                      height.getKey());
      }
   }

   @Test
   void aSeriesColourIsDropped() throws Exception {
      RunColor series = RunColor.series(SeriesKey.measure("Sum(Sales)"));

      for(TitleRun run : List.of(new IconRun("r1", "mail"),
                                 new TrendRun("r1", TrendRun.Type.LINE)))
      {
         run.setForeground(series);
         assertNull(run.getForeground());
         run.setForeground(RunColor.tone(Tone.GOOD));
         assertEquals(RunColor.tone(Tone.GOOD), run.getForeground());
         String xml = write(titleOf(run));
         assertTrue(xml.contains(" fg=\"tone:good\""), xml);

         TitleRun read = parse(xml.replace("tone:good", series.toAttribute())).getRuns().get(0);
         assertEquals(run.getClass(), read.getClass());
         assertNull(read.getForeground());
         assertFalse(write(titleOf(read)).contains(" fg="));
      }
   }

   @Test
   void everyFieldCountsInEquals() {
      List<Consumer<IconRun>> icons = List.of(
         run -> run.setIconName("bell"), run -> run.setSize(30), run -> run.setCircle(false),
         run -> run.setForeground(null), run -> run.setDriver("1"));

      for(int i = 0; i < icons.size(); i++) {
         IconRun a = fullIcon();
         IconRun b = a.clone();
         assertEquals(a, b);
         assertEquals(a.hashCode(), b.hashCode());
         icons.get(i).accept(b);
         assertNotEquals(a, b, "change " + i);
         assertEquals(fullIcon(), a, "the clone is independent " + i);
      }

      List<Consumer<TrendRun>> trends = List.of(
         run -> run.setType(TrendRun.Type.LINE), run -> run.setEndDot(true),
         run -> run.setWidth(90), run -> run.setHeight(20), run -> run.setForeground(null));

      for(int i = 0; i < trends.size(); i++) {
         TrendRun a = fullTrend();
         TrendRun b = a.clone();
         assertEquals(a, b);
         assertEquals(a.hashCode(), b.hashCode());
         trends.get(i).accept(b);
         assertNotEquals(a, b, "change " + i);
         assertEquals(fullTrend(), a, "the clone is independent " + i);
      }

      assertNotEquals(new IconRun("a", ""), new TrendRun("a", null));
      assertNotEquals(new TrendRun("a", null), new IconRun("a", ""));
   }

   @Test
   void anIconHidesOnlyWithAnEmptyDriver() {
      IconRun icon = new IconRun("r1", "mail");
      icon.setHideWhenEmpty(true);
      assertFalse(icon.isHidden(), "no driver, so nothing is empty");

      icon.setDriver("$(d)");
      icon.getDriver().setRValue(null);
      assertNull(icon.getDriverValue(), "premise: an empty driver");
      assertTrue(icon.isHidden());
      icon.setHideWhenEmpty(false);
      assertFalse(icon.isHidden());
      icon.setHideWhenEmpty(true);
      icon.getDriver().setRValue(5);
      assertFalse(icon.isHidden());

      icon.applyScript(TitleProperty.VISIBLE, false);
      assertTrue(icon.isHidden());
   }

   @Test
   void aTrendHidesOnlyByScript() {
      TrendRun trend = new TrendRun("r1", TrendRun.Type.LINE);
      trend.setHideWhenEmpty(true);
      trend.setDriver("$(d)");
      trend.getDriver().setRValue(null);
      assertFalse(trend.isHidden());

      trend.applyScript(TitleProperty.VISIBLE, false);
      assertTrue(trend.isHidden());
   }

   @Test
   void unnamedRunsAreNumberedByKind() {
      RichTitle title = titleOf(new IconRun("a", "mail"), new TrendRun("b", null),
                                new IconRun("c", "bell"), new TrendRun("d", null));
      assertEquals("a", title.getRunByName("icon1").getId());
      assertEquals("c", title.getRunByName("icon2").getId());
      assertEquals("b", title.getRunByName("trend1").getId());
      assertEquals("d", title.getRunByName("trend2").getId());
   }

   private static void assertCommon(TitleRun read) {
      assertEquals("Roboto-BOLD-13", StyleFont.toString(read.getFont()));
      assertEquals(new Color(0xaa3300), read.getForeground().getColor());
      assertTrue(read.isBreakBefore());
      assertTrue(read.isHideWhenEmpty());
      assertEquals("$(d)", read.getDriver().getDValue());
      assertEquals(List.of("Good"),
                   read.getHighlightGroup().getRules().stream().map(RunHighlight::getName).toList());
   }

   private static IconRun fullIcon() {
      IconRun icon = common(new IconRun("r2", "mail"));
      icon.setSize(24);
      icon.setCircle(true);
      return icon;
   }

   private static TrendRun fullTrend() {
      TrendRun trend = common(new TrendRun("r2", TrendRun.Type.BARS));
      trend.setEndDot(false);
      trend.setWidth(80);
      trend.setHeight(48);
      return trend;
   }

   private static <T extends TitleRun> T common(T run) {
      run.setName("Envelope");
      run.setFont(new StyleFont("Roboto", Font.BOLD, 13));
      run.setForeground(RunColor.fixed(new Color(0xaa3300)));
      run.setBreakBefore(true);
      run.setHideWhenEmpty(true);
      run.setDriver("$(d)");
      RunHighlight good =
         RichTitleRuleFixtures.rule("Good", XSchema.DOUBLE, XCondition.GREATER_THAN, 1.0);
      good.setRunForeground(RunColor.tone(Tone.GOOD));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(good.getName(), good);
      run.setHighlightGroup(group);
      return run;
   }

   private static TitleRun run(String xml) throws Exception {
      return TitleRun.parse(Tool.parseXML(new StringReader(xml)).getDocumentElement());
   }

   private static RichTitle titleOf(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(List.of(runs));
      title.getCells().add(cell);
      return title;
   }

   private static String write(RichTitle title) {
      StringWriter text = new StringWriter();
      PrintWriter writer = new PrintWriter(text);
      title.writeXML(writer);
      writer.flush();
      return text.toString().replace("\r\n", "\n");
   }

   private static RichTitle parse(String xml) throws Exception {
      RichTitle title = new RichTitle();
      title.parseXML(Tool.parseXML(new StringReader(xml)).getDocumentElement());
      return title;
   }
}
