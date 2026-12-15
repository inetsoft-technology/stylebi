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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import inetsoft.uql.erm.DataRef;
import inetsoft.util.xml.XMLAParser;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.StringReader;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Bug #82515: a member whose LNum is below every requested level fits no column (the parent-child
 * case); it is warned about once per hierarchy, never thrown for and never dropped. A leaf row of
 * a ragged hierarchy still fills a column and is not flagged.
 */
@Tag("core")
class ExecuteHandlerUnfitMemberWarningTest {
   private static String member(String hierarchy, String uname, int lnum) {
      return "<Member Hierarchy=\"" + hierarchy + "\"><UName>" + uname + "</UName><Caption>c" +
         "</Caption><LName>[x].[l]</LName><LNum>" + lnum + "</LNum></Member>";
   }

   private static long run(int requestedLevel, String tuples) throws Exception {
      return run(requestedLevel, tuples, null);
   }

   /**
    * @param levels the Discover levels of every hierarchy, or null if the cube is unknown.
    */
   private static long run(int requestedLevel, String tuples, List<DimMember> levels)
      throws Exception
   {
      Logger logger = (Logger) LoggerFactory.getLogger(ExecuteHandler.class);
      ListAppender<ILoggingEvent> appender = new ListAppender<>();
      appender.start();
      logger.addAppender(appender);

      try {
         XMLAQuery query = mock(XMLAQuery.class);
         DataRef ref = mock(DataRef.class);
         when(query.getMembersCount()).thenReturn(1);
         when(query.getColumnCount()).thenReturn(1);
         when(query.getMemberRefs(anyString())).thenReturn(new DataRef[0]);
         when(query.getMemberRefs("[Employees]")).thenReturn(new DataRef[] { ref });
         when(query.getLevelNumber(ref)).thenReturn(requestedLevel);
         when(query.indexOfMember(ref)).thenReturn(0);

         ExecuteHandler handler = new ExecuteHandler(null) {
            @Override
            protected String getFullCaption(MemberObject mobj, XMLAQuery query0) {
               return "x";
            }

            @Override
            protected MemberObject findAncestor(MemberObject mobj, int offset) {
               return mobj;
            }

            @Override
            protected List<DimMember> getHierarchyLevels(String hierarchy) {
               return levels;
            }
         };
         handler.query = query;
         XMLAParser parser = new XMLAParser();
         parser.setInput(new StringReader("<root><Axis name=\"Axis0\"><Tuples>" + tuples +
                                          "</Tuples></Axis></root>"));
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

         return appender.list.stream().filter(e -> e.getLevel() == Level.WARN).count();
      }
      finally {
         logger.detachAppender(appender);
      }
   }

   @Test
   void aMemberBelowEveryRequestedLevelWarnsOncePerHierarchy() throws Exception {
      String t = "<Tuple>" + member("[Employees]", "[a]", 1) + "</Tuple>" +
         "<Tuple>" + member("[Employees]", "[b]", 1) + "</Tuple>";

      assertEquals(1, run(2, t));
   }

   @Test
   void aMemberAtOrAboveARequestedLevelDoesNotWarn() throws Exception {
      String t = "<Tuple>" + member("[Employees]", "[a]", 2) + "</Tuple>" +
         "<Tuple>" + member("[Employees]", "[b]", 3) + "</Tuple>";

      assertEquals(0, run(2, t));
   }

   @Test
   void aMemberOfAnUnrequestedHierarchyDoesNotWarn() throws Exception {
      assertEquals(0, run(2, "<Tuple>" + member("[Other]", "[a]", 1) + "</Tuple>"));
   }

   /**
    * A parent-child member placed by its unique name path (bug #83032) fills the column of its
    * ancestor, so it fits a requested level and is not warned about.
    */
   @Test
   void aMemberPlacedByItsParentChildPathDoesNotWarn() throws Exception {
      List<DimMember> levels = List.of(level("[Employees].[Level 01]", 1),
                                       level("[Employees].[Level 02]", 2));
      String t = "<Tuple>" + member("[Employees]", "[Employees].[a].[b]", 1) + "</Tuple>";

      assertEquals(0, run(1, t, levels));
   }

   private static DimMember level(String uniqueName, int number) {
      DimMember level = new DimMember();
      level.setUniqueName(uniqueName);
      level.setNumber(number);
      return level;
   }
}
