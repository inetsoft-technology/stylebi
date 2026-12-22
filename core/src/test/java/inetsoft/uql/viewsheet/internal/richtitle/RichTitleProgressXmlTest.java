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
import inetsoft.test.SreeHome;
import inetsoft.uql.XCondition;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.awt.Color;
import java.awt.Font;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleProgressXmlTest {
   private static final String VALUE = "=Text1.value < 5 && Text2.value != \"a\" ? 'x' : 1";
   private static final String TARGET = "$(goal)";
   private static final String DRIVER = "=Text1.value - Text2.value";

   @Test
   void everyFieldRoundTrips() throws Exception {
      ProgressRun bar = fullBar("r2");
      RichTitle title = titleOf(new TextRun("r1", "72%"), bar, new TextRun("r3", "Target"));
      String first = write(title);
      RichTitle parsed = parse(first);
      List<TitleRun> runs = parsed.getRuns();

      assertEquals(List.of(TextRun.class, ProgressRun.class, TextRun.class),
                   runs.stream().map(Object::getClass).toList());
      ProgressRun read = (ProgressRun) runs.get(1);
      assertEquals("r2", read.getId());
      assertEquals(VALUE, read.getValue().getDValue());
      assertEquals(TARGET, read.getTarget().getDValue());
      assertFalse(read.isFill());
      assertEquals(120, read.getBarWidth());
      assertEquals(16, read.getBarHeight());
      assertEquals(new Color(0xaa3300), read.getForeground().getColor());
      assertEquals(Tone.NEUTRAL, read.getTrack().getTone());
      assertEquals("No quota set", read.getNullText());
      assertTrue(read.isHideWhenEmpty());
      assertTrue(read.isBreakBefore());
      assertEquals(DRIVER, read.getDriver().getDValue());
      assertEquals("Roboto-BOLD-13", StyleFont.toString(read.getFont()));
      List<RunHighlight> rules = read.getHighlightGroup().getRules();
      assertEquals(List.of("Good", "Close"), rules.stream().map(RunHighlight::getName).toList());
      assertEquals(RunColor.tone(Tone.GOOD), rules.get(0).getRunForeground());
      assertEquals(RunColor.fixed(new Color(0xffb000)), rules.get(1).getRunForeground());
      assertEquals(bar, read);
      assertEquals(bar.hashCode(), read.hashCode());
      assertEquals(title, parsed);
      assertEquals(first, write(parsed), "a second write gives the same string");
   }

   @Test
   void attributesAndChildrenComeInTheirOrder() {
      String xml = write(titleOf(fullBar("r2")));
      int start = xml.indexOf("<progress");
      assertTrue(start >= 0, xml);
      assertEquals("<progress id=\"r2\" barWidth=\"120\" barHeight=\"16\" track=\"tone:neutral\" " +
                   "font=\"Roboto-BOLD-13\" fg=\"#aa3300\" breakBefore=\"true\" " +
                   "hideWhenEmpty=\"true\" nullText=\"No quota set\">\n" +
                   "<value><![CDATA[" + VALUE + "]]></value>" +
                   "<target><![CDATA[" + TARGET + "]]></target>" +
                   "<driver><![CDATA[" + DRIVER + "]]></driver><HighlightGroup",
                   unix(xml.substring(start, xml.indexOf("<HighlightGroup") + 15)));
      assertTrue(unix(xml).matches("(?s).*</HighlightGroup>\\s*</progress>\n.*"), xml);
   }

   @Test
   void defaultsAreNotWritten() throws Exception {
      String xml = unix(write(titleOf(new ProgressRun("r1", "72", "100"))));
      assertTrue(xml.contains("<progress id=\"r1\">\n<value><![CDATA[72]]></value>" +
                              "<target><![CDATA[100]]></target></progress>\n"), xml);

      ProgressRun read = (ProgressRun) parse(xml).getRuns().get(0);
      assertTrue(read.isFill());
      assertEquals(ProgressRun.FILL, read.getBarWidth());
      assertEquals(8, read.getBarHeight());
      assertNull(read.getForeground(), "the fill keeps the default blue");
      assertNull(read.getTrack(), "the track keeps the muted fill");
      assertNull(read.getFont());
      assertEquals(TextRun.DEFAULT_NULL_TEXT, read.getNullText());
      assertFalse(read.isHideWhenEmpty());
      assertFalse(read.isBreakBefore());
      assertNull(read.getDriver());
      assertTrue(read.getHighlightGroup() == null || read.getHighlightGroup().getRules().isEmpty());
      assertEquals(0.72, (Double) read.getDriverValue(), 1e-12, "the driver is the ratio");
   }

   @Test
   void emptyValueAndTargetWriteEmptyChildren() throws Exception {
      String xml = unix(write(titleOf(new ProgressRun("r1", null, null))));
      assertTrue(xml.contains("<progress id=\"r1\">\n<value><![CDATA[]]></value>" +
                              "<target><![CDATA[]]></target></progress>\n"), xml);
      ProgressRun read = (ProgressRun) parse(xml).getRuns().get(0);
      assertEquals("", read.getValue().getDValue());
      assertEquals("", read.getTarget().getDValue());
   }

   @Test
   void valueFormsSurviveAsWritten() throws Exception {
      String[] forms = { "3200000", "=Sum(Sales) < 3 && name != \"a&b\" ? 'q' : 2", "$(goal)" };

      for(String form : forms) {
         ProgressRun bar = new ProgressRun("r1", form, form);
         bar.setDriver(form);
         ProgressRun read = (ProgressRun) parse(write(titleOf(bar))).getRuns().get(0);
         assertEquals(form, read.getValue().getDValue());
         assertEquals(form, read.getTarget().getDValue());
         assertEquals(form, read.getDriver().getDValue());
      }
   }

   @Test
   void tonesStayTones() throws Exception {
      ProgressRun bar = new ProgressRun("r1", "1", "2");
      bar.setForeground(RunColor.tone(Tone.GOOD));
      bar.setTrack(RunColor.tone(Tone.GOOD));
      String xml = write(titleOf(bar));
      assertTrue(xml.contains(" track=\"tone:good\""), xml);
      assertTrue(xml.contains(" fg=\"tone:good\""), xml);
      ProgressRun read = (ProgressRun) parse(xml).getRuns().get(0);
      assertEquals(Tone.GOOD, read.getForeground().getTone());
      assertNull(read.getForeground().getColor());
      assertEquals(Tone.GOOD, read.getTrack().getTone());
      assertNull(read.getTrack().getColor());
   }

   @Test
   void fixedColoursStayFixed() throws Exception {
      ProgressRun bar = new ProgressRun("r1", "1", "2");
      bar.setForeground(RunColor.fixed(new Color(0xaa3300)));
      bar.setTrack(RunColor.fixed(new Color(0x101010)));
      String xml = write(titleOf(bar));
      assertTrue(xml.contains(" track=\"#101010\""), xml);
      assertTrue(xml.contains(" fg=\"#aa3300\""), xml);
      ProgressRun read = (ProgressRun) parse(xml).getRuns().get(0);
      assertEquals(new Color(0xaa3300), read.getForeground().getColor());
      assertEquals(new Color(0x101010), read.getTrack().getColor());
   }

   @Test
   void twoBarsKeepTheirOwnFields() throws Exception {
      ProgressRun fixed = new ProgressRun("r1", "36", "100");
      fixed.setBarWidth(96);
      fixed.setTrack(RunColor.tone(Tone.BAD));
      ProgressRun fill = new ProgressRun("r2", "72", "50");
      fill.setBarHeight(4);
      fill.setNullText("none");
      List<TitleRun> runs = parse(write(titleOf(fixed, fill))).getRuns();

      assertEquals(fixed, runs.get(0));
      assertEquals(fill, runs.get(1));
      ProgressRun a = (ProgressRun) runs.get(0);
      ProgressRun b = (ProgressRun) runs.get(1);
      assertEquals(96, a.getBarWidth());
      assertEquals(8, a.getBarHeight());
      assertEquals(TextRun.DEFAULT_NULL_TEXT, a.getNullText());
      assertTrue(b.isFill());
      assertEquals(4, b.getBarHeight());
      assertNull(b.getTrack());
      assertEquals("none", b.getNullText());
      assertEquals("72", b.getValue().getDValue());
      assertEquals("50", b.getTarget().getDValue());
   }

   @Test
   void storedSizesAreClampedOnParse() throws Exception {
      Object[][] widths = {
         { "0", 0 }, { "-10", 0 }, { "1", 16 }, { "15", 16 }, { "16", 16 }, { "96", 96 },
         { "1000", 1000 }, { "1001", 1000 }, { "99999", 1000 }, { "abc", 0 }, { "12.5", 0 },
         { "", 0 } };

      for(Object[] w : widths) {
         ProgressRun read = parseBar("<progress id=\"r1\" barWidth=\"" + w[0] + "\">" +
                                     "<value>1</value><target>2</target></progress>");
         assertEquals(w[1], read.getBarWidth(), "barWidth " + w[0]);
         assertEquals((int) w[1] == 0, read.isFill(), "barWidth " + w[0]);
      }

      Object[][] heights = {
         { "0", 2 }, { "1", 2 }, { "-3", 2 }, { "2", 2 }, { "8", 8 }, { "16", 16 }, { "17", 16 },
         { "100", 16 }, { "abc", 8 }, { "", 8 } };

      for(Object[] h : heights) {
         ProgressRun read = parseBar("<progress id=\"r1\" barHeight=\"" + h[0] + "\">" +
                                     "<value>1</value><target>2</target></progress>");
         assertEquals(h[1], read.getBarHeight(), "barHeight " + h[0]);
      }

      ProgressRun clamped = parseBar("<progress id=\"r1\" barWidth=\"5\" barHeight=\"40\">" +
                                     "<value>1</value><target>2</target></progress>");
      String xml = write(titleOf(clamped));
      assertTrue(xml.contains(" barWidth=\"16\" barHeight=\"16\""), xml);
   }

   @Test
   void settersClampLikeParse() {
      ProgressRun bar = new ProgressRun("r1", "1", "2");
      bar.setBarWidth(-1);
      assertTrue(bar.isFill());
      bar.setBarWidth(3);
      assertEquals(ProgressRun.MIN_FIXED_WIDTH, bar.getBarWidth());
      bar.setBarWidth(5000);
      assertEquals(ProgressRun.MAX_FIXED_WIDTH, bar.getBarWidth());
      bar.setBarWidth(ProgressRun.DEFAULT_FIXED_WIDTH);
      assertEquals(96, bar.getBarWidth());
      assertFalse(bar.isFill());
      bar.setBarWidth(ProgressRun.FILL);
      assertTrue(bar.isFill());
      bar.setBarHeight(0);
      assertEquals(ProgressRun.MIN_HEIGHT, bar.getBarHeight());
      bar.setBarHeight(99);
      assertEquals(ProgressRun.MAX_HEIGHT, bar.getBarHeight());
      assertEquals(40, ProgressRun.FILL_MIN_WIDTH);
      assertEquals(8, ProgressRun.DEFAULT_HEIGHT);
   }

   @Test
   void seriesColoursAreDropped() throws Exception {
      RunColor series = RunColor.series(SeriesKey.measure("Sum(Sales)"));
      ProgressRun bar = new ProgressRun("r1", "1", "2");
      bar.setForeground(series);
      bar.setTrack(series);
      assertNull(bar.getForeground());
      assertNull(bar.getTrack());
      assertNull(bar.getSeries());

      String attr = series.toAttribute();
      ProgressRun read = parseBar("<progress id=\"r1\" fg=\"" + attr + "\" track=\"" + attr +
                                  "\"><value>1</value><target>2</target></progress>");
      assertNull(read.getForeground());
      assertNull(read.getTrack());
      String xml = write(titleOf(read));
      assertFalse(xml.contains("series:"), xml);
      assertFalse(xml.contains(" fg="), xml);
      assertFalse(xml.contains(" track="), xml);
   }

   @Test
   void equalsHashCodeAndClone() {
      ProgressRun a = fullBar("r2");
      ProgressRun b = fullBar("r2");
      assertEquals(a, b);
      assertEquals(a.hashCode(), b.hashCode());

      ProgressRun copy = a.clone();
      assertEquals(a, copy);
      assertNotSame(a, copy);
      assertNotSame(a.getValue(), copy.getValue());
      assertNotSame(a.getTarget(), copy.getTarget());
      copy.setValue("other");
      copy.setTarget("other");
      assertEquals(VALUE, a.getValue().getDValue());
      assertEquals(TARGET, a.getTarget().getDValue());

      ProgressRun c = fullBar("r2");
      c.setValue("1");
      assertNotEquals(a, c);
      c = fullBar("r2");
      c.setTarget("1");
      assertNotEquals(a, c);
      c = fullBar("r2");
      c.setBarWidth(ProgressRun.FILL);
      assertNotEquals(a, c);
      c = fullBar("r2");
      c.setBarHeight(4);
      assertNotEquals(a, c);
      c = fullBar("r2");
      c.setTrack(null);
      assertNotEquals(a, c);
      c = fullBar("r2");
      c.setNullText(null);
      assertNotEquals(a, c);
      c = fullBar("r2");
      c.setForeground(null);
      assertNotEquals(a, c);
      assertNotEquals(a, fullBar("r9"));

      assertNotEquals(new TextRun("r1", "72"), new ProgressRun("r1", "72", "100"));
      assertNotEquals(new ProgressRun("r1", "72", "100"), new TextRun("r1", "72"));
   }

   @Test
   void theTitleClonesItsBarsDeeply() {
      RichTitle title = titleOf(fullBar("r2"));
      RichTitle copy = title.clone();
      assertEquals(title, copy);
      ProgressRun mine = (ProgressRun) title.getRuns().get(0);
      ProgressRun theirs = (ProgressRun) copy.getRuns().get(0);
      assertNotSame(mine, theirs);
      theirs.setTarget("5");
      assertEquals(TARGET, mine.getTarget().getDValue());
      assertNotEquals(title, copy);
   }

   @Test
   void parseMakesAProgressRun() throws Exception {
      Document doc = Tool.parseXML(new StringReader(
         "<progress id=\"r4\"><value>1</value><target>2</target></progress>"));
      TitleRun run = TitleRun.parse(doc.getDocumentElement());
      assertInstanceOf(ProgressRun.class, run);
      assertEquals("r4", run.getId());
      assertNull(TitleRun.parse(Tool.parseXML(new StringReader("<pace id=\"r5\"/>"))
                                   .getDocumentElement()));
   }

   @Test
   void missingChildrenParseAsEmpty() throws Exception {
      ProgressRun read = parseBar("<progress id=\"r1\"/>");
      assertEquals("", read.getValue().getDValue());
      assertEquals("", read.getTarget().getDValue());
      assertNull(read.ratio());
   }

   @Test
   void anEmptiedMissingTextBehavesAsOnATextRun() throws Exception {
      TextRun text = new TextRun("r1", "x");
      ProgressRun bar = new ProgressRun("r2", "1", "2");
      text.setNullText("");
      bar.setNullText("");
      assertEquals(text.getNullText(), bar.getNullText());
      assertEquals("", bar.getNullText());

      String textXml = write(titleOf(text));
      String barXml = write(titleOf(bar));
      assertTrue(textXml.contains(" nullText=\"\""), textXml);
      assertTrue(barXml.contains(" nullText=\"\""), barXml);

      TextRun textRead = (TextRun) parse(textXml).getRuns().get(0);
      ProgressRun barRead = (ProgressRun) parse(barXml).getRuns().get(0);
      assertEquals(textRead.getNullText(), barRead.getNullText());
      assertEquals(TextRun.DEFAULT_NULL_TEXT, barRead.getNullText(),
                   "an empty attribute reads back as the default, as for a text run");
   }

   @Test
   void titlesWithoutABarWriteNoProgressAndRoundTrip() throws Exception {
      for(String file : new String[] { "gallery-s1.xml", "gallery-s3.xml" }) {
         for(String name : new String[] { "A", "B", "C", "D" }) {
            String xml = write(RichTitleFixtures.pattern(file, name));
            assertFalse(xml.contains("<progress"), file + " " + name);
            assertFalse(xml.contains("barWidth") || xml.contains("<target"), file + " " + name);
            assertEquals(xml, write(parse(xml)), file + " " + name);
         }
      }
   }

   @Test
   void theTitleExecutesAndResetsTheBarsValues() {
      ProgressRun bar = new ProgressRun("r1", "$(v)", "$(t)");
      bar.setDriver("$(d)");
      RichTitle title = titleOf(bar);
      List<?> values = title.getDynamicValues();
      assertEquals(3, values.size());
      assertSame(bar.getValue(), values.get(0));
      assertSame(bar.getTarget(), values.get(1));
      assertSame(bar.getDriver(), values.get(2));

      bar.getValue().setRValue(72);
      bar.getTarget().setRValue(100);
      assertEquals(0.72, bar.ratio(), 1e-12);
      title.resetRuntimeValues();
      assertNull(bar.ratio());
   }

   private static ProgressRun fullBar(String id) {
      ProgressRun bar = new ProgressRun(id, VALUE, TARGET);
      bar.setBarWidth(120);
      bar.setBarHeight(16);
      bar.setForeground(RunColor.fixed(new Color(0xaa3300)));
      bar.setTrack(RunColor.tone(Tone.NEUTRAL));
      bar.setNullText("No quota set");
      bar.setHideWhenEmpty(true);
      bar.setBreakBefore(true);
      bar.setDriver(DRIVER);
      bar.setFont(new StyleFont("Roboto", Font.BOLD, 13));
      RunHighlight good = RichTitleRuleFixtures.rule("Good", XSchema.DOUBLE,
                                                     XCondition.GREATER_THAN, 1.0);
      good.setRunForeground(RunColor.tone(Tone.GOOD));
      RunHighlight close = RichTitleRuleFixtures.rule("Close", XSchema.DOUBLE,
                                                      XCondition.GREATER_THAN, 0.5);
      close.setRunForeground(RunColor.fixed(new Color(0xffb000)));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(good.getName(), good);
      group.addHighlight(close.getName(), close);
      bar.setHighlightGroup(group);
      return bar;
   }

   private static RichTitle titleOf(TitleRun... runs) {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(List.of(runs));
      title.getCells().add(cell);
      return title;
   }

   private static ProgressRun parseBar(String elem) throws Exception {
      return (ProgressRun) parse("<richTitle><cell row=\"0\" col=\"0\">" + elem +
                                 "</cell></richTitle>").getRuns().get(0);
   }

   private static String write(RichTitle title) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      title.writeXML(writer);
      writer.flush();
      return buf.toString();
   }

   private static RichTitle parse(String xml) throws Exception {
      Document doc = Tool.parseXML(new StringReader(xml));
      RichTitle title = new RichTitle();
      title.parseXML(doc.getDocumentElement());
      return title;
   }

   private static String unix(String text) {
      return text.replace("\r\n", "\n");
   }
}
