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

import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.Color;
import java.io.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82971: opening a classic (unmarked) dashboard restores its state through
 * AbstractVSAssembly.parseState, which re-runs the chrome seed. The legacy branch must not
 * overwrite the border colour the asset stored (the Examples selection lists store 0x888888 and
 * main keeps it), but must still clear a colour modern wrote (the stale-bookmark cleanup pinned by
 * BookmarkChromeResolutionTest). The axis is the mark (modern or unmarked), Revert, and creation
 * versus restore.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class, LibManagerTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ClassicRestoreKeepsStoredBorderTest {
   private static final Color STORED_CLASSIC = new Color(0x888888);
   private static final Color MODERN_LIGHT_BORDER = new Color(0xD9D5CC);
   private static final Color MODERN_DARK_BORDER = new Color(0x49454F);

   @AfterEach
   void resetGate() {
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      SreeEnv.setProperty("viewsheet.darkMode", null);
   }

   @Test
   void anUnmarkedSelectionListKeepsItsStoredClassicFrameOnRestore() throws Exception {
      SelectionListVSAssembly list = newList(null);
      setObjectBorder(list, STORED_CLASSIC);

      list.parseState(parseXml(writeState(list)));

      assertEquals(STORED_CLASSIC, objectBorder(list));
   }

   @Test
   void aMarkedSelectionListStaysModernOnRestoreWhateverWasStored() throws Exception {
      SelectionListVSAssembly list = newList(VizMark.MODERN_LIGHT);
      setObjectBorder(list, STORED_CLASSIC);

      list.parseState(parseXml(writeState(list)));

      assertEquals(MODERN_LIGHT_BORDER, objectBorder(list));
   }

   @Test
   void anUnmarkedSelectionListHoldingModernChromeIsCleanedOnRestore() throws Exception {
      SelectionListVSAssembly list = newList(null);
      setObjectBorder(list, MODERN_LIGHT_BORDER);
      list.parseState(parseXml(writeState(list)));
      assertEquals(VSAssemblyInfo.DEFAULT_BORDER_COLOR, objectBorder(list));

      setObjectBorder(list, MODERN_DARK_BORDER);
      list.parseState(parseXml(writeState(list)));
      assertEquals(VSAssemblyInfo.DEFAULT_BORDER_COLOR, objectBorder(list));
   }

   @Test
   void aStoredNullColourIsNotInventedOnRestore() throws Exception {
      SelectionListVSAssembly list = newList(null);
      list.getVSAssemblyInfo().getFormat().getDefaultFormat().setBorderColorsValue(null);

      list.parseState(parseXml(writeState(list)));

      assertNull(list.getVSAssemblyInfo().getFormat().getDefaultFormat().getBorderColorsValue());
   }

   @Test
   void creationStillWritesTheLegacyDefaultColour() {
      // gate off: the assembly is created unmarked, so creation seeds the legacy value
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      Viewsheet vs = new Viewsheet();
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "Region");
      list.getVSAssemblyInfo().initDefaultFormat();

      assertNull(list.getVSAssemblyInfo().getVizMark());
      assertEquals(VSAssemblyInfo.DEFAULT_BORDER_COLOR, objectBorder(list));
   }

   @Test
   void aRevertTransitionWritesTheLegacyColourOverAnyStoredOne() {
      SelectionListVSAssembly list = newList(VizMark.MODERN_LIGHT);
      Viewsheet vs = list.getViewsheet();
      setObjectBorder(list, STORED_CLASSIC);

      VizModernizeUtil.revert(vs);

      assertEquals(VSAssemblyInfo.DEFAULT_BORDER_COLOR, objectBorder(list));
   }

   @Test
   void theGuardRecognisesExactlyTheColoursModernWrites() {
      assertTrue(VSObjectChromeDefaults.holdsModernBorder(borders(MODERN_LIGHT_BORDER)));
      assertTrue(VSObjectChromeDefaults.holdsModernBorder(borders(MODERN_DARK_BORDER)));
      assertFalse(VSObjectChromeDefaults.holdsModernBorder(borders(STORED_CLASSIC)));
      assertFalse(VSObjectChromeDefaults.holdsModernBorder(
         borders(VSAssemblyInfo.DEFAULT_BORDER_COLOR)));
      assertFalse(VSObjectChromeDefaults.holdsModernBorder(null));
      // the guard list is the seed's own output, so it cannot drift from it
      assertEquals(MODERN_LIGHT_BORDER,
                   VSObjectChromeDefaults.objectBorderColor(VizContext.of(VizMark.MODERN_LIGHT)));
      assertEquals(MODERN_DARK_BORDER,
                   VSObjectChromeDefaults.objectBorderColor(VizContext.of(VizMark.MODERN_DARK)));
   }

   @Test
   void anUnmarkedTabKeepsItsStoredClassicFrame() throws Exception {
      Viewsheet vs = new Viewsheet();
      TabVSAssembly tab = new TabVSAssembly(vs, "Tab1");
      tab.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(tab);
      tab.getVSAssemblyInfo().setVizMark(null);
      setObjectBorder(tab, STORED_CLASSIC);

      tab.parseState(parseXml(writeState(tab)));

      assertEquals(STORED_CLASSIC, objectBorder(tab));
   }

   @Test
   void anUnmarkedTextKeepsItsStoredClassicFrame() throws Exception {
      Viewsheet vs = new Viewsheet();
      TextVSAssembly text = new TextVSAssembly(vs, "Text1");
      text.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(text);
      text.getVSAssemblyInfo().setVizMark(null);
      setObjectBorder(text, STORED_CLASSIC);

      text.parseState(parseXml(writeState(text)));

      assertEquals(STORED_CLASSIC, objectBorder(text));
   }

   @Test
   void anUnmarkedSelectionListKeepsItsStoredTitleRuleOnRestore() throws Exception {
      SelectionListVSAssembly list = newList(null);
      VSFormat title = titleDefault(list);
      title.setBorderColorsValue(borders(STORED_CLASSIC));
      title.setBordersValue(new java.awt.Insets(4097, 4097, 4097, 4097));

      list.parseState(parseXml(writeState(list)));

      assertEquals(STORED_CLASSIC, titleDefault(list).getBorderColorsValue().topColor);
      assertEquals(4097, titleDefault(list).getBordersValue().top);
   }

   @Test
   void anUnmarkedSelectionListHoldingModernTitleRuleIsCleanedOnRestore() throws Exception {
      SelectionListVSAssembly list = newList(null);
      titleDefault(list).setBorderColorsValue(borders(new Color(0xC7C4BB)));

      list.parseState(parseXml(writeState(list)));

      assertEquals(new Color(0xc0c0c0), titleDefault(list).getBorderColorsValue().topColor);
   }

   @Test
   void aMarkedSelectionListRewritesTheTitleRuleOnRestore() throws Exception {
      SelectionListVSAssembly list = newList(VizMark.MODERN_LIGHT);
      titleDefault(list).setBorderColorsValue(borders(STORED_CLASSIC));

      list.parseState(parseXml(writeState(list)));

      assertEquals(new Color(0xC7C4BB), titleDefault(list).getBorderColorsValue().topColor);
   }

   private static VSFormat titleDefault(VSAssembly assembly) {
      return ((SelectionBaseVSAssemblyInfo) assembly.getVSAssemblyInfo()).getFormatInfo()
         .getFormat(VSAssemblyInfo.TITLEPATH).getDefaultFormat();
   }

   private static SelectionListVSAssembly newList(VizMark mark) {
      Viewsheet vs = new Viewsheet();
      SelectionListVSAssembly list = new SelectionListVSAssembly(vs, "Region");
      list.getVSAssemblyInfo().initDefaultFormat();
      vs.addAssembly(list);
      list.getVSAssemblyInfo().setVizMark(mark);
      return list;
   }

   private static BorderColors borders(Color color) {
      return new BorderColors(color, color, color, color);
   }

   private static void setObjectBorder(VSAssembly assembly, Color color) {
      assembly.getVSAssemblyInfo().getFormat().getDefaultFormat()
         .setBorderColorsValue(borders(color));
   }

   private static Color objectBorder(VSAssembly assembly) {
      BorderColors colors =
         assembly.getVSAssemblyInfo().getFormat().getDefaultFormat().getBorderColorsValue();
      return colors == null ? null : colors.topColor;
   }

   private static String writeState(VSAssembly assembly) {
      StringWriter sw = new StringWriter();
      assembly.writeState(new PrintWriter(sw), true);
      return sw.toString();
   }

   private static Element parseXml(String xml) throws Exception {
      DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
      factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
      factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
      Document doc = factory.newDocumentBuilder()
         .parse(new ByteArrayInputStream(xml.getBytes()));
      return doc.getDocumentElement();
   }
}
