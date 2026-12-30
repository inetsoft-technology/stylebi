/*
 * This file is part of StyleBI.
 * Copyright (C) 2026  InetSoft Technology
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
package inetsoft.uql.viewsheet;

import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.*;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A bookmark holds nothing of a KPI card, so restoring one keeps the card the dashboard has now.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardBookmarkTest {
   @Test
   void aBookmarkOfTheTextKeepsTheCardItBecame() {
      Viewsheet vs = sheet(null);
      VSBookmark bookmark = bookmark(vs);
      turn(vs, card("New MRR"));
      String title = title(vs);

      bookmark.getBookmark("mark", vs);

      assertEquals(card("New MRR"), info(vs).getKpiCard());
      assertEquals(title, title(vs));
      assertNotNull(RichTitleAssemblyInfo.of(vs.getAssembly(TEXT)));
   }

   @Test
   void aBookmarkOfACardKeepsTheDesignOfNow() {
      Viewsheet vs = sheet(card("Old"));
      VSBookmark bookmark = bookmark(vs);
      KpiCard now = card("New");
      now.setLayout(KpiCard.Layout.CENTRED);
      now.setDateField("Day");
      now.setTinted(true);
      turn(vs, now);
      String title = title(vs);

      bookmark.getBookmark("mark", vs);

      assertEquals(now, info(vs).getKpiCard());
      assertEquals(title, title(vs));
      assertFalse(xml(vs).contains("Old"));
   }

   @Test
   void aBookmarkFromBeforeARenameKeepsTheNewNames() {
      Viewsheet vs = sheet(null);
      vs.addAssembly(new TextInputVSAssembly(vs, "Goal"));
      KpiCard card = card("New MRR");
      card.setTargetValue("$(Goal)");
      card.setDateField("Day");
      turn(vs, card);
      VSBookmark bookmark = bookmark(vs);
      vs.renameAssembly("Goal", "Quota");
      info(vs).getKpiCard().renameColumn("Day", "Shipped");

      bookmark.getBookmark("mark", vs);

      assertEquals("$(Quota)", info(vs).getKpiCard().getTargetValue());
      assertEquals("Shipped", info(vs).getKpiCard().getDateField());
   }

   @Test
   void aBookmarkOfACardLeavesATextThatWasTurnedBack() {
      Viewsheet vs = sheet(card("New MRR"));
      VSBookmark bookmark = bookmark(vs);
      info(vs).setKpiCard(null);
      info(vs).setRichTitle(null);
      String before = xml(vs);

      bookmark.getBookmark("mark", vs);

      assertFalse(info(vs).isCard());
      assertEquals(before, xml(vs));
      assertFalse(xml(vs).contains("kpiCard") || xml(vs).contains("richTitle"));
   }

   @Test
   void theStoredStateIsThatOfANormalText() {
      assertEquals(state(bookmark(sheet(null))), state(bookmark(sheet(card("New MRR")))));
   }

   private static String state(VSBookmark bookmark) {
      String state = new String((byte[]) bookmark.getBookmarkData("mark"), StandardCharsets.UTF_8);
      assertTrue(state.contains(TEXT), "premise: the text has a state");
      return state.replaceFirst(" modified=\"\\d+\"", "");
   }

   private static Viewsheet sheet(KpiCard card) {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, TEXT);
      text.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      text.initDefaultFormat();
      vs.addAssembly(text);

      if(card != null) {
         turn(vs, card);
      }

      return vs;
   }

   private static KpiCard card(String label) {
      KpiCard card = new KpiCard();
      card.setLabel(label);
      return card;
   }

   private static void turn(Viewsheet vs, KpiCard card) {
      info(vs).setKpiCard(card);
      info(vs).setRichTitle(KpiCardLayouts.build(card));
   }

   private static VSBookmark bookmark(Viewsheet vs) {
      VSBookmark bookmark = new VSBookmark();
      bookmark.addBookmark("mark", vs, VSBookmarkInfo.ALLSHARE, false, true);
      return bookmark;
   }

   private static TextVSAssemblyInfo info(Viewsheet vs) {
      return (TextVSAssemblyInfo) ((TextVSAssembly) vs.getAssembly(TEXT)).getVSAssemblyInfo();
   }

   private static String title(Viewsheet vs) {
      RichTitle title = info(vs).getRichTitle();
      StringWriter xml = new StringWriter();
      PrintWriter writer = new PrintWriter(xml);
      title.writeXML(writer);
      writer.flush();
      return xml.toString();
   }

   private static String xml(Viewsheet vs) {
      StringWriter xml = new StringWriter();
      PrintWriter writer = new PrintWriter(xml);
      vs.getAssembly(TEXT).writeXML(writer);
      writer.flush();
      return xml.toString();
   }

   private static final String TEXT = "Text1";
}
