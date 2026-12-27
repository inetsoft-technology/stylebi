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
package inetsoft.util;

import inetsoft.uql.viewsheet.internal.CalendarQuickRange;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85437, criterion I1: the strings of the Date field exist in all five properties files in
 * the same change as their first use. The key is the English text itself.
 */
@Tag("core")
class SrinterDateFieldKeysTest {
   private static final List<String> KEYS = List.of(
      "Quick ranges", "Select dates", "Select date", "Custom range", "Choose dates",
      "Choose date", "Previous month", "Next month", "No dates selected", "Date", "Start date",
      "End date", "live", "Live: moves with today",
      "{0} moves with today: it is re-evaluated each time the dashboard opens.",
      "Outside the allowed dates", "{0}, outside the allowed dates", "None",
      "Today", "Yesterday", "Last 7 days", "Last 28 days", "Last 30 days", "This month",
      "Last month", "This year",
      "Not a valid start date. Type it like {0}, or pick a day.",
      "Not a valid end date. Type it like {0}, or pick a day.",
      "Not a valid date. Type it like {0}, or pick a day.",
      "The end was before the start, so the dates were swapped.",
      "End date limited to {0}, the last allowed date.",
      "Start date limited to {0}, the first allowed date.",
      "Quick ranges after {0} are outside the allowed dates.",
      "Quick ranges before {0} are outside the allowed dates.",
      "Control", "Date field", "Classic calendar", "Mode", "Single date", "Date range",
      "Default quick range",
      // Bug #85489, L2
      "This quarter", "Last quarter", "This fiscal quarter", "Last fiscal quarter",
      "This fiscal year", "Last fiscal year", "All time",
      "Fiscal year start month", "Fiscal year start day",
      "Used by the fiscal quarter and fiscal year quick ranges. January 1 gives the same dates as the calendar quarter and year.",
      "January", "February", "March", "April", "May", "June", "July", "August", "September",
      "October", "November", "December",
      "From", "To", "Anchor", "Offset", "Unit", "Day", "Week", "Month", "Quarter", "Year",
      "Start of week", "End of week", "Start of month", "End of month", "Start of quarter",
      "End of quarter", "Start of fiscal quarter", "End of fiscal quarter",
      "Start of fiscal year", "End of fiscal year", "Fixed date", "Relative", "Enter a label.",
      "A quick range with this label already exists.",
      "The label cannot be the name of a built-in quick range.", "From must not be after To.",
      "The offset must be between -100000 and 100000.", "General tab: a value is not valid.",
      "Quick range entries", "The default quick range was set to None.", "Enter a valid date.",
      "Label", "Add", "Remove", "Move up", "Move down");

   @ParameterizedTest
   @ValueSource(strings = {
      "src/main/resources/inetsoft/util/srinter.properties",
      "../community-examples/localize/srinter_en_US.properties",
      "../community-examples/localize/srinter_fr_FR.properties",
      "../community-examples/localize/srinter_ja_JP.properties",
      "../community-examples/localize/srinter_zh_CN.properties"
   })
   void everyDateFieldKeyExists(String relativePath) throws Exception {
      String basedir = System.getProperty("basedir");
      assertNotNull(basedir, "basedir system property is not set (it is set by Maven surefire)");
      Path file = Path.of(basedir).resolve(relativePath).normalize();
      assertTrue(Files.isRegularFile(file), "Catalog bundle not found: " + file);
      PropertyResourceBundle bundle;

      try(InputStream in = Files.newInputStream(file)) {
         bundle = new PropertyResourceBundle(in);
      }

      List<String> missing = new ArrayList<>();

      for(String key : KEYS) {
         if(!bundle.containsKey(key)) {
            missing.add(key);
         }
      }

      assertTrue(missing.isEmpty(), relativePath + " is missing " + missing);
   }

   /**
    * The quick range names the resolver accepts are catalog keys, so the dialog and the panel
    * can show them in the user's language.
    */
   @ParameterizedTest
   @ValueSource(strings = { "src/main/resources/inetsoft/util/srinter.properties" })
   void everyBuiltInLabelIsAKey(String relativePath) throws Exception {
      Path file = Path.of(System.getProperty("basedir")).resolve(relativePath).normalize();
      PropertyResourceBundle bundle;

      try(InputStream in = Files.newInputStream(file)) {
         bundle = new PropertyResourceBundle(in);
      }

      for(String id : CalendarQuickRange.BUILT_INS) {
         String label = CalendarQuickRange.labelOf(id);
         assertTrue(bundle.containsKey(label), label);
         assertEquals(label, bundle.getString(label));
      }
   }
}
