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
package inetsoft.util;

import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@Tag("core")
class ToolTest {
   @Test
   void testByteEncode() {
      String actual = Tool.byteEncode("A & B");
      assertEquals("A ~_26_~ B", actual);
   }

   @Test
   void testByteDecode() {
      Map<String, String> tests = new HashMap<>();
      tests.put("This string has no encoding", "This string has no encoding");
      tests.put("Not [encoded]", "Not [encoded]");
      tests.put("Not ~_encoded_~", "Not ~_encoded_~");
      tests.put("A[20][26][20]B", "A & B");
      tests.put("A~_20_~~_26_~~_20_~B", "A & B");
      tests.put("^[20]^", "^[20]^");
      tests.put("^[A[20][26][20]B]^", "^[A & B]^");

      for(Map.Entry<String, String> e : tests.entrySet()) {
         String input = e.getKey();
         String expected = e.getValue();
         String actual = Tool.byteDecode(input);
         assertEquals(expected, actual);
      }
   }

   static String[] invalidDates() {
      return new String[] {
         "05/21/2015 12:40:40 - 07/15/2017 04:54:16",
         "2015",
         "/5/2015",
         "/05/2015",
         "user1",
         "0123456/5/15",
         "abcdef/5/15",
         "220305",
         "20220305",
         "2015, notamonth 05",
         "05 notamonth 2015",
         "notamonth 05 2015",
      };
   }

   @ParameterizedTest(name = "Invalid date: {arguments}")
   @MethodSource("invalidDates")
   void invalidDate(String invalidDate) {
      assertFalse(Tool.isDate(invalidDate), String.format("Invalid date failed date check: %s", invalidDate));
   }

   static String[] validDates() {
      return new String[] {
         "2022-06-28T00:00:00.000-04:00",
         "2022-06-28T00:00:00.000+04:00",
         "2022-06-28T00:00:00.000+0400",
         "2022-06-28T00:00:00.000-0400",
         "2022-06-28T00:00:00.000+04",
         "2022-06-28T00:00:00.000-04",
         "2022-06-28T00:00:00.000+04:30",
         "2022-06-28T00:00:00.000-04:30",
         "2022-06-28",

         "2020-02-05T19:33:34.045871Z",
         "05/21/2015 12:40:40",
         "05/21/2015",
         "21/05/2015",
         "2015/05/21",
         "2013-07-05 00:00:00.0",

         "1/31/2022 6:13:00 AM",
         "1/31/2022 6:13:00 PM",
         "1/31/2022 6:13:00 am",
         "1/31/2022 6:13:00 pm",
         "1/31/2022 6:13:00 A.M.",
         "1/31/2022 6:13:00 P.M.",

         "2022, Jan 9",
         "2022, Jan 09",
         "2022, January 9",
         "2022, January 09",
         "Jan 9, 2022",
         "Jan 09, 2022",
         "9 Jan, 2022",
         "09 Jan, 2022",
      };
   };

   @ParameterizedTest(name = "Valid date: {arguments}")
   @MethodSource("validDates")
   void validDate(String validDate) {
      assertTrue(Tool.isDate(validDate), String.format("Valid date failed date check: %s", validDate));
   }

   @Test
   void getTimeFormatWithKeywordStyleProducesTimeComponent() {
      String original = SreeEnv.getProperty("format.time");

      try {
         SreeEnv.setProperty("format.time", "full");
         Date now = new Date();
         SimpleDateFormat fmt = Tool.getTimeFormat();

         assertEquals(DateFormat.getTimeInstance(DateFormat.FULL).format(now), fmt.format(now));
         assertNotEquals(DateFormat.getDateInstance(DateFormat.FULL).format(now), fmt.format(now));
      }
      finally {
         SreeEnv.setProperty("format.time", original);
      }
   }

   @Test
   void getDateTimeFormatWithKeywordStyleProducesDateAndTimeComponents() {
      String original = SreeEnv.getProperty("format.date.time");

      try {
         SreeEnv.setProperty("format.date.time", "full");
         Date now = new Date();
         SimpleDateFormat fmt = Tool.getDateTimeFormat();

         assertEquals(
            DateFormat.getDateTimeInstance(DateFormat.FULL, DateFormat.FULL).format(now), fmt.format(now));
         assertNotEquals(DateFormat.getDateInstance(DateFormat.FULL).format(now), fmt.format(now));
      }
      finally {
         SreeEnv.setProperty("format.date.time", original);
      }
   }

   // Bug #85238, a caller that changes the returned format can't change the next caller's
   @Test
   void dateFormatsAreNotShared() {
      assertNotSame(Tool.getDateFormat(), Tool.getDateFormat());
      assertNotSame(Tool.getTimeFormat(), Tool.getTimeFormat());
      assertNotSame(Tool.getDateTimeFormat(), Tool.getDateTimeFormat());
   }

   // Bug #77721, the folder path helpers that refuse a move into the folder itself or a subfolder
   @Test
   void isSameOrDescendantPath() {
      assertTrue(Tool.isSameOrDescendantPath("F", "F"));
      assertTrue(Tool.isSameOrDescendantPath("F", "F/G"));
      assertTrue(Tool.isSameOrDescendantPath("F", "F/G/F"));
      assertTrue(Tool.isSameOrDescendantPath("F/G", "F/G/H"));
      assertFalse(Tool.isSameOrDescendantPath("F", "Fx"));
      assertFalse(Tool.isSameOrDescendantPath("F", "Fx/F"));
      assertFalse(Tool.isSameOrDescendantPath("F/G", "F"));
      assertFalse(Tool.isSameOrDescendantPath("F", "G/F"));
      assertFalse(Tool.isSameOrDescendantPath(null, "F"));
      assertFalse(Tool.isSameOrDescendantPath("F", null));
      assertFalse(Tool.isSameOrDescendantPath(null, null));
      // paths are relative to the root, so the root "/" is not a "/"-prefix of "F"
      assertTrue(Tool.isSameOrDescendantPath("/", "/"));
      assertFalse(Tool.isSameOrDescendantPath("/", "F"));
   }

   @Test
   void isDescendantPath() {
      assertFalse(Tool.isDescendantPath("F", "F"));
      assertTrue(Tool.isDescendantPath("F", "F/F"));
      assertTrue(Tool.isDescendantPath("F", "F/G/F"));
      assertFalse(Tool.isDescendantPath("F", "Fx"));
      assertFalse(Tool.isDescendantPath("F", "Fx/F"));
      assertFalse(Tool.isDescendantPath("F/G", "F"));
      assertFalse(Tool.isDescendantPath(null, "F/G"));
      assertFalse(Tool.isDescendantPath("F", null));
      assertFalse(Tool.isDescendantPath("/", "/"));
      assertFalse(Tool.isDescendantPath("/", "F"));
   }

   // bug #83024
   @Test
   void replaceLocalhostNullStaysNull() {
      assertNull(Tool.replaceLocalhost(null));
   }

   @Test
   void replaceLocalhostKeepsOtherLinksAndRewritesLocalhost() {
      assertEquals("https://example.com/sree", Tool.replaceLocalhost("https://example.com/sree"));
      String ip = Tool.getIP();
      String actual = Tool.replaceLocalhost("http://localhost:8080/sree");

      if(ip != null && !ip.isEmpty()) {
         assertEquals("http://" + ip + ":8080/sree", actual);
      }
      else {
         assertEquals("http://localhost:8080/sree", actual);
      }
   }
}
