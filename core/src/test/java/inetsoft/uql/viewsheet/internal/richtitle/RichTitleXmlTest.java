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
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.VSCompositeFormat;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.awt.*;
import java.io.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleXmlTest {
   @Test
   void everyGalleryPatternRoundTrips() throws Exception {
      for(String name : new String[] { "A", "B", "C", "D" }) {
         RichTitle original = pattern(name);
         String first = write(original);
         RichTitle parsed = parse(first);

         assertEquals(original, parsed, "pattern " + name + " must survive a write and parse");
         assertEquals(first, write(parsed), "pattern " + name + " must write the same string twice");
      }
   }

   @Test
   void patternCParsesItsPillCell() throws Exception {
      RichTitle title = pattern("C");
      TitleCell cell = findCell(title, 0, 0);

      assertEquals(2, cell.getRowSpan());
      assertNotNull(cell.getBox());
      assertEquals("#0f766e", cell.getBox().getBackground().toAttribute());
      assertEquals(18, cell.getBox().getRadius());
      assertEquals(new Insets(6, 12, 6, 12), cell.getBox().getPadding());
      assertTrue(cell.getBox().isFill());
      assertFalse(findCell(title, 1, 2).getBox().isFill());

      TitleRun r2 = cell.getRuns().get(1);
      assertEquals("r2", r2.getId());
      assertTrue(r2 instanceof TextRun);
      assertTrue(r2.isBreakBefore());
   }

   @Test
   void theFillFlagRoundTripsAndIsOmittedWhenOff() throws Exception {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "x"));
      CellBox box = new CellBox();
      box.setFill(true);
      cell.setBox(box);
      title.getCells().add(cell);
      String xml = write(title);
      assertTrue(xml.contains("fill=\"true\""), xml);
      assertTrue(findCell(parse(xml), 0, 0).getBox().isFill());

      box.setFill(false);
      xml = write(title);
      assertFalse(xml.contains("fill="), xml);
      assertFalse(findCell(parse(xml), 0, 0).getBox().isFill());
   }

   @Test
   void defaultsWriteNoOptionalAttributes() {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "x"));
      title.getCells().add(cell);
      String xml = write(title);

      for(String name : new String[] { "rowSpan", "colSpan", "hideWhenNarrow", "font", "fg",
                                       "breakBefore", "nullText", "<box" })
      {
         assertFalse(xml.contains(name), name + " must not be written for a default: " + xml);
      }
   }

   @Test
   void cloneIsDeep() throws Exception {
      RichTitle original = pattern("C");
      RichTitle copy = original.clone();
      assertEquals(original, copy);

      ((TextRun) copy.getRuns().get(0)).setValue("changed");
      copy.getColumns().get(0).setWidth(TitleColumn.Width.FILL);
      TitleCell cell = findCell(copy, 0, 0);
      cell.setRowSpan(1);
      cell.getBox().setRadius(3);

      assertEquals(pattern("C"), original);
      assertNotEquals(original, copy);
   }

   @Test
   void equalsSeesEveryField() throws Exception {
      RichTitle base = pattern("B");
      assertEquals(base, pattern("B"));

      RichTitle t = pattern("B");
      t.getColumns().get(1).setAlign(TitleColumn.Align.CENTER);
      assertNotEquals(base, t, "column align");

      t = pattern("B");
      t.getRows().get(0).setVAlign(TitleRow.VAlign.CENTER);
      assertNotEquals(base, t, "row vAlign");

      t = pattern("B");
      findCell(t, 0, 1).setHideWhenNarrow(false);
      assertNotEquals(base, t, "cell hideWhenNarrow");

      t = pattern("B");
      t.getRuns().get(0).setFont(StyleFont.decode("Roboto-BOLD-15"));
      assertNotEquals(base, t, "run font");

      t = pattern("B");
      t.getRuns().get(0).setForeground(RunColor.parse("#112233"));
      assertNotEquals(base, t, "run fg");

      t = pattern("B");
      ((TextRun) t.getRuns().get(0)).setNullText("n/a");
      assertNotEquals(base, t, "nullText");

      t = pattern("B");
      ((TextRun) t.getRuns().get(0)).setFormat(new XFormatInfo("DecimalFormat", "#,##0"));
      assertNotEquals(base, t, "format");
   }

   @Test
   void formatAndNullTextRoundTrip() throws Exception {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      TextRun run = new TextRun("r1", "x");
      run.setFormat(new XFormatInfo("DecimalFormat", "#,##0"));
      run.setNullText("n/a");
      cell.getRuns().add(run);
      title.getCells().add(cell);

      RichTitle parsed = parse(write(title));
      assertEquals(title, parsed);
      assertEquals("n/a", ((TextRun) parsed.getRuns().get(0)).getNullText());
      assertEquals(new XFormatInfo("DecimalFormat", "#,##0"),
                   ((TextRun) parsed.getRuns().get(0)).getFormat());
   }

   @Test
   void anEmptyValueRoundTripsAsEmpty() throws Exception {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", ""));
      title.getCells().add(cell);

      RichTitle parsed = parse(write(title));
      assertEquals("", ((TextRun) parsed.getRuns().get(0)).getValue().getDValue());
      assertEquals(cell, parsed.getCells().get(0));
   }

   @Test
   void aMissingRunIdIsAssigned() throws Exception {
      RichTitle title = parse("<richTitle><cell row=\"0\" col=\"0\">" +
         "<text id=\"r1\"><value><![CDATA[a]]></value></text>" +
         "<text><value><![CDATA[b]]></value></text></cell></richTitle>");

      List<TitleRun> runs = title.getRuns();
      assertEquals(2, runs.size());
      assertFalse(runs.get(1).getId() == null || runs.get(1).getId().isEmpty());
      assertNotEquals(runs.get(0).getId(), runs.get(1).getId());
   }

   @Test
   void aCdataEndAndControlCharactersRoundTrip() throws Exception {
      String value = "=data[idx[0]]>0 ? 'up' : 'down'\u0001";
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      TextRun run = new TextRun("r1", value);
      run.setNullText("n\u0002a");
      cell.getRuns().add(run);
      title.getCells().add(cell);

      // the written XML parses
      TextRun parsed = (TextRun) parse(write(title)).getRuns().get(0);

      assertEquals(Tool.replaceXMLIllegalChars(value), parsed.getValue().getDValue());
      assertEquals("=data[idx[0]]>0 ? 'up' : 'down' ", parsed.getValue().getDValue());
      assertEquals("n a", parsed.getNullText());
   }

   @Test
   void malformedNumbersFallBackToTheirDefaults() throws Exception {
      RichTitle title = parse("<richTitle><column width=\"fill\" align=\"end\"/>" +
         "<row height=\"?\" vAlign=\"center\"/>" +
         "<cell row=\"0\" col=\"x\" rowSpan=\"x\" colSpan=\"1.5\">" +
         "<box bg=\"#0f766e\" radius=\"r\" padding=\"1,a,3,4\"/>" +
         "<text id=\"r99999999999\"><value><![CDATA[a]]></value></text>" +
         "<text><value><![CDATA[b]]></value></text></cell></richTitle>");

      assertEquals(List.of(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.END)),
                   title.getColumns());
      assertEquals(List.of(new TitleRow(0, TitleRow.VAlign.CENTER)), title.getRows());
      TitleCell cell = title.getCells().get(0);
      assertEquals(0, cell.getRow());
      assertEquals(0, cell.getCol());
      assertEquals(1, cell.getRowSpan());
      assertEquals(1, cell.getColSpan());
      assertEquals("#0f766e", cell.getBox().getBackground().toAttribute());
      assertEquals(0, cell.getBox().getRadius());
      assertEquals(new CellBox().getPadding(), cell.getBox().getPadding());
      assertEquals(2, cell.getRuns().size());
      assertEquals("a", ((TextRun) cell.getRuns().get(0)).getValue().getDValue());
      assertEquals("b", ((TextRun) cell.getRuns().get(1)).getValue().getDValue());
      assertNotNull(cell.getRuns().get(1).getId());
   }

   @Test
   void aRepeatedRunIdGetsAFreshId() throws Exception {
      RichTitle title = parse("<richTitle><column width=\"fill\" align=\"start\"/>" +
         "<row height=\"0\" vAlign=\"baseline\"/><cell row=\"0\" col=\"0\">" +
         "<text id=\"r1\"><value><![CDATA[Revenue]]></value></text>" +
         "<text id=\"r1\"><value><![CDATA[ Q3]]></value></text></cell></richTitle>");

      List<TitleRun> runs = title.getRuns();
      assertEquals("r1", runs.get(0).getId());
      assertNotEquals("r1", runs.get(1).getId());

      ResolvedRichTitle rt = RichTitleResolver.resolve(
         title, new VSCompositeFormat(), null, 400, 0, 0, new FakeTextMeasurer());
      List<String> texts = rt.getCells().get(0).getLines().get(0).getRuns().stream()
         .map(ResolvedRun::getText).toList();
      assertEquals(List.of("Revenue", " Q3"), texts);
   }

   @Test
   void nextRunIdNeverReusesAnId() {
      RichTitle title = new RichTitle();
      assertEquals("r1", title.nextRunId());

      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "a"));
      cell.getRuns().add(new TextRun("r3", "b"));
      cell.getRuns().add(new TextRun("title", "c"));
      title.getCells().add(cell);
      assertEquals("r4", title.nextRunId());
   }

   @Test
   void aDeletedHighestIdIsNotReused() {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);

      for(String id : new String[] { "r1", "r2", "r3" }) {
         cell.getRuns().add(new TextRun(id, id));
      }

      title.getCells().add(cell);
      title.repairRunIds();
      cell.getRuns().remove(2);

      assertEquals("r4", title.nextRunId());
   }

   @Test
   void theMarkIsWrittenOnlyAboveTheHighestId() throws Exception {
      RichTitle title = pattern("A");
      assertFalse(write(title).contains("runIdMark"));

      title.repairRunIds();
      TitleCell last = title.getCells().get(title.getCells().size() - 1);
      int highest = title.getRuns().size();
      last.getRuns().remove(last.getRuns().size() - 1);
      String xml = write(title);
      assertTrue(xml.contains("runIdMark=\"" + highest + "\""), xml);

      RichTitle parsed = parse(xml);
      assertEquals("r" + (highest + 1), parsed.nextRunId());
   }

   @Test
   void anExhaustedMarkFallsBackToAFreeId() {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r2147483647", "a"));
      title.getCells().add(cell);

      assertEquals("r1", title.nextRunId());
   }

   @Test
   void aMalformedIdIsReassigned() throws Exception {
      RichTitle title = parse("<richTitle><cell row=\"0\" col=\"0\">" +
         "<text id=\"a b\"><value><![CDATA[x]]></value></text>" +
         "<text id=\"r1\"><value><![CDATA[y]]></value></text></cell></richTitle>");

      assertEquals("r2", title.getRuns().get(0).getId());
      assertEquals("r1", title.getRuns().get(1).getId());
   }

   @Test
   void anUnknownRunElementIsSkipped() throws Exception {
      RichTitle title = parse("<richTitle><cell row=\"0\" col=\"0\">" +
         "<symbol id=\"s1\" name=\"up\"/>" +
         "<text id=\"r1\"><value><![CDATA[a]]></value></text></cell></richTitle>");

      assertEquals(1, title.getCells().size());
      assertEquals(1, title.getCells().get(0).getRuns().size());
      assertEquals("r1", title.getCells().get(0).getRuns().get(0).getId());
   }

   @Test
   void dynamicValuesAreTheRunValuesInReadingOrder() throws Exception {
      RichTitle title = pattern("A");
      List<inetsoft.uql.viewsheet.DynamicValue> values = title.getDynamicValues();

      assertEquals(6, values.size());
      assertEquals("=formatNumber(4.82, '$0.00') + 'M'", values.get(2).getDValue());
      assertEquals("Revenue", values.get(0).getDValue());
      assertEquals("Target $4.50M", values.get(5).getDValue());
   }

   @Test
   void resetClearsRuntimeValues() throws Exception {
      RichTitle title = pattern("A");

      for(TitleRun run : title.getRuns()) {
         ((TextRun) run).getValue().setRValue("x");
      }

      title.resetRuntimeValues();

      for(TitleRun run : title.getRuns()) {
         Object rvalue = ((TextRun) run).getValue().getRValue();
         // a literal design value is its own runtime value; only a script stays null
         assertNotEquals("x", rvalue, "run " + run.getId());
      }

      assertNull(((TextRun) title.getRuns().get(2)).getValue().getRValue());
   }

   @Test
   void runColorParsesOnlyHexColours() {
      RunColor color = RunColor.parse("#0F766E");
      assertEquals(new Color(0x0f766e), color.getColor());
      assertEquals("#0f766e", color.toAttribute());
      assertEquals(RunColor.fixed(new Color(0x0f766e)), color);
      assertNull(RunColor.parse(null));
      assertNull(RunColor.parse(""));
      assertNull(RunColor.parse("pink"));
   }

   @Test
   void aToneColourRoundTripsByName() {
      RunColor good = RunColor.parse("tone:good");
      assertEquals(Tone.GOOD, good.getTone());
      assertEquals("tone:good", good.toAttribute());
      assertNull(good.getColor());
      assertEquals(RunColor.tone(Tone.GOOD), good);
      assertEquals(RunColor.tone(Tone.GOOD).hashCode(), good.hashCode());
      assertNotEquals(RunColor.fixed(new Color(0x19766D)), RunColor.tone(Tone.GOOD));
      assertNotEquals(RunColor.tone(Tone.GOOD), RunColor.fixed(new Color(0x19766D)));
      assertNull(RunColor.parse("tone:pink"));

      RunColor hex = RunColor.parse("#19766d");
      assertEquals(new Color(0x19766d), hex.getColor());
      assertNull(hex.getTone());

      assertEquals(new Color(0x3fbfb2), RunColor.tone(Tone.GOOD).resolve(RunColor.Role.INK, true));
      assertEquals(new Color(0xe0f5f3),
                   RunColor.tone(Tone.GOOD).resolve(RunColor.Role.FILL, false));
      assertEquals(Color.RED, RunColor.fixed(Color.RED).resolve(RunColor.Role.FILL, true));
      assertNull(RunColor.tone(null));
   }

   private static TitleCell findCell(RichTitle title, int row, int col) {
      return title.getCells().stream()
         .filter(c -> c.getRow() == row && c.getCol() == col).findFirst().orElseThrow();
   }

   private static RichTitle pattern(String name) throws Exception {
      return RichTitleFixtures.pattern(name);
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
}
