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
import inetsoft.report.filter.*;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;

import java.awt.Color;
import java.io.*;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RunHighlightTest {
   private static String xml(HighlightGroup group) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      group.writeXML(writer);
      writer.flush();
      return out.toString().replace("\r\n", "\n");
   }

   private static void parse(HighlightGroup group, String xml) throws Exception {
      Document doc = Tool.parseXML(new StringReader(xml));
      group.parseXML(doc.getDocumentElement());
   }

   private static ConditionList greaterThan(String name, String type, double value) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, name));
      ref.setDataType(type);
      Condition condition = new Condition(type);
      condition.setOperation(XCondition.GREATER_THAN);
      condition.addValue(value);
      ConditionList list = new ConditionList();
      list.append(new ConditionItem(ref, condition, 0));
      return list;
   }

   @Test
   void aPlainGroupWritesTheSameXml() throws Exception {
      TextHighlight h = new TextHighlight();
      h.setName("h");
      h.setForeground(Color.RED);
      h.setFont(StyleFont.decode("Roboto-BOLD-12"));
      h.setConditionGroup(greaterThan("value", XSchema.INTEGER, 3));
      HighlightGroup group = new HighlightGroup();
      group.addHighlight("h", h);

      String expected =
         "<HighlightGroup>\n" +
         "<level>\n" +
         "<name><![CDATA[{DEFAULT}]]></name>\n" +
         "<HighlightAttr type=\"text\" name=\"h\" font=\"Roboto-BOLD-12\" foreground=\"-65536\">\n" +
         "<conditions>\n" +
         "<condition level=\"0\" class=\"inetsoft.uql.Condition\" type=\"integer\" " +
         "negated=\"false\" operation=\"4\" equal=\"false\">\n" +
         "<dataRef class=\"inetsoft.uql.asset.ColumnRef\"  dataType=\"integer\" " +
         "dataTypeInferred=\"false\" sqlType=\"-1\">" +
         "<dataRef class=\"inetsoft.uql.erm.AttributeRef\" attribute=\"value\" " +
         "cubeCalcMember=\"false\" sqlType=\"-1\" ></dataRef></dataRef>" +
         "<condition_data><![CDATA[~_33_~]]></condition_data>\n" +
         "</condition>\n" +
         "</conditions>\n" +
         "</HighlightAttr>\n" +
         "</level>\n" +
         "</HighlightGroup>\n";
      assertEquals(expected, xml(group));

      HighlightGroup parsed = new HighlightGroup();
      parse(parsed, expected);
      assertSame(TextHighlight.class, parsed.getHighlight("h").getClass());
      assertSame(HighlightGroup.class, parsed.clone().getClass());
   }

   private static RunHighlight better() {
      RunHighlight rule = RichTitleRuleFixtures.rule("Better", XSchema.DOUBLE,
                                                     XCondition.GREATER_THAN, 0.0);
      rule.setRunForeground(RunColor.tone(Tone.of("good")));
      rule.setRunBackground(RunColor.fixed(new Color(0x19766d)));
      rule.setFont(StyleFont.decode("Roboto-BOLD-12"));
      return rule;
   }

   private static RunHighlightGroup groupOf(RunHighlight... rules) {
      RunHighlightGroup group = new RunHighlightGroup();

      for(RunHighlight rule : rules) {
         group.addHighlight(rule.getName(), rule);
      }

      return group;
   }

   @Test
   void toneAndFixedColoursRoundTrip() throws Exception {
      RunHighlight rule = better();
      String xml = xml(groupOf(rule));

      RunHighlightGroup parsed = new RunHighlightGroup();
      parse(parsed, xml);

      assertEquals(rule, parsed.getHighlight("Better"));
      assertEquals(RunColor.tone(Tone.of("good")),
                   ((RunHighlight) parsed.getHighlight("Better")).getRunForeground());
      assertEquals(RunColor.fixed(new Color(0x19766d)),
                   ((RunHighlight) parsed.getHighlight("Better")).getRunBackground());
      assertTrue(xml.contains("fgTone=\"good\""), xml);
      assertTrue(xml.contains("background=\""), xml);
      assertFalse(xml.contains("bgTone"), xml);
   }

   @Test
   void anUnknownRuleToneLoadsAsNone() throws Exception {
      String xml = xml(groupOf(better())).replace("fgTone=\"good\"", "fgTone=\"pink\"");

      RunHighlightGroup parsed = new RunHighlightGroup();
      parse(parsed, xml);

      RunHighlight rule = (RunHighlight) parsed.getHighlight("Better");
      assertNull(rule.getRunForeground());
      assertNull(rule.getForeground());
   }

   @Test
   void aCloneKeepsTypeAndTones() {
      RunHighlightGroup group = groupOf(better());
      RunHighlightGroup clone = (RunHighlightGroup) group.clone();

      assertSame(RunHighlightGroup.class, clone.getClass());
      assertSame(RunHighlight.class, clone.getHighlight("Better").getClass());
      RunHighlight copy = (RunHighlight) clone.getHighlight("Better");
      assertEquals(RunColor.tone(Tone.of("good")), copy.getRunForeground());
      assertEquals(group.getHighlight("Better"), copy);

      copy.setRunForeground(RunColor.tone(Tone.of("bad")));
      assertEquals(RunColor.tone(Tone.of("good")),
                   ((RunHighlight) group.getHighlight("Better")).getRunForeground());
   }

   @Test
   void aRuleWithoutAConditionIsNotWritten() {
      RunHighlight rule = new RunHighlight();
      rule.setName("Empty");
      RunHighlightGroup group = groupOf(rule);

      assertFalse(xml(group).contains("HighlightAttr"));
      assertFalse(group.hasRules());
      assertTrue(groupOf(better()).hasRules());
   }

   @Test
   void driverRefIsTypedAndNamedDriver() {
      ColumnRef ref = RunHighlightGroup.driverRef("date");

      assertEquals("Driver", ref.getName());
      assertEquals("date", ref.getDataType());
   }
}
