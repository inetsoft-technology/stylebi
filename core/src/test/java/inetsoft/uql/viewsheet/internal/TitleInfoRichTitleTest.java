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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Tool;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;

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
class TitleInfoRichTitleTest {
   @Test
   void withoutARichTitleNothingIsWritten() {
      assertFalse(write(new TitleInfo("a title")).contains("richTitle"));
   }

   @Test
   void aRichTitleRoundTripsInsideTitleInfo() throws Exception {
      TitleInfo info = new TitleInfo("a title");
      info.setRichTitle(RichTitleFixtures.pattern("A"));

      TitleInfo parsed = parse(write(info));

      assertEquals(RichTitleFixtures.pattern("A"), parsed.getRichTitle());
      assertEquals(info, parsed);
   }

   @Test
   void cloneCopiesTheRichTitleDeeply() throws Exception {
      TitleInfo info = new TitleInfo("a title");
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      TitleInfo copy = (TitleInfo) info.clone();

      assertEquals(info, copy);
      assertNotSame(info.getRichTitle(), copy.getRichTitle());

      ((TextRun) copy.getRichTitle().getRuns().get(0)).setValue("changed");
      assertEquals(RichTitleFixtures.pattern("A"), info.getRichTitle());
   }

   @Test
   void equalsComparesTheRichTitle() throws Exception {
      TitleInfo a = new TitleInfo("a title");
      TitleInfo b = new TitleInfo("a title");
      assertEquals(a, b);

      a.setRichTitle(RichTitleFixtures.pattern("A"));
      assertNotEquals(a, b);

      b.setRichTitle(RichTitleFixtures.pattern("A"));
      assertEquals(a, b);

      b.setRichTitle(RichTitleFixtures.pattern("B"));
      assertNotEquals(a, b);
   }

   @Test
   void viewDynamicValuesIncludeEveryRunValue() throws Exception {
      TitleInfo info = new TitleInfo("a title");
      info.setRichTitle(RichTitleFixtures.pattern("A"));

      List<DynamicValue> values = info.getViewDynamicValues();

      assertEquals(7, values.size());
      assertEquals("a title", values.get(0).getDValue());
      assertEquals("Revenue", values.get(1).getDValue());
      assertEquals("Target $4.50M", values.get(6).getDValue());
   }

   @Test
   void resetClearsRunRuntimeValues() throws Exception {
      TitleInfo info = new TitleInfo("a title");
      info.setRichTitle(RichTitleFixtures.pattern("A"));
      TextRun script = (TextRun) info.getRichTitle().getRuns().get(2);
      script.getValue().setRValue("$1M");

      info.resetRuntimeValues();

      assertNull(script.getValue().getRValue());
   }

   @Test
   void aDriverJoinsTheViewDynamicValues() {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "Revenue"));
      SymbolRun symbol = new SymbolRun("r2", SymbolShape.AUTO);
      symbol.setDriver("=1");
      cell.getRuns().add(symbol);
      cell.getRuns().add(new BadgeRun("r3", "12.4%"));
      title.getCells().add(cell);
      TitleInfo info = new TitleInfo("a title");
      info.setRichTitle(title);

      List<DynamicValue> values = info.getViewDynamicValues();

      assertEquals(4, values.size());
      assertEquals("a title", values.get(0).getDValue());
      assertEquals("Revenue", values.get(1).getDValue());
      assertSame(symbol.getDriver(), values.get(2));
      assertEquals("12.4%", values.get(3).getDValue());

      symbol.getDriver().setRValue(5);
      info.resetRuntimeValues();

      assertNull(symbol.getDriver().getRValue());
   }

   private static String write(TitleInfo info) {
      StringWriter buf = new StringWriter();
      PrintWriter writer = new PrintWriter(buf);
      info.writeXML(writer);
      writer.flush();
      return buf.toString();
   }

   private static TitleInfo parse(String xml) throws Exception {
      Document doc = Tool.parseXML(new StringReader("<assembly>" + xml + "</assembly>"));
      TitleInfo parsed = new TitleInfo();
      parsed.parseXML(doc.getDocumentElement());
      return parsed;
   }
}
