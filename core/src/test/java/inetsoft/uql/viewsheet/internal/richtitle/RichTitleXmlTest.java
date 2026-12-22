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
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleXmlTest {
   @Test
   void aTextOnlyTitleWritesWhatItWroteBefore() throws Exception {
      assertEquals("""
         <richTitle>
         <column width="fill" align="start"/>
         <column width="auto" align="end"/>
         <row height="0" vAlign="baseline"/>
         <row height="0" vAlign="baseline"/>
         <cell row="0" col="0">
         <text id="r1" font="Roboto-BOLD-13" fg="#4b5563">
         <value><![CDATA[Revenue]]></value></text>
         </cell>
         <cell row="0" col="1">
         <text id="r2" font="Roboto-PLAIN-12" fg="#6b7280">
         <value><![CDATA[Q3 2026]]></value></text>
         </cell>
         <cell row="1" col="0">
         <text id="r3" font="Roboto-BOLD-30">
         <value><![CDATA[=formatNumber(4.82, '$0.00') + 'M']]></value></text>
         <text id="r4" font="Roboto-BOLD-13" fg="#146c2e">
         <value><![CDATA[  +12.4%]]></value></text>
         <text id="r5" font="Roboto-PLAIN-12" fg="#6b7280">
         <value><![CDATA[  vs Q2]]></value></text>
         </cell>
         <cell row="1" col="1">
         <text id="r6" font="Roboto-PLAIN-12" fg="#6b7280">
         <value><![CDATA[Target $4.50M]]></value></text>
         </cell>
         </richTitle>
         """, unix(write(pattern("A"))));
      assertEquals("""
         <richTitle>
         <column width="auto" align="center"/>
         <column width="fill" align="start"/>
         <column width="auto" align="end"/>
         <row height="0" vAlign="baseline"/>
         <row height="0" vAlign="baseline"/>
         <cell row="0" col="0" rowSpan="2">
         <box bg="#0f766e" fg="#ffffff" radius="18" padding="6,12,6,12" fill="true"/>
         <text id="r1" font="Roboto-BOLD-28">
         <value><![CDATA[98.2%]]></value></text>
         <text id="r2" font="Roboto-BOLD-12" breakBefore="true">
         <value><![CDATA[SLA]]></value></text>
         </cell>
         <cell row="0" col="1">
         <text id="r3" font="Roboto-BOLD-16">
         <value><![CDATA[Service uptime]]></value></text>
         </cell>
         <cell row="0" col="2">
         <text id="r4" font="Roboto-PLAIN-12" fg="#6b7280">
         <value><![CDATA[Last 30 days]]></value></text>
         </cell>
         <cell row="1" col="1">
         <text id="r5" font="Roboto-PLAIN-12">
         <value><![CDATA[Target 99.0%   +0.8 pts]]></value></text>
         </cell>
         <cell row="1" col="2">
         <box bg="#fde8e8" fg="#b42318" radius="999" padding="2,8,2,8"/>
         <text id="r6" font="Roboto-BOLD-12">
         <value><![CDATA[Breach]]></value></text>
         </cell>
         </richTitle>
         """, unix(write(pattern("C"))));
   }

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
                                       "breakBefore", "nullText", "<box", "maxLines",
                                       "valueRun", "infoFootnote", "<altText", "<tooltip",
                                       "series:" })
      {
         assertFalse(xml.contains(name), name + " must not be written for a default: " + xml);
      }
   }

   @Test
   void aValueRunAndAWrapCellRoundTrip() throws Exception {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      cell.setMaxLines(2);
      TextRun run = new TextRun("r1", "x");
      run.setValueRun(true);
      cell.getRuns().add(run);
      title.getCells().add(cell);

      String xml = write(title);
      assertTrue(xml.contains("maxLines=\"2\""), xml);
      assertTrue(xml.contains("<text id=\"r1\" valueRun=\"true\""), xml);

      RichTitle back = parse(xml);
      assertEquals(title, back);
      assertEquals(2, findCell(back, 0, 0).getMaxLines());
      assertTrue(((TextRun) back.getRuns().get(0)).isValueRun());
   }

   @Test
   void aBadgeNeverCarriesValueRun() throws Exception {
      RichTitle title = parse("<richTitle><cell row=\"0\" col=\"0\">" +
         "<badge id=\"b1\" valueRun=\"true\"><value><![CDATA[OK]]></value></badge>" +
         "</cell></richTitle>");
      BadgeRun badge = (BadgeRun) title.getRuns().get(0);
      assertFalse(badge.isValueRun());
      assertFalse(write(title).contains("valueRun"));

      badge.setValueRun(true);
      assertFalse(badge.isValueRun());
   }

   @Test
   void maxLinesLoadsAsOneOrTwo() throws Exception {
      String[] values = { "3", "2", "0", "x", "1" };
      int[] expected = { 2, 2, 1, 1, 1 };

      for(int i = 0; i < values.length; i++) {
         RichTitle title = parse("<richTitle><cell row=\"0\" col=\"0\" maxLines=\"" +
            values[i] + "\"><text id=\"r1\"><value><![CDATA[x]]></value></text>" +
            "</cell></richTitle>");
         assertEquals(expected[i], findCell(title, 0, 0).getMaxLines(), values[i]);
      }

      TitleCell cell = new TitleCell(0, 0);
      assertEquals(1, cell.getMaxLines());
      cell.setMaxLines(5);
      assertEquals(2, cell.getMaxLines());
      cell.setMaxLines(-1);
      assertEquals(1, cell.getMaxLines());
   }

   @Test
   void equalsSeesMaxLinesAndValueRun() throws Exception {
      RichTitle base = pattern("B");
      RichTitle t = pattern("B");
      findCell(t, 0, 1).setMaxLines(2);
      assertNotEquals(base, t, "cell maxLines");
      assertNotEquals(base.hashCode(), t.hashCode());

      t = pattern("B");
      ((TextRun) t.getRuns().get(0)).setValueRun(true);
      assertNotEquals(base, t, "run valueRun");
   }

   @Test
   void cloneKeepsMaxLinesAndValueRun() {
      TitleCell cell = new TitleCell(0, 0);
      cell.setMaxLines(2);
      TextRun run = new TextRun("r1", "x");
      run.setValueRun(true);
      cell.getRuns().add(run);

      TitleCell copy = cell.clone();
      assertEquals(2, copy.getMaxLines());
      assertTrue(((TextRun) copy.getRuns().get(0)).isValueRun());
      assertEquals(cell, copy);
   }

   @Test
   void spaceBeforeIsWrittenOnlyWhenSet() throws Exception {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      TextRun first = new TextRun("r1", "Weekly Active Base");
      TextRun second = new TextRun("r2", "Text");
      cell.getRuns().add(first);
      cell.getRuns().add(second);
      title.getCells().add(cell);
      RichTitle plain = title.clone();

      assertFalse(second.isSpaceBefore());
      assertEquals("""
         <richTitle>
         <cell row="0" col="0">
         <text id="r1">
         <value><![CDATA[Weekly Active Base]]></value></text>
         <text id="r2">
         <value><![CDATA[Text]]></value></text>
         </cell>
         </richTitle>
         """, unix(write(title)));

      second.setSpaceBefore(true);
      String xml = write(title);
      assertTrue(xml.contains("<text id=\"r2\" spaceBefore=\"true\">"), xml);
      assertFalse(xml.contains("<text id=\"r1\" spaceBefore"), xml);

      RichTitle back = parse(xml);
      assertFalse(((TextRun) back.getRuns().get(0)).isSpaceBefore());
      assertTrue(((TextRun) back.getRuns().get(1)).isSpaceBefore());
      assertEquals(title, back);
      assertEquals(xml, write(back));

      assertNotEquals(plain, title);
      assertNotEquals(plain.hashCode(), title.hashCode());
      TextRun copy = second.clone();
      assertTrue(copy.isSpaceBefore());
      assertEquals(second, copy);
   }

   @Test
   void signedIsWrittenOnlyWhenSet() throws Exception {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      TextRun text = new TextRun("r1", "1");
      BadgeRun badge = new BadgeRun("r2", "2");
      badge.setLeading(SymbolShape.AUTO);
      cell.getRuns().add(text);
      cell.getRuns().add(badge);
      title.getCells().add(cell);
      RichTitle plain = title.clone();
      assertEquals("""
         <richTitle>
         <cell row="0" col="0">
         <text id="r1">
         <value><![CDATA[1]]></value></text>
         <badge id="r2" leading="auto">
         <value><![CDATA[2]]></value></badge>
         </cell>
         </richTitle>
         """, unix(write(title)));

      for(TextRun run : java.util.List.of(text, badge)) {
         assertFalse(run.isSigned());
         run.setSigned(true);
         assertTrue(run.clone().isSigned());
         assertEquals(run, run.clone());
      }

      String xml = write(title);
      assertTrue(xml.contains("<text id=\"r1\" signed=\"true\">"), xml);
      assertTrue(xml.contains("<badge id=\"r2\" leading=\"auto\" signed=\"true\">"), xml);
      RichTitle back = parse(xml);
      assertTrue(((TextRun) back.getRun("r1")).isSigned());
      assertTrue(((TextRun) back.getRun("r2")).isSigned());
      assertEquals(title, back);
      assertEquals(xml, write(back));

      for(int i = 0; i < 2; i++) {
         assertNotEquals(plain.getRuns().get(i), title.getRuns().get(i));
         assertNotEquals(plain.getRuns().get(i).hashCode(), title.getRuns().get(i).hashCode());
      }
   }

   @Test
   void aBadgeNeverCarriesSpaceBefore() throws Exception {
      RichTitle title = parse("<richTitle><cell row=\"0\" col=\"0\">" +
         "<badge id=\"b1\" spaceBefore=\"true\"><value><![CDATA[OK]]></value></badge>" +
         "</cell></richTitle>");
      BadgeRun badge = (BadgeRun) title.getRuns().get(0);
      assertFalse(badge.isSpaceBefore());
      assertFalse(write(title).contains("spaceBefore"));

      badge.setSpaceBefore(true);
      assertFalse(badge.isSpaceBefore());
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
         "<sparkline id=\"s1\" name=\"up\"/>" +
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

   @Test
   void aSymbolRoundTrips() throws Exception {
      RichTitle title = parse("<richTitle><cell row=\"0\" col=\"0\">" +
         "<symbol id=\"r1\" shape=\"auto\" fg=\"tone:good\">" +
         "<driver><![CDATA[=delta]]></driver></symbol></cell></richTitle>");

      SymbolRun symbol = (SymbolRun) title.getRuns().get(0);
      assertEquals("r1", symbol.getId());
      assertEquals(SymbolShape.AUTO, symbol.getShape());
      assertEquals(RunColor.tone(Tone.GOOD), symbol.getForeground());
      assertEquals("=delta", symbol.getDriver().getDValue());

      String xml = write(title);
      assertTrue(xml.contains("<symbol id=\"r1\" shape=\"auto\" fg=\"tone:good\""), xml);
      assertTrue(xml.contains("<driver><![CDATA[=delta]]></driver>"), xml);
      assertEquals(title, parse(xml));
   }

   @Test
   void anEmptiedDriverCountsAsNoDriver() {
      SymbolRun plain = new SymbolRun("r1", SymbolShape.AUTO);
      SymbolRun emptied = new SymbolRun("r1", SymbolShape.AUTO);
      emptied.setDriver("-1");
      emptied.getDriver().setDValue("");

      String xml = write(titleOf(emptied));
      assertEquals(write(titleOf(plain)), xml);
      assertTrue(unix(xml).contains("<symbol id=\"r1\" shape=\"auto\"/>\n"), xml);
      assertEquals(List.of(), emptied.getDynamicValues());

      BadgeRun badge = new BadgeRun("r2", "5");
      badge.setLeading(SymbolShape.AUTO);
      badge.setDriver("-1");
      badge.getDriver().setDValue("");
      assertEquals(SymbolShape.UP, badge.leadingDirection());
      assertEquals(List.of(badge.getValue()), badge.getDynamicValues());
   }

   @Test
   void aBadgeRoundTrips() throws Exception {
      RichTitle title = parse("<richTitle><cell row=\"0\" col=\"0\">" +
         "<badge id=\"r2\" leading=\"up\" bg=\"tone:warning\" fg=\"#123456\" " +
         "font=\"Roboto-BOLD-12\" nullText=\"n/a\"><value><![CDATA[Stalled]]></value>" +
         "<XFormatInfo><format><![CDATA[DecimalFormat]]></format>" +
         "<formatSpec><![CDATA[#,##0]]></formatSpec></XFormatInfo></badge>" +
         "</cell></richTitle>");

      String xml = write(title);
      assertFalse(xml.contains("driver"), xml);
      BadgeRun badge = (BadgeRun) parse(xml).getRuns().get(0);

      assertEquals("r2", badge.getId());
      assertEquals(SymbolShape.UP, badge.getLeading());
      assertEquals(RunColor.tone(Tone.WARNING), badge.getBackground());
      assertEquals(RunColor.parse("#123456"), badge.getForeground());
      assertEquals(StyleFont.toString(StyleFont.decode("Roboto-BOLD-12")),
                   StyleFont.toString(badge.getFont()));
      assertEquals("n/a", badge.getNullText());
      assertEquals("Stalled", badge.getValue().getDValue());
      assertEquals(new XFormatInfo("DecimalFormat", "#,##0"), badge.getFormat());
      assertNull(badge.getDriver());
      assertEquals(title.getRuns().get(0), badge);
   }

   @Test
   void anUnknownShapeOrToneLoadsAsTheDefault() throws Exception {
      RichTitle title = parse("<richTitle><cell row=\"0\" col=\"0\">" +
         "<symbol id=\"r1\" shape=\"sideways\" fg=\"tone:pink\"/>" +
         "<badge id=\"r2\" leading=\"sideways\"><value><![CDATA[x]]></value></badge>" +
         "<symbol id=\"r3\"/></cell></richTitle>");
      List<TitleRun> runs = title.getRuns();

      assertEquals(SymbolShape.AUTO, ((SymbolRun) runs.get(0)).getShape());
      assertNull(runs.get(0).getForeground());
      assertNull(((BadgeRun) runs.get(1)).getLeading());
      assertEquals(SymbolShape.AUTO, ((SymbolRun) runs.get(2)).getShape());
   }

   @Test
   void theS3GalleryRoundTrips() throws Exception {
      for(String name : new String[] { "A", "B", "C", "D" }) {
         RichTitle original = RichTitleFixtures.pattern("gallery-s3.xml", name);
         String first = write(original);
         RichTitle parsed = parse(first);

         assertEquals(original, parsed, "pattern " + name + " must survive a write and parse");
         assertEquals(first, write(parsed), "pattern " + name + " must write the same string twice");
      }

      RichTitle a = RichTitleFixtures.pattern("gallery-s3.xml", "A");
      BadgeRun change = (BadgeRun) a.getRuns().get(3);
      assertEquals(SymbolShape.AUTO, change.getLeading());
      assertEquals(RunColor.tone(Tone.GOOD), change.getBackground());
      assertEquals("0.124", change.getDriver().getDValue());

      List<TitleRun> b = RichTitleFixtures.pattern("gallery-s3.xml", "B").getRuns();
      assertEquals(10, b.size());
      assertEquals("0.031", ((SymbolRun) b.get(3)).getDriver().getDValue());
      assertEquals(RunColor.tone(Tone.BAD), b.get(5).getForeground());
      assertEquals(SymbolShape.FLAT, ((SymbolRun) b.get(7)).getShape());
      assertNull(b.get(7).getDriver());

      TitleCell chips = findCell(RichTitleFixtures.pattern("gallery-s3.xml", "D"), 2, 0);
      assertEquals(3, chips.getRuns().size());

      for(TitleRun run : chips.getRuns()) {
         assertInstanceOf(BadgeRun.class, run);
      }

      BadgeRun stalled = (BadgeRun) chips.getRuns().get(2);
      assertEquals("Stalled 2", stalled.getValue().getDValue());
      assertNull(stalled.getBackground());
      assertNull(stalled.getForeground());
      assertNull(stalled.getLeading());
   }

   @Test
   void aTextRunKeepsItsDriver() throws Exception {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      TextRun run = new TextRun("r1", "12.4%");
      run.setFormat(new XFormatInfo("DecimalFormat", "#,##0"));
      run.setDriver("=delta");
      cell.getRuns().add(run);
      title.getCells().add(cell);

      String xml = unix(write(title));
      assertTrue(xml.contains("</XFormatInfo>\n<driver><![CDATA[=delta]]></driver></text>"), xml);
      RichTitle parsed = parse(xml);
      assertEquals(title, parsed);
      assertEquals("=delta", parsed.getRuns().get(0).getDriver().getDValue());

      TextRun other = run.clone();
      other.setDriver("=other");
      assertNotEquals(run, other);
      other.setDriver(null);
      assertNull(other.getDriver());
      assertNotEquals(run, other);
      run.setDriver("");
      assertNull(run.getDriver());
      assertEquals(run, other);
      assertEquals(run.hashCode(), other.hashCode());
   }

   @Test
   void equalsSeesTheSymbolAndBadgeFields() {
      assertNotEquals(new SymbolRun("r1", SymbolShape.UP), new SymbolRun("r1", SymbolShape.DOWN));
      assertEquals(new SymbolRun("r1", null), new SymbolRun("r1", SymbolShape.AUTO));

      BadgeRun base = new BadgeRun("r1", "x");
      assertNotEquals(new TextRun("r1", "x"), base);
      assertNotEquals(base, new TextRun("r1", "x"));

      BadgeRun led = base.clone();
      led.setLeading(SymbolShape.UP);
      assertNotEquals(base, led);

      BadgeRun filled = base.clone();
      filled.setBackground(RunColor.tone(Tone.GOOD));
      assertNotEquals(base, filled);

      BadgeRun same = new BadgeRun("r1", "x");
      same.setLeading(SymbolShape.UP);
      same.setBackground(RunColor.tone(Tone.GOOD));
      filled.setLeading(SymbolShape.UP);
      assertEquals(same, filled);
      assertEquals(same.hashCode(), filled.hashCode());
   }

   @Test
   void aCloneKeepsItsOwnDriver() {
      RichTitle original = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      SymbolRun symbol = new SymbolRun("r1", SymbolShape.AUTO);
      symbol.setDriver("1");
      symbol.setForeground(RunColor.tone(Tone.GOOD));
      cell.getRuns().add(symbol);
      original.getCells().add(cell);

      RichTitle copy = original.clone();
      assertEquals(original, copy);
      SymbolRun copied = (SymbolRun) copy.getRuns().get(0);
      copied.getDriver().setDValue("2");
      copied.setForeground(RunColor.tone(Tone.BAD));

      assertEquals("1", symbol.getDriver().getDValue());
      assertEquals(RunColor.tone(Tone.GOOD), symbol.getForeground());
      assertNotEquals(original, copy);
   }

   @Test
   void everyNewSettingRoundTrips() throws Exception {
      BadgeRun badge = new BadgeRun("r1", "Better");
      badge.setHideWhenEmpty(true);
      badge.setPolarity(Polarity.HIGHER_WORSE);
      badge.setShowStateWord(true);
      badge.setLeading(SymbolShape.AUTO);
      badge.setLeadingDriver("=vsLastQuarter");
      badge.setDriver("=vsPlan");
      badge.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_WORSE));
      RichTitle title = titleOf(badge);
      String xml = write(title);

      assertTrue(xml.contains("hideWhenEmpty=\"true\""), xml);
      assertTrue(xml.contains("polarity=\"higherWorse\""), xml);
      assertTrue(xml.contains("stateWord=\"true\""), xml);
      assertTrue(xml.indexOf("<driver>") < xml.indexOf("<leadingDriver>"), xml);
      assertTrue(xml.indexOf("<leadingDriver>") < xml.indexOf("<HighlightGroup>"), xml);
      assertTrue(xml.indexOf("<HighlightGroup>") < xml.indexOf("</badge>"), xml);

      RichTitle parsed = parse(xml);
      assertEquals(title, parsed);
      assertEquals(xml, write(parsed));
      BadgeRun back = (BadgeRun) parsed.getRuns().get(0);
      assertEquals("=vsLastQuarter", back.getLeadingDriver().getDValue());
      assertEquals(Polarity.HIGHER_WORSE, back.getPolarity());
      assertEquals(2, back.getHighlightGroup().getRules().size());
   }

   @Test
   void defaultsWriteNothingNew() throws Exception {
      String xml = write(RichTitleFixtures.pattern("gallery-s3.xml", "A"));
      RichTitle parsed = parse(xml);
      assertEquals(xml, write(parsed));

      for(String name : new String[] { "hideWhenEmpty", "polarity", "stateWord", "leadingDriver",
                                       "HighlightGroup" }) {
         assertFalse(xml.contains(name), name);
      }

      TextRun text = new TextRun("r1", "x");
      text.setHighlightGroup(new RunHighlightGroup());
      assertFalse(write(titleOf(text)).contains("HighlightGroup"));
   }

   @Test
   void anUnknownPolarityLoadsAsNone() throws Exception {
      BadgeRun badge = new BadgeRun("r1", "x");
      badge.setPolarity(Polarity.HIGHER_BETTER);
      String xml = write(titleOf(badge)).replace("higherBetter", "sideways");
      assertNull(((BadgeRun) parse(xml).getRuns().get(0)).getPolarity());
      assertEquals(Polarity.HIGHER_WORSE, Polarity.of("HIGHERWORSE"));
      assertNull(Polarity.of(null));
   }

   @Test
   void aCloneKeepsItsOwnRulesAndMatch() {
      TextRun run = new TextRun("r1", "x");
      run.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_BETTER));
      run.setMatchName("Better");
      TextRun copy = run.clone();

      assertEquals("Better", copy.getMatch().getName());
      copy.getHighlightGroup().removeHighlight("Better");
      assertNull(copy.getMatch());
      assertNotNull(run.getMatch());
      assertEquals(2, run.getHighlightGroup().getRules().size());
   }

   @Test
   void matchIsNullWithoutGroupNameOrRule() {
      TextRun run = new TextRun("r1", "x");
      run.setMatchName("Better");
      assertNull(run.getMatch());
      run.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_BETTER));
      run.setMatchName(null);
      assertNull(run.getMatch());
      run.setMatchName("Nope");
      assertNull(run.getMatch());
   }

   @Test
   void resetClearsTheMatch() {
      TextRun run = new TextRun("r1", "x");
      run.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_BETTER));
      run.setMatchName("Better");
      assertNotNull(run.getMatch());
      run.resetRuntimeValues();
      assertNull(run.getMatch());
   }

   @Test
   void theMatchIsNotPartOfEqualsOrXml() {
      TextRun a = new TextRun("r1", "x");
      a.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_BETTER));
      TextRun b = a.clone();
      b.setMatchName("Worse");
      assertEquals(a, b);
      assertEquals(a.hashCode(), b.hashCode());
      assertEquals(write(titleOf(a)), write(titleOf(b)));

      b.setHideWhenEmpty(true);
      assertNotEquals(a, b);
      b.setHideWhenEmpty(false);
      b.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_WORSE));
      assertNotEquals(a, b);
   }

   @Test
   void hiddenFollowsTheDriverOrTheValue() {
      TextRun text = new TextRun("r1", "=null");
      text.setHideWhenEmpty(true);
      text.getValue().setRValue(null);
      assertTrue(text.isHidden());

      text.setDriver("1");
      text.getDriver().setRValue(Double.NaN);
      assertTrue(text.isHidden());
      text.getDriver().setRValue(Double.POSITIVE_INFINITY);
      assertTrue(text.isHidden());
      text.getDriver().setRValue(Double.NEGATIVE_INFINITY);
      assertTrue(text.isHidden());
      text.getDriver().setRValue(0);
      assertFalse(text.isHidden());
      text.getDriver().setRValue(Double.NaN);
      text.setHideWhenEmpty(false);
      assertFalse(text.isHidden());

      SymbolRun symbol = new SymbolRun("r2", SymbolShape.AUTO);
      symbol.setHideWhenEmpty(true);
      assertTrue(symbol.isHidden());
   }

   @Test
   void theLeadingSymbolFollowsItsOwnDriver() {
      BadgeRun badge = new BadgeRun("r1", "x");
      badge.setLeading(SymbolShape.AUTO);
      badge.setDriver("5");
      badge.getDriver().setRValue(5);
      badge.setLeadingDriver("-1");
      badge.getLeadingDriver().setRValue(-1);
      assertEquals(SymbolShape.DOWN, badge.leadingDirection());

      badge.setLeadingDriver("");
      assertNull(badge.getLeadingDriver());
      assertEquals(SymbolShape.UP, badge.leadingDirection());
   }

   @Test
   void theLeadingDriverIsADynamicValueAfterTheDriver() {
      BadgeRun badge = new BadgeRun("r1", "x");
      badge.setDriver("1");
      assertEquals(2, badge.getDynamicValues().size());
      badge.setLeadingDriver("2");
      assertEquals(3, badge.getDynamicValues().size());
      assertSame(badge.getLeadingDriver(), badge.getDynamicValues().get(2));

      badge.getLeadingDriver().setRValue(7);
      badge.resetRuntimeValues();
      assertEquals("2", badge.getLeadingDriver().getRValue());

      BadgeRun copy = badge.clone();
      copy.getLeadingDriver().setDValue("9");
      assertEquals("2", badge.getLeadingDriver().getDValue());
      assertNotEquals(badge, copy);
   }

   @Test
   void theStateWordIsTheMatchName() {
      BadgeRun badge = new BadgeRun("r1", "x");
      badge.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_WORSE));
      badge.setMatchName("Worse");
      badge.setShowStateWord(true);
      assertEquals("Worse", badge.stateWord());

      badge.setShowStateWord(false);
      assertNull(badge.stateWord());
      badge.setShowStateWord(true);
      badge.setMatchName(null);
      assertNull(badge.stateWord());
   }

   @Test
   void aTitleListsItsRunsVariables() {
      RichTitle title = new RichTitle();
      assertFalse(title.hasRules());
      assertEquals(0, title.getAllVariables().length);

      TextRun run = new TextRun("r1", "x");
      run.setHighlightGroup(new RunHighlightGroup());
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(run);
      title.getCells().add(cell);
      assertFalse(title.hasRules());

      run.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_BETTER));
      assertTrue(title.hasRules());
      assertEquals(0, title.getAllVariables().length);
   }

   @Test
   void aSeriesColourRoundTrips() throws Exception {
      TextRun west = new TextRun("r1", "West");
      west.setForeground(RunColor.series(SeriesKey.value("Region", "West")));
      String xml = write(titleOf(west));
      assertTrue(xml.contains("fg=\"series:f=Region;v=West\""), xml);
      assertEquals(titleOf(west), parse(xml));
      assertEquals(SeriesKey.value("Region", "West"),
                   ((TextRun) parse(xml).getRuns().get(0)).getForeground().getSeries());

      TextRun measure = new TextRun("r1", "Sales");
      measure.setForeground(RunColor.series(SeriesKey.measure("Sum(Sales)")));
      xml = write(titleOf(measure));
      assertTrue(xml.contains("fg=\"series:m=Sum%28Sales%29\""), xml);
      assertEquals(titleOf(measure), parse(xml));

      TextRun multi = new TextRun("r1", "West");
      multi.setForeground(RunColor.series(SeriesKey.value("Sum(Sales)", "Region", "West")));
      xml = write(titleOf(multi));
      assertTrue(xml.contains("fg=\"series:f=Region;v=West;m=Sum%28Sales%29\""), xml);
      assertEquals(titleOf(multi), parse(xml));
   }

   @Test
   void aMalformedSeriesColourLoadsAsNoColour() throws Exception {
      TextRun run = new TextRun("r1", "x");
      run.setForeground(RunColor.series(SeriesKey.value("Region", "West")));
      String xml = write(titleOf(run)).replace("series:f=Region;v=West", "series:f=Region");
      assertNull(parse(xml).getRuns().get(0).getForeground());
   }

   @Test
   void anInfoSymbolWithATooltipRoundTrips() throws Exception {
      SymbolRun run = new SymbolRun("r1", SymbolShape.INFO);
      run.setTooltipValue("Revenue this month");
      String xml = unix(write(titleOf(run)));

      assertTrue(xml.contains("<symbol id=\"r1\" shape=\"info\">\n<tooltip><![CDATA[Revenue " +
                              "this month]]></tooltip></symbol>"), xml);
      assertEquals(titleOf(run), parse(xml));
      assertEquals("Revenue this month",
                   ((SymbolRun) parse(xml).getRuns().get(0)).getTooltipValue());
   }

   @Test
   void altTextAndInfoFootnoteRoundTrip() throws Exception {
      RichTitle title = titleOf(new TextRun("r1", "x"));
      title.setAltTextValue("Revenue up");
      title.setInfoFootnote(true);
      String xml = unix(write(title));

      assertTrue(xml.startsWith("<richTitle infoFootnote=\"true\">\n" +
                                "<altText><![CDATA[Revenue up]]></altText>\n"), xml);
      RichTitle parsed = parse(xml);
      assertEquals(title, parsed);
      assertTrue(parsed.isInfoFootnote());
      assertEquals("Revenue up", parsed.getAltTextValue());
   }

   @Test
   void getDynamicValuesIncludesTooltipAndAltText() {
      SymbolRun symbol = new SymbolRun("r1", SymbolShape.INFO);
      symbol.setTooltipValue("tip");
      RichTitle title = titleOf(symbol);
      title.setAltTextValue("alt");

      assertEquals(List.of(symbol.getTooltip(), title.getAltText()), title.getDynamicValues());
      assertEquals(symbol.getTooltip(), symbol.getDynamicValues().get(0));
   }

   @Test
   void resetClearsTooltipAndAltText() {
      SymbolRun symbol = new SymbolRun("r1", SymbolShape.INFO);
      symbol.setTooltipValue("tip");
      RichTitle title = titleOf(symbol);
      title.setAltTextValue("alt");
      symbol.getTooltip().setRValue("a");
      title.getAltText().setRValue("b");
      assertEquals("a", symbol.getTooltipText());
      assertEquals("b", title.getAltTextText());

      title.resetRuntimeValues();
      assertEquals("tip", symbol.getTooltipText());
      assertEquals("alt", title.getAltTextText());
   }

   @Test
   void equalsSeesTheNewFields() {
      SymbolRun symbol = new SymbolRun("r1", SymbolShape.INFO);
      symbol.setTooltipValue("tip");
      RichTitle title = titleOf(symbol);
      title.setAltTextValue("alt");
      assertEquals(title, title.clone());
      assertEquals(title.hashCode(), title.clone().hashCode());

      RichTitle copy = title.clone();
      ((SymbolRun) copy.getRuns().get(0)).setTooltipValue("other");
      assertNotEquals(title, copy);

      copy = title.clone();
      copy.setAltTextValue("other");
      assertNotEquals(title, copy);

      copy = title.clone();
      copy.setInfoFootnote(true);
      assertNotEquals(title, copy);

      TextRun a = new TextRun("r1", "x");
      a.setForeground(RunColor.series(SeriesKey.value("Region", "West")));
      RichTitle one = titleOf(a);
      RichTitle two = one.clone();
      two.getRuns().get(0).setForeground(RunColor.series(SeriesKey.value("Region", "East")));
      assertNotEquals(one, two);
   }

   @Test
   void cloneCopiesTooltipAndAltTextDeeply() {
      SymbolRun symbol = new SymbolRun("r1", SymbolShape.INFO);
      symbol.setTooltipValue("tip");
      RichTitle title = titleOf(symbol);
      title.setAltTextValue("alt");
      RichTitle copy = title.clone();

      assertNotSame(title.getAltText(), copy.getAltText());
      assertNotSame(symbol.getTooltip(), ((SymbolRun) copy.getRuns().get(0)).getTooltip());
   }

   @Test
   void hasInfoAndHasSeriesReadTheRuns() {
      RichTitle plain = titleOf(new TextRun("r1", "x"));
      assertFalse(plain.hasInfo());
      assertFalse(plain.hasSeries());

      assertTrue(titleOf(new SymbolRun("r1", SymbolShape.INFO)).hasInfo());
      assertFalse(titleOf(new SymbolRun("r1", SymbolShape.DOT)).hasInfo());

      TextRun run = new TextRun("r1", "x");
      run.setForeground(RunColor.series(SeriesKey.measure("Sum(Sales)")));
      assertTrue(titleOf(run).hasSeries());
   }

   @Test
   void cellAlignmentRoundTripsAndIsOmittedWhenUnset() throws Exception {
      RichTitle title = titleOf(new TextRun("r1", "x"));
      TitleCell cell = findCell(title, 0, 0);
      cell.setAlign(TitleColumn.Align.CENTER);
      cell.setVAlign(TitleCell.VAlign.END);
      String xml = write(title);

      assertTrue(xml.contains("<cell row=\"0\" col=\"0\" align=\"center\" vAlign=\"end\">"), xml);
      RichTitle parsed = parse(xml);
      assertEquals(title, parsed);
      assertEquals(TitleColumn.Align.CENTER, findCell(parsed, 0, 0).getAlign());
      assertEquals(TitleCell.VAlign.END, findCell(parsed, 0, 0).getVAlign());

      cell.setAlign(null);
      cell.setVAlign(null);
      assertTrue(write(title).contains("<cell row=\"0\" col=\"0\">"));
   }

   @Test
   void cellAlignmentLoadsUnknownAndBaselineAsAuto() throws Exception {
      for(String value : new String[] { "baseline", "x", "" }) {
         assertNull(findCell(parse(cellXml("vAlign", value)), 0, 0).getVAlign(), value);
      }

      for(String value : new String[] { "x", "" }) {
         assertNull(findCell(parse(cellXml("align", value)), 0, 0).getAlign(), value);
      }

      assertEquals(TitleColumn.Align.CENTER,
                   findCell(parse(cellXml("align", "CENTER")), 0, 0).getAlign());
      assertEquals(TitleCell.VAlign.CENTER,
                   findCell(parse(cellXml("vAlign", "CENTER")), 0, 0).getVAlign());
   }

   @Test
   void equalsAndHashCodeSeeCellAlignment() throws Exception {
      RichTitle base = pattern("B");
      RichTitle horizontal = pattern("B");
      findCell(horizontal, 0, 1).setAlign(TitleColumn.Align.END);
      RichTitle vertical = pattern("B");
      findCell(vertical, 0, 1).setVAlign(TitleCell.VAlign.CENTER);

      assertNotEquals(base, horizontal);
      assertNotEquals(base.hashCode(), horizontal.hashCode());
      assertNotEquals(base, vertical);
      assertNotEquals(base.hashCode(), vertical.hashCode());
   }

   @Test
   void cloneKeepsCellAlignment() {
      TitleCell cell = new TitleCell(0, 0);
      cell.setAlign(TitleColumn.Align.START);
      cell.setVAlign(TitleCell.VAlign.CENTER);
      TitleCell copy = cell.clone();

      assertEquals(TitleColumn.Align.START, copy.getAlign());
      assertEquals(TitleCell.VAlign.CENTER, copy.getVAlign());
      assertEquals(cell, copy);
   }

   @Test
   void everyCellAlignmentCombinationRoundTrips() throws Exception {
      TitleColumn.Align[] horizontal = {
         null, TitleColumn.Align.START, TitleColumn.Align.CENTER, TitleColumn.Align.END };
      TitleCell.VAlign[] vertical = {
         null, TitleCell.VAlign.START, TitleCell.VAlign.CENTER, TitleCell.VAlign.END };

      for(TitleColumn.Align h : horizontal) {
         for(TitleCell.VAlign v : vertical) {
            RichTitle title = pattern("B");
            findCell(title, 0, 0).setAlign(h);
            findCell(title, 0, 0).setVAlign(v);
            String first = write(title);
            RichTitle parsed = parse(first);

            assertEquals(title, parsed, h + "/" + v);
            assertEquals(first, write(parsed), h + "/" + v);
         }
      }

      RichTitle title = pattern("B");
      TitleCell outside = new TitleCell(5, 0);
      outside.setAlign(TitleColumn.Align.END);
      outside.setVAlign(TitleCell.VAlign.START);
      title.getCells().add(outside);
      RichTitle parsed = parse(write(title));

      assertEquals(title, parsed);
      assertEquals(TitleColumn.Align.END, findCell(parsed, 5, 0).getAlign());
      assertEquals(TitleCell.VAlign.START, findCell(parsed, 5, 0).getVAlign());
   }

   @Test
   void cellAlignmentParsesCaseInsensitivelyAndDropsUnknownValues() throws Exception {
      RichTitle upper = parse(cellXml("align", "CENTER"));
      assertEquals(upper, parse(cellXml("align", "Center")));
      assertEquals(upper, parse(cellXml("align", "center")));
      RichTitle vUpper = parse(cellXml("vAlign", "CENTER"));
      assertEquals(vUpper, parse(cellXml("vAlign", "Center")));
      assertEquals(vUpper, parse(cellXml("vAlign", "center")));

      for(String value : new String[] { "left", "middle", "" }) {
         String xml = write(parse(cellXml("align", value)));
         assertFalse(xml.contains("align=\"" + value + "\""), xml);
         assertFalse(xml.contains(" align="), xml);
         xml = write(parse(cellXml("vAlign", value)));
         assertFalse(xml.contains("vAlign="), xml);
      }
   }

   @Test
   void theTitleCacheResolvesAgainAfterAnAlignmentChange() throws Exception {
      RichTitle a = pattern("B");
      RichTitle b = a.clone();
      findCell(b, 0, 0).setAlign(TitleColumn.Align.CENTER);
      ResolvedTitleCache cache = new ResolvedTitleCache();
      int[] runs = { 0 };

      for(RichTitle title : new RichTitle[] { a, b }) {
         cache.get(title, Map.of(), null, 300, 0, 0, false, 0, () -> {
            runs[0]++;
            return new ResolvedRichTitle(60, new int[] { 60 }, new int[] { 14 }, List.of());
         });
      }

      assertEquals(2, runs[0]);
   }

   @Test
   void cellAlignmentChangesOnlyTheCellStartTag() throws Exception {
      RichTitle plain = pattern("B");
      String expected = write(plain);
      TitleColumn.Align[] horizontal = {
         TitleColumn.Align.CENTER, null, TitleColumn.Align.END };
      TitleCell.VAlign[] vertical = { null, TitleCell.VAlign.CENTER, TitleCell.VAlign.END };

      for(int i = 0; i < horizontal.length; i++) {
         RichTitle title = pattern("B");
         findCell(title, 0, 0).setAlign(horizontal[i]);
         findCell(title, 0, 0).setVAlign(vertical[i]);
         String xml = write(title);

         assertNotEquals(expected, xml, "premise " + i);
         assertEquals(expected, withoutCellAlignment(xml), "case " + i);
      }
   }

   // drops the alignment attributes from the <cell start tags only
   private static String withoutCellAlignment(String xml) {
      Matcher matcher = Pattern.compile("<cell [^>]*>").matcher(xml);
      StringBuilder result = new StringBuilder();

      while(matcher.find()) {
         String tag = matcher.group().replaceAll(" (?:align|vAlign)=\"[a-z]+\"", "");
         matcher.appendReplacement(result, Matcher.quoteReplacement(tag));
      }

      matcher.appendTail(result);
      return result.toString();
   }

   private static String cellXml(String attr, String value) {
      return "<richTitle><cell row=\"0\" col=\"0\" " + attr + "=\"" + value + "\"/></richTitle>";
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

   private static RichTitle titleOf(TitleRun run) {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(run);
      title.getCells().add(cell);
      return title;
   }

   private static String unix(String text) {
      return text.replace("\r\n", "\n");
   }

   private static RichTitle parse(String xml) throws Exception {
      Document doc = Tool.parseXML(new StringReader(xml));
      RichTitle title = new RichTitle();
      title.parseXML(doc.getDocumentElement());
      return title;
   }
}
