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
package inetsoft.web.graph.model.dialog;

import org.junit.jupiter.api.Tag;
 import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the Gantt worksheet hint text in {@code common.DataEditor.ganttDateField}: it documents
 * that End = Start + duration, and points to preparing the dates in a worksheet.
 */
@Tag("core")
class GanttDurationHintTest {
   @Test
   void testStartPlusDurationDocumented() throws Exception {
      Properties props = new Properties();

      try(InputStream in = getClass().getResourceAsStream("/inetsoft/util/srinter.properties")) {
         assertNotNull(in);
         props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
      }

      String text = props.getProperty("common.DataEditor.ganttDateField");
      assertNotNull(text);
      assertTrue(text.contains("End = Start + duration"), text);
      assertTrue(text.contains("worksheet"), text);
   }
}
