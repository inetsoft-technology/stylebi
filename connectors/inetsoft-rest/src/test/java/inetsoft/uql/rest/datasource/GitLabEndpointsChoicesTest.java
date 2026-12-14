/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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
package inetsoft.uql.rest.datasource;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The placeholder choice lists in the GitLab catalogue. A list without a trailing {@code ...}
 * is closed: the external service refuses any value outside it, so a list must name every value the
 * GitLab API accepts, and a parameter that takes free text must be written as an open list.
 */
class GitLabEndpointsChoicesTest {
   private static final String RESOURCE = "/inetsoft/uql/rest/datasource/gitlab/endpoints.json";

   @Test
   void issuesStateListAcceptsAll() throws Exception {
      List<String> lists = lists("State", "/issues?");
      assertEquals(3, lists.size(), "Issues, Group Issues and Project Issues");

      for(String list : lists) {
         assertEquals("opened|closed|all", list);
      }
   }

   @Test
   void milestoneListIsOpen() throws Exception {
      List<String> lists = lists("Milestone", "");
      assertEquals(6, lists.size(), "three merge request and three issues statistics endpoints");

      for(String list : lists) {
         assertEquals("None|Any|...", list);
      }
   }

   @Test
   void unrelatedClosedListStaysClosed() throws Exception {
      assertFalse(lists("Scope", "/issues?").isEmpty());

      for(String list : lists("Scope", "/issues?")) {
         assertFalse(list.endsWith("..."), list);
      }
   }

   private static List<String> lists(String name, String suffixContains) throws Exception {
      String text;

      try(InputStream in = GitLabEndpointsChoicesTest.class.getResourceAsStream(RESOURCE)) {
         assertNotNull(in, RESOURCE);
         text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }

      String open = "{" + name + "?:";
      List<String> result = new ArrayList<>();

      for(String line : text.split("\n")) {
         if(!line.contains("\"suffix\"") || !line.contains(suffixContains)) {
            continue;
         }

         int start = line.indexOf(open);

         if(start >= 0) {
            int from = start + open.length();
            result.add(line.substring(from, line.indexOf('}', from)));
         }
      }

      return result;
   }
}
