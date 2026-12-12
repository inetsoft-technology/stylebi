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
package inetsoft.web.viewsheet.command;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83868 criterion 17: the command carries oldestFetchTime, mvBacked and mvTime under
 * exactly these JSON names (the viewer reads them by name).
 */
@Tag("core")
class SetDataFreshnessCommandTest {
   @Test
   void jsonNamesAndNullsMatchTheViewerContract() throws Exception {
      JsonNode node = new ObjectMapper().valueToTree(
         new SetDataFreshnessCommand(1000L, true, 1000L));

      assertEquals(1000L, node.get("oldestFetchTime").asLong());
      assertTrue(node.get("mvBacked").asBoolean());
      assertEquals(1000L, node.get("mvTime").asLong());

      JsonNode plain = new ObjectMapper().valueToTree(
         new SetDataFreshnessCommand(2000L, false, null));

      assertFalse(plain.get("mvBacked").asBoolean());
      assertTrue(plain.get("mvTime").isNull());
   }
}
