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

import java.io.*;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleBoxXmlTest {
   @Test
   void aBoxWithoutRulesWritesTodaysBytes() throws Exception {
      CellBox box = new CellBox();
      box.setBackground(RunColor.parse("#0f766e"));
      box.setRadius(18);
      box.setFill(true);
      box.setId("r5");
      box.setFollow("r2");
      box.setDriver("=x");
      TitleCell cell = new TitleCell(0, 0);
      cell.setBox(box);
      RichTitle t = new RichTitle();
      t.getCells().add(cell);
      String xml = write(t);
      assertTrue(xml.contains("<box bg=\"#0f766e\" radius=\"18\" fill=\"true\"/>"), xml);
      assertFalse(xml.contains("follow="));
      assertFalse(xml.contains(" id=\"r5\""));
      assertFalse(xml.contains("<driver>"));
      String c = write(pattern("C")).replace("\r\n", "\n");
      assertTrue(c.contains("<cell row=\"0\" col=\"0\" rowSpan=\"2\">\n" +
         "<box bg=\"#0f766e\" fg=\"#ffffff\" radius=\"18\" padding=\"6,12,6,12\" fill=\"true\"/>\n"), c);
      assertTrue(c.contains("<cell row=\"1\" col=\"2\">\n" +
         "<box bg=\"#fde8e8\" fg=\"#b42318\" radius=\"999\" padding=\"2,8,2,8\"/>\n"), c);
      assertFalse(c.contains("</box>"));
   }

   @Test
   void aBoxRuleRoundTrips() throws Exception {
      RichTitle t = ruled("r5", "r2");
      String xml = write(t);
      RichTitle back = parse(xml);
      assertEquals(t, back);
      CellBox box = findCell(back, 0, 0).getBox();
      assertEquals("r5", box.getId());
      assertEquals("r2", box.getFollow());
      assertEquals(RunColor.tone(Tone.WARNING),
                   box.getHighlightGroup().getRules().get(0).getRunBackground());
      assertEquals(xml, write(back));
   }

   @Test
   void anOwnDriverRoundTrips() throws Exception {
      RichTitle t = ruled("r5", null);
      findCell(t, 0, 0).getBox().setDriver("=Text1.value");
      CellBox box = findCell(parse(write(t)), 0, 0).getBox();
      assertEquals("=Text1.value", box.getDriver().getDValue());
   }

   @Test
   void oldBoxXmlLoadsWithoutRules() throws Exception {
      CellBox box = findCell(pattern("C"), 0, 0).getBox();
      assertFalse(box.hasRules());
      assertNull(box.getId());
      assertNull(box.getFollow());
      assertNull(box.getDriver());
   }

   @Test
   void equalsSeesRuleFieldsOnlyWithRules() throws Exception {
      CellBox a = findCell(ruled("r5", "r2"), 0, 0).getBox();
      CellBox b = findCell(ruled("r5", "r3"), 0, 0).getBox();
      assertNotEquals(a, b);
      assertNotEquals(a.hashCode(), b.hashCode());
      a.setHighlightGroup(null);
      b.setHighlightGroup(null);
      assertEquals(a, b);
      assertEquals(a.hashCode(), b.hashCode());
   }

   @Test
   void aRuledBoxHashesLikeItsClone() throws Exception {
      RichTitle t = ruled("r5", "r2");
      TitleCell cell = findCell(t, 0, 0);
      CellBox box = cell.getBox();

      assertEquals(box, box.clone());
      assertEquals(box.hashCode(), box.clone().hashCode());
      assertEquals(cell, cell.clone());
      assertEquals(cell.hashCode(), cell.clone().hashCode());
      assertEquals(t, t.clone());
      assertEquals(t.hashCode(), t.clone().hashCode());
   }

   @Test
   void matchNameIsRuntimeOnly() throws Exception {
      RichTitle t = ruled("r5", null);
      CellBox box = findCell(t, 0, 0).getBox();
      box.setDriver("=x");
      box.getDriver().setRValue("v");
      box.setMatchName("Warning");
      assertFalse(write(t).contains("Warning</"));
      CellBox other = findCell(ruled("r5", null), 0, 0).getBox();
      other.setDriver("=x");
      assertEquals(other, box);
      assertEquals("Warning", box.getMatchName());
      assertNotNull(box.getMatch());
      box.resetRuntimeValues();
      assertNull(box.getMatchName());
      assertNull(box.getDriver().getRValue());
   }

   @Test
   void cloneIsDeep() throws Exception {
      CellBox box = findCell(ruled("r5", "r2"), 0, 0).getBox();
      box.setDriver("=a");
      CellBox copy = box.clone();
      copy.getHighlightGroup().getRules().get(0).setName("Renamed");
      copy.setDriver("=b");
      assertEquals("Warning", box.getHighlightGroup().getRules().get(0).getName());
      assertEquals("=a", box.getDriver().getDValue());
   }

   @Test
   void boxIdsShareTheRunIdSequence() throws Exception {
      RichTitle t = ruled("r5", null);
      TitleCell cell = new TitleCell(1, 0);
      cell.getRuns().add(new TextRun("r1", "a"));
      cell.getRuns().add(new TextRun("r2", "b"));
      t.getCells().add(cell);
      assertEquals(5, t.getEffectiveRunIdMark());
      assertEquals("r6", t.nextRunId());
   }

   @Test
   void aBoxIdThatRepeatsARunIdIsRepaired() throws Exception {
      RichTitle t = ruled("r1", null);
      TitleCell cell = new TitleCell(1, 0);
      cell.getRuns().add(new TextRun("r1", "a"));
      t.getCells().add(cell);
      RichTitle back = parse(write(t));
      assertEquals("r1", findCell(back, 1, 0).getRuns().get(0).getId());
      String id = findCell(back, 0, 0).getBox().getId();
      assertNotEquals("r1", id);
      assertTrue(id.matches("r\\d+"));
   }

   private static RichTitle ruled(String id, String follow) {
      CellBox box = new CellBox();
      box.setBackground(RunColor.parse("#0f766e"));
      box.setId(id);
      box.setFollow(follow);
      RunHighlight rule = RichTitleRuleFixtures.rule("Warning", XSchema.DOUBLE,
                                                     XCondition.LESS_THAN, 99.5);
      rule.setRunForeground(RunColor.tone(Tone.WARNING));
      rule.setRunBackground(RunColor.tone(Tone.WARNING));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(rule.getName(), rule);
      box.setHighlightGroup(group);
      TitleCell cell = new TitleCell(0, 0);
      cell.setBox(box);
      RichTitle title = new RichTitle();
      title.getCells().add(cell);
      return title;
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
