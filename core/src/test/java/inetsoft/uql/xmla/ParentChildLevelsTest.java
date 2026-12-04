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
package inetsoft.uql.xmla;

import inetsoft.uql.erm.DataRef;
import inetsoft.util.xml.XMLAParser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83032: eMondrian advertises a parent-child hierarchy in Discover as levels
 * [H].[Level 01..N] but answers Execute with LName=[H].[Employee Id], LNum=1 for every member,
 * so the names of Level 02.. never reached their column. Members whose level name is not a
 * Discover level are placed by their unique name path; servers that agree with Discover
 * (ordinary hierarchies, SSAS key form unique names) keep the reported level number.
 */
@Tag("core")
class ParentChildLevelsTest {
   // ---- ExecuteHandler, response shaped like the real eMondrian 10.0.103 answer ----

   @Test
   void parentChildLevelsOneAndTwo() throws Exception {
      Object[][] rows = execute("[Employees]", levels("[Employees]", 7),
         new String[] { "[Employees].[Level 01]", "[Employees].[Level 02]" },
         tuples("[Employees]", "[Employees].[Employee Id]", 1,
                "[Employees].[Sheri Nowmer].[Derrick Whelply]", "Derrick Whelply",
                "[Employees].[Sheri Nowmer].[Roberta Damstra]", "Roberta Damstra"),
         603, 3);

      assertEquals(3, rows.length);
      assertRow(rows[1], "Sheri Nowmer", "Derrick Whelply", 603.0);
      assertRow(rows[2], "Sheri Nowmer", "Roberta Damstra", 3.0);
   }

   @Test
   void parentChildLevelsTwoAndThree() throws Exception {
      Object[][] rows = execute("[Employees]", levels("[Employees]", 7),
         new String[] { "[Employees].[Level 02]", "[Employees].[Level 03]" },
         tuples("[Employees]", "[Employees].[Employee Id]", 1,
                "[Employees].[Sheri Nowmer].[Derrick Whelply].[Rebecca Kanagaki]",
                "Rebecca Kanagaki",
                "[Employees].[Sheri Nowmer].[Derrick Whelply]", "Derrick Whelply"),
         7, 9);

      assertRow(rows[1], "Derrick Whelply", "Rebecca Kanagaki", 7.0);
      // a member of Level 02 has no Level 03 name
      assertRow(rows[2], "Derrick Whelply", null, 9.0);
   }

   @Test
   void levelOneMemberOfParentChildKeepsPlacement() throws Exception {
      Object[][] rows = execute("[Employees]", levels("[Employees]", 7),
         new String[] { "[Employees].[Level 01]", "[Employees].[Level 02]" },
         tuples("[Employees]", "[Employees].[Employee Id]", 1,
                "[Employees].[Sheri Nowmer]", "Sheri Nowmer"),
         5);

      assertRow(rows[1], "Sheri Nowmer", null, 5.0);
   }

   @Test
   void keyFormUniqueNameKeepsReportedLevel() throws Exception {
      // SSAS style .&[key] unique names are never placed by path
      Object[][] rows = execute("[Employees]", levels("[Employees]", 7),
         new String[] { "[Employees].[Level 01]", "[Employees].[Level 02]" },
         tuples("[Employees]", "[Employees].[Employee Id]", 1,
                "[Employees].&[7]", "Derrick Whelply"),
         4);

      assertRow(rows[1], "Derrick Whelply", null, 4.0);
   }

   @Test
   void consistentHierarchyKeepsReportedLevel() throws Exception {
      List<DimMember> store = new ArrayList<>();
      store.add(level("[Store].[Country]", 1));
      store.add(level("[Store].[State]", 2));

      // Execute names a Discover level: the reported number 2 is used and nothing is derived
      // from the path (the Country column is not filled by the path)
      Object[][] rows = execute("[Store]", store,
         new String[] { "[Store].[Country]", "[Store].[State]" },
         tuples("[Store]", "[Store].[State]", 2, "[Store].[USA].[CA]", "CA"),
         1);

      assertEquals("CA", caption(rows[1][1]));
      assertNull(rows[1][0]);
   }

   // ---- ParentChildLevels.resolve ----

   @Test
   void resolveDerivesLevelAndAncestors() {
      ParentChildLevels.Resolution r = ParentChildLevels.resolve(
         member("[Employees]", "[Employees].[Employee Id]", 1,
                "[Employees].[A].[B].[C]", "C"), levels("[Employees]", 7));

      assertNotNull(r);
      assertEquals(3, r.levelNumber);
      assertEquals("A", r.ancestors.get(1).caption);
      assertEquals("[Employees].[A]", r.ancestors.get(1).uName);
      assertEquals("B", r.ancestors.get(2).caption);
      assertEquals("[Employees].[Level 02]", r.ancestors.get(2).lName);
      assertEquals(2, r.ancestors.size());
   }

   @Test
   void resolveIgnoresConsistentAllKeyAndDataMembers() {
      List<DimMember> levels = levels("[Employees]", 7);

      // level name is a Discover level
      assertNull(ParentChildLevels.resolve(
         member("[Employees]", "[Employees].[Level 02]", 2,
                "[Employees].[A].[B]", "B"), levels));
      // the (All) member
      assertNull(ParentChildLevels.resolve(
         member("[Employees]", "[Employees].[(All)]", 0,
                "[Employees].[All Employees]", "All Employees"), levels));
      // key form
      assertNull(ParentChildLevels.resolve(
         member("[Employees]", "[Employees].[Employee Id]", 1,
                "[Employees].&[7]", "B"), levels));
      assertNull(ParentChildLevels.resolve(
         member("[Employees]", "[Employees].[Employee Id]", 1,
                "[Employees].[A].&[7]", "B"), levels));
      // data member of a parent: key segment, caption of the parent
      assertNull(ParentChildLevels.resolve(
         member("[Employees]", "[Employees].[Employee Id]", 1,
                "[Employees].[A].[4]", "A"), levels));
      // reported number already right
      assertNull(ParentChildLevels.resolve(
         member("[Employees]", "[Employees].[Employee Id]", 2,
                "[Employees].[A].[B]", "B"), levels));
      // deeper than the Discover levels, single level hierarchy, other hierarchy
      assertNull(ParentChildLevels.resolve(
         member("[Employees]", "[Employees].[Employee Id]", 1,
                "[Employees].[A].[B].[C].[D].[E].[F].[G].[H]", "H"), levels));
      assertNull(ParentChildLevels.resolve(
         member("[Employees]", "[Employees].[Employee Id]", 1,
                "[Employees].[A].[B]", "B"), levels("[Employees]", 1)));
      assertNull(ParentChildLevels.resolve(
         member("[Employees]", "[Employees].[Employee Id]", 1,
                "[Other].[A].[B]", "B"), levels));
   }

   @Test
   void splitHandlesEscapedBrackets() {
      assertEquals(List.of("H", "Widget [Pro]"), ParentChildLevels.split("[H].[Widget [Pro]]]"));
      assertNull(ParentChildLevels.split("[H].&[1]"));
      assertNull(ParentChildLevels.split("[H"));
   }

   // ---- helpers ----

   private static void assertRow(Object[] row, String c0, String c1, double measure) {
      assertEquals(c0, caption(row[0]));
      assertEquals(c1, caption(row[1]));
      assertEquals(measure, ((Number) row[2]).doubleValue());
   }

   private static String caption(Object cell) {
      return cell == null ? null : ((MemberObject) cell).caption;
   }

   private static MemberObject member(String hierarchy, String lName, int lNum, String uName,
                                      String caption)
   {
      MemberObject mobj = new MemberObject(uName);
      mobj.hierarchy = hierarchy;
      mobj.lName = lName;
      mobj.lNum = lNum;
      mobj.caption = caption;
      return mobj;
   }

   private static DimMember level(String uniqueName, int number) {
      DimMember level = new DimMember();
      level.setUniqueName(uniqueName);
      level.setNumber(number);
      return level;
   }

   private static List<DimMember> levels(String hierarchy, int count) {
      List<DimMember> levels = new ArrayList<>();

      for(int i = 1; i <= count; i++) {
         levels.add(level(String.format("%s.[Level %02d]", hierarchy, i), i));
      }

      return levels;
   }

   /** Tuples of members given as "uName, caption" pairs. */
   private static String tuples(String hierarchy, String lName, int lNum, String... members) {
      StringBuilder buf = new StringBuilder();

      for(int i = 0; i < members.length; i += 2) {
         buf.append("<Tuple><Member Hierarchy=\"").append(hierarchy).append("\">")
            .append("<UName>").append(members[i]).append("</UName>")
            .append("<Caption>").append(members[i + 1]).append("</Caption>")
            .append("<LName>").append(lName).append("</LName>")
            .append("<LNum>").append(lNum).append("</LNum>")
            .append("<DisplayInfo>0</DisplayInfo></Member></Tuple>\n");
      }

      return buf.toString();
   }

   /**
    * Run the response through the ExecuteHandler the way XMLAHandler does, with a mocked query
    * selecting the given Discover levels and one measure. The first returned row is the header.
    */
   private static Object[][] execute(String hierarchy, List<DimMember> discover,
                                     String[] levelNames, String tuples, int... values)
      throws Exception
   {
      StringBuilder xml = new StringBuilder();
      xml.append("<?xml version=\"1.0\"?><root xmlns:xsi=")
         .append("\"http://www.w3.org/2001/XMLSchema-instance\"><Axes>")
         .append("<Axis name=\"Axis0\"><Tuples>").append(tuples).append("</Tuples></Axis>")
         .append("<Axis name=\"Axis1\"><Tuples><Tuple><Member Hierarchy=\"[Measures]\">")
         .append("<UName>[Measures].[Number of Employees]</UName>")
         .append("<Caption>Number of Employees</Caption>")
         .append("<LName>[Measures].[MeasuresLevel]</LName><LNum>0</LNum>")
         .append("</Member></Tuple></Tuples></Axis></Axes><CellData>");

      for(int i = 0; i < values.length; i++) {
         xml.append("<Cell CellOrdinal=\"").append(i).append("\"><Value xsi:type=")
            .append("\"xsd:double\">").append(values[i]).append("</Value></Cell>");
      }

      xml.append("</CellData></root>");

      DataRef[] refs = new DataRef[levelNames.length];
      XMLAQuery query = mock(XMLAQuery.class);

      for(int i = 0; i < refs.length; i++) {
         refs[i] = mock(DataRef.class, "ref" + i);
         int number = -1;

         for(DimMember l : discover) {
            if(l.getUniqueName().equals(levelNames[i])) {
               number = l.getNumber();
            }
         }

         when(query.getLevelNumber(refs[i])).thenReturn(number);
         when(query.indexOfMember(refs[i])).thenReturn(i);
         when(query.getMemberRef(i)).thenReturn(refs[i]);
      }

      DataRef measure = mock(DataRef.class, "measure");
      when(measure.getDataType()).thenReturn("double");
      when(query.getMembersCount()).thenReturn(refs.length);
      when(query.getMeasuresCount()).thenReturn(1);
      when(query.getColumnCount()).thenReturn(refs.length + 1);
      when(query.getMemberRefs(any())).thenAnswer(inv ->
         hierarchy.equals(inv.getArgument(0)) ? refs : new DataRef[0]);
      when(query.indexOfMeasure(any())).thenReturn(0);
      when(query.getMeasureRef(0)).thenReturn(measure);

      ExecuteHandler handler = new ExecuteHandler(null) {
         @Override
         protected List<DimMember> getHierarchyLevels(String hier) {
            return discover;
         }

         @Override
         protected MemberObject processCaption(DataRef ref, MemberObject mobj) {
            return mobj;
         }
      };
      handler.query = query;

      XMLAParser parser = new XMLAParser();
      parser.setInput(new ByteArrayInputStream(xml.toString().getBytes(StandardCharsets.UTF_8)),
                      null);
      handler.pparser = parser;
      int state;

      while((state = parser.next()) != XMLAParser.END_DOCUMENT) {
         switch(state) {
         case XMLAParser.START_TAG:
            handler.startElement();
            break;
         case XMLAParser.TEXT:
            handler.characters();
            break;
         case XMLAParser.END_TAG:
            handler.endElement();
            break;
         }
      }

      Field field = ExecuteHandler.class.getDeclaredField("rows");
      field.setAccessible(true);
      @SuppressWarnings("unchecked")
      List<Object[]> rows = new ArrayList<>((List<Object[]>) field.get(handler));
      // stand in for the header row that getData() would add
      rows.add(0, new Object[refs.length + 1]);

      return rows.toArray(new Object[0][]);
   }
}
