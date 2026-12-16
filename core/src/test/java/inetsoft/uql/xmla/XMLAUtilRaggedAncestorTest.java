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

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82516: members of a ragged hierarchy whose parent is a hidden level have no parent unique
 * name; their ancestors are resolved by unique name prefix against the level's member table.
 */
@Tag("core")
class XMLAUtilRaggedAncestorTest {
   private static final int COUNTRY = 1;
   private static final int STATE = 2;
   private static final int CITY = 3;

   @Test
   void prefixesOfPlainName() {
      assertEquals(List.of("[Store]", "[Store].[Israel]", "[Store].[Israel].[Haifa]"),
                   XMLAUtil.uNamePrefixes("[Store].[Israel].[Haifa]"));
   }

   @Test
   void escapedBracketIsNotASegmentBoundary() {
      assertEquals(List.of("[Store]", "[Store].[A]].B]", "[Store].[A]].B].[X]"),
                   XMLAUtil.uNamePrefixes("[Store].[A]].B].[X]"));
   }

   @Test
   void dotsInsideBracketsAreNotBoundaries() {
      assertEquals(List.of("[Store]", "[Store].[St. Louis]"),
                   XMLAUtil.uNamePrefixes("[Store].[St. Louis]"));
   }

   @Test
   void keyReferenceSegments() {
      assertEquals(List.of("[Dim]", "[Dim].[Hier]", "[Dim].[Hier].&[12]"),
                   XMLAUtil.uNamePrefixes("[Dim].[Hier].&[12]"));
   }

   @Test
   void malformedNamesStopWithoutThrowing() {
      assertEquals(List.of("[A]"), XMLAUtil.uNamePrefixes("[A].B"));
      assertEquals(List.of(), XMLAUtil.uNamePrefixes("[A"));
      assertEquals(List.of(), XMLAUtil.uNamePrefixes(""));
      assertEquals(List.of(), XMLAUtil.uNamePrefixes(null));
   }

   @Test
   void israelStoreGetsCountryAndCityButNoState() {
      String store22 = "[Store].[Israel].[Israel].[Haifa].[Store 22]";
      assertEquals("[Store].[Israel]", resolve(store22, COUNTRY));
      assertNull(resolve(store22, STATE));
      assertEquals("[Store].[Israel].[Israel].[Haifa]", resolve(store22, CITY));
   }

   @Test
   void washingtonStoreGetsCountryAndCityButNoState() {
      String store24 = "[Store].[USA].[USA].[Washington].[Store 24]";
      assertEquals("[Store].[USA]", resolve(store24, COUNTRY));
      assertNull(resolve(store24, STATE));
      assertEquals("[Store].[USA].[USA].[Washington]", resolve(store24, CITY));
   }

   @Test
   void vaticanStoreGetsOnlyCountry() {
      String store17 = "[Store].[Vatican].[Vatican].[#null].[Store 17]";
      assertEquals("[Store].[Vatican]", resolve(store17, COUNTRY));
      assertNull(resolve(store17, STATE));
      assertNull(resolve(store17, CITY));
   }

   @Test
   void completeRowIsUnchanged() {
      String hq = "[Store].[USA].[CA].[Alameda].[HQ]";
      assertEquals("[Store].[USA]", resolve(hq, COUNTRY));
      assertEquals("[Store].[USA].[CA]", resolve(hq, STATE));
      assertEquals("[Store].[USA].[CA].[Alameda]", resolve(hq, CITY));
   }

   @Test
   void siblingPrefixDoesNotMatch() {
      String store = "[Store].[USA West].[Store 1]";
      assertEquals("[Store].[USA West]", resolve(store, COUNTRY));

      // with only [Store].[USA] in the table, [Store].[USA West] must not be mistaken for it
      Map<String, MemberObject> usaOnly = table(COUNTRY, "[Store].[USA]");
      assertNull(XMLAUtil.resolveAncestorByPrefix(store, COUNTRY, usaOnly::get));
   }

   @Test
   void hitOnWrongLevelIsRejected() {
      Map<String, MemberObject> countries = new HashMap<>();
      countries.put("[Store].[Israel]", member("[Store].[Israel]", STATE));
      assertNull(XMLAUtil.resolveAncestorByPrefix("[Store].[Israel].[Haifa]", COUNTRY,
                                                  countries::get));
   }

   @Test
   void tableBackedLookup() {
      XMLATableNode countries = new XMLATableNode(
         List.of(member("[Store].[Israel]", COUNTRY), member("[Store].[USA]", COUNTRY)), "c");
      MemberObject hit = XMLAUtil.resolveAncestorByPrefix(
         "[Store].[Israel].[Israel].[Haifa].[Store 22]", COUNTRY,
         uName -> countries.findMember(uName, true));
      assertEquals("[Store].[Israel]", hit.uName);
   }

   private static String resolve(String uName, int level) {
      MemberObject hit = XMLAUtil.resolveAncestorByPrefix(uName, level, TABLES.get(level)::get);
      return hit == null ? null : hit.uName;
   }

   private static MemberObject member(String uName, int lNum) {
      MemberObject mobj = new MemberObject(uName);
      mobj.lNum = lNum;
      return mobj;
   }

   private static Map<String, MemberObject> table(int lNum, String... uNames) {
      Map<String, MemberObject> map = new HashMap<>();

      for(String uName : uNames) {
         map.put(uName, member(uName, lNum));
      }

      return map;
   }

   /** Level member tables modelled on eMondrian FoodMart "Sales Ragged" (hidden levels absent). */
   private static final Map<Integer, Map<String, MemberObject>> TABLES = Map.of(
      COUNTRY, table(COUNTRY, "[Store].[Israel]", "[Store].[USA]", "[Store].[USA West]",
                     "[Store].[Vatican]"),
      STATE, table(STATE, "[Store].[USA].[CA]", "[Store].[USA].[WA]"),
      CITY, table(CITY, "[Store].[Israel].[Israel].[Haifa]", "[Store].[USA].[USA].[Washington]",
                  "[Store].[USA].[CA].[Alameda]"));
}
