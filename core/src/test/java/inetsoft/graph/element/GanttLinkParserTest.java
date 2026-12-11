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
package inetsoft.graph.element;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@Tag("core")
class GanttLinkParserTest {
   private static List<GanttLink> parse(String succ, Object pred, Object type, Object lag,
                                        Set<String> known)
   {
      return GanttLinkParser.parse(succ, pred, type, lag, known);
   }

   @Test
   void aBareIdIsFinishToStartWithLagZero() {
      List<GanttLink> links = parse("T05", "T02", null, null, null);
      assertEquals(List.of(new GanttLink("T02", "T05", GanttLinkType.FS, 0.0)), links);
   }

   @Test
   void typeAndLagFromTheToken() {
      List<GanttLink> links = parse("T05", "T04SS+2", null, null, null);
      assertEquals(List.of(new GanttLink("T04", "T05", GanttLinkType.SS, 2.0)), links);

      links = parse("T05", "T06FS-1", null, null, Set.of("T06"));
      assertEquals(List.of(new GanttLink("T06", "T05", GanttLinkType.FS, -1.0)), links);

      links = parse("T05", " t07ff ", null, null, null);
      assertEquals(List.of(new GanttLink("t07", "T05", GanttLinkType.FF, 0.0)), links);
   }

   @Test
   void commaAndSemicolonSeparate() {
      List<GanttLink> links = parse("T05", "T02, T03;T04SS+2", null, null, null);
      assertEquals(List.of(
         new GanttLink("T02", "T05", GanttLinkType.FS, 0.0),
         new GanttLink("T03", "T05", GanttLinkType.FS, 0.0),
         new GanttLink("T04", "T05", GanttLinkType.SS, 2.0)), links);
   }

   @Test
   void boundTypeAndLagFillABareToken() {
      List<GanttLink> links = parse("T05", "T02", "ff", 3, null);
      assertEquals(List.of(new GanttLink("T02", "T05", GanttLinkType.FF, 3.0)), links);

      // a token's own type keeps the bound lag for the part it does not give
      links = parse("T05", "T02SS", "FF", "4", null);
      assertEquals(List.of(new GanttLink("T02", "T05", GanttLinkType.SS, 4.0)), links);

      // an unknown bound type falls back to FS
      links = parse("T05", "T02", "bogus", null, null);
      assertEquals(GanttLinkType.FS, links.get(0).type());
   }

   @Test
   void aTokenOwnPartWinsOverBoundFields() {
      List<GanttLink> links = parse("T05", "T02SF-2", "FF", 9, null);
      assertEquals(List.of(new GanttLink("T02", "T05", GanttLinkType.SF, -2.0)), links);
   }

   @Test
   void anExactKnownIdWinsOverATypeSuffix() {
      List<GanttLink> links = parse("T05", "TASKSS", null, null, Set.of("TASKSS", "T05"));
      assertEquals(List.of(new GanttLink("TASKSS", "T05", GanttLinkType.FS, 0.0)), links);

      // without the exact id the suffix is read as a type
      links = parse("T05", "TASKSS", null, null, Set.of("TASK", "T05"));
      assertEquals(List.of(new GanttLink("TASK", "T05", GanttLinkType.SS, 0.0)), links);

      // an id that merely contains a type code stays whole
      links = parse("T05", "SSA", null, null, null);
      assertEquals("SSA", links.get(0).predecessor());
   }

   @Test
   void numbersMatchByIntegralText() {
      assertEquals("1", GanttLinkParser.idKey(1));
      assertEquals("1", GanttLinkParser.idKey(1.0));
      assertEquals("1", GanttLinkParser.idKey("1"));
      assertEquals("1", GanttLinkParser.idKey(" 1 "));
      assertEquals("1.5", GanttLinkParser.idKey(1.5));
      assertNull(GanttLinkParser.idKey(null));

      List<GanttLink> links = parse(GanttLinkParser.idKey(3.0), 1.0, null, null, Set.of("1", "3"));
      assertEquals(List.of(new GanttLink("1", "3", GanttLinkType.FS, 0.0)), links);
   }

   @Test
   void blankAndMalformedTokensAreSkipped() {
      assertTrue(parse("T05", "", null, null, null).isEmpty());
      assertTrue(parse("T05", null, null, null, null).isEmpty());
      assertTrue(parse("T05", " , ;", null, null, null).isEmpty());
      assertTrue(parse("T05", "+2", null, null, null).isEmpty());
      assertTrue(parse("T05", "SS", null, null, null).isEmpty());
      assertTrue(parse("T05", "SS+2", null, null, null).isEmpty());
      assertTrue(parse("T05", "-1", null, null, null).isEmpty());
      assertTrue(parse(null, "T02", null, null, null).isEmpty());

      // the parser does not drop unknown ids; the link element does
      List<GanttLink> links = parse("T05", "T99", null, null, Set.of("T05"));
      assertEquals(List.of(new GanttLink("T99", "T05", GanttLinkType.FS, 0.0)), links);

      // the good tokens around a bad one survive
      links = parse("T05", "T02,+2,T03", null, null, null);
      assertEquals(2, links.size());
   }

   @Test
   void anIdWithAHyphenAndDigitsIsAnId() {
      assertEquals(List.of(new GanttLink("PROJ-12", "T05", GanttLinkType.FS, 0.0)),
                   parse("T05", "PROJ-12", null, null, null));
      assertEquals(List.of(new GanttLink("A-1", "T05", GanttLinkType.FS, 0.0)),
                   parse("T05", "A-1", null, null, Set.of("T05")));
      assertEquals(List.of(new GanttLink("T04+2", "T05", GanttLinkType.FS, 0.0)),
                   parse("T05", "T04+2", null, null, null));
      assertEquals(List.of(new GanttLink("PROJ-12", "T05", GanttLinkType.SS, 2.0)),
                   parse("T05", "PROJ-12SS+2", null, null, null));
   }

   @Test
   void aNonNumericLagIsZero() {
      assertEquals(0.0, parse("T05", "T02", null, "abc", null).get(0).lag());
      assertEquals(0.0, parse("T05", "T02", null, Double.NaN, null).get(0).lag());
      assertEquals(0.0, parse("T05", "T02", null, "", null).get(0).lag());
      assertEquals(2.5, parse("T05", "T02", null, "2.5", null).get(0).lag());
   }

   @Test
   void packRoundTripsTheSpecExamples() {
      List<GanttLink> links = List.of(
         new GanttLink("T02", "T05", GanttLinkType.FS, 0),
         new GanttLink("T03", "T05", GanttLinkType.FS, 0),
         new GanttLink("T04", "T05", GanttLinkType.SS, 2));
      assertEquals("T02,T03,T04SS+2", GanttLinkParser.pack(links));
      assertEquals("T07FF",
                   GanttLinkParser.pack(List.of(new GanttLink("T07", "T05", GanttLinkType.FF, 0))));
      assertEquals("T06FS-1",
                   GanttLinkParser.pack(List.of(new GanttLink("T06", "T05", GanttLinkType.FS, -1))));
      assertEquals("", GanttLinkParser.pack(List.of()));

      // parse(pack(x)) gives x back
      assertEquals(links, parse("T05", GanttLinkParser.pack(links), null, null, null));
   }

   @Test
   void theLinkSetIgnoresSelfAndDuplicateLinks() {
      GanttLinkSet set = new GanttLinkSet();
      assertTrue(set.add(new GanttLink("A", "B", GanttLinkType.FS, 0)));
      assertFalse(set.add(new GanttLink("A", "B", GanttLinkType.FS, 5)), "repeat, first wins");
      assertTrue(set.add(new GanttLink("A", "B", GanttLinkType.SS, 0)), "other type is distinct");
      assertFalse(set.add(new GanttLink("C", "C", GanttLinkType.FS, 0)), "self link");
      assertEquals(2, set.links().size());
      assertEquals(0.0, set.links().get(0).lag());
   }
}
