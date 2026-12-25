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

package inetsoft.uql.xmla;

import inetsoft.util.xml.XMLAParser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

import java.io.StringReader;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82515: a parent-child hierarchy cannot be represented as fixed level columns. eMondrian
 * flags it with a non-standard PARENT_CHILD column of MDSCHEMA_HIERARCHIES (STRUCTURE is 0 for it,
 * and 1 for ragged hierarchies, which must keep working). The rows below are modelled on the
 * eMondrian 10.0.103 FoodMart responses.
 */
@Tag("core")
class ParentChildHierarchyTest {
   private static String row(String name, String extra) {
      return "<row><HIERARCHY_ORIGIN>1</HIERARCHY_ORIGIN><HIERARCHY_NAME>" + name +
         "</HIERARCHY_NAME><HIERARCHY_UNIQUE_NAME>[" + name + "]</HIERARCHY_UNIQUE_NAME>" +
         "<HIERARCHY_CAPTION>" + name + "</HIERARCHY_CAPTION>" + extra + "</row>";
   }

   private static List<String[]> load(String rows) throws Exception {
      XMLAParser parser = new XMLAParser();
      parser.setInput(new StringReader("<root>" + rows + "</root>"));
      DiscoverHandler handler = new DiscoverHandler();
      handler.reqType = XMLAUtil.HIERARCHIES_REQUEST;
      List list = new ArrayList();
      handler.objList = list;
      handler.setXMLPParser(parser);
      int state;

      while((state = parser.next()) != XMLAParser.END_DOCUMENT) {
         switch(state) {
         case XMLAParser.START_TAG -> handler.startElement();
         case XMLAParser.TEXT -> handler.characters();
         case XMLAParser.END_TAG -> handler.endElement();
         default -> {
         }
         }
      }

      List<String[]> result = new ArrayList<>();
      list.forEach(o -> result.add((String[]) o));

      return result;
   }

   @Test
   void parentChildColumnIsReadAndStructureOneIsNotParentChild() throws Exception {
      List<String[]> h = load(
         row("Employees", "<STRUCTURE>0</STRUCTURE><PARENT_CHILD>true</PARENT_CHILD>") +
         row("Store", "<STRUCTURE>1</STRUCTURE><PARENT_CHILD>false</PARENT_CHILD>") +
         row("Time", "<STRUCTURE>0</STRUCTURE><PARENT_CHILD>false</PARENT_CHILD>"));

      assertEquals(3, h.size());
      assertTrue(DiscoverHandler.isParentChild(h.get(0)));
      assertFalse(DiscoverHandler.isParentChild(h.get(1)), "ragged must stay allowed");
      assertFalse(DiscoverHandler.isParentChild(h.get(2)));
   }

   @Test
   void aMissingColumnMeansAllowed() throws Exception {
      List<String[]> h = load(row("Product", ""));

      assertFalse(DiscoverHandler.isParentChild(h.get(0)));
      assertFalse(DiscoverHandler.isParentChild(null));
   }

   @Test
   void structure012() throws Exception {
      List<String[]> h = load(row("A", "<STRUCTURE>0</STRUCTURE>") +
                              row("B", "<STRUCTURE>1</STRUCTURE>") +
                              row("C", "<STRUCTURE>2</STRUCTURE>"));

      assertFalse(DiscoverHandler.isParentChild(h.get(0)));
      assertFalse(DiscoverHandler.isParentChild(h.get(1)));
      assertTrue(DiscoverHandler.isParentChild(h.get(2)));
   }

   @Test
   void theFlagSurvivesAWriteAndParse() throws Exception {
      HierDimension dim = new HierDimension();
      dim.setDimensionName("Employees");
      dim.setUniqueName("[Employees]");
      dim.setCaption("Employees");
      dim.setParentChild(true);
      HierDimension plain = new HierDimension();
      plain.setDimensionName("Store");
      plain.setUniqueName("[Store]");
      plain.setCaption("Store");

      assertTrue(roundTrip(dim).isParentChild());
      assertFalse(roundTrip(plain).isParentChild());
   }

   private static HierDimension roundTrip(HierDimension dim) throws Exception {
      java.io.StringWriter sw = new java.io.StringWriter();
      dim.writeXML(new java.io.PrintWriter(sw));
      Element tag = inetsoft.util.Tool.parseXML(new StringReader(sw.toString()))
         .getDocumentElement();
      HierDimension copy = new HierDimension();
      copy.parseXML(tag);

      return copy;
   }
}
