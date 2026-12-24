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
package inetsoft.web.admin.properties;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85238: the generic property writes stored date patterns and Login As values that the
 * server can't use.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class PropertyValueValidatorTest {
   @ParameterizedTest
   @CsvSource({
      "format.date, yyyy-MM-dd",
      "format.date.time, medium",
      "format.time, SHORT",
      "inetsoft.org.org1.format.date, FULL",
      "format.date, ''",
      "login.loginas, on",
      "login.loginas, On",
      "login.loginas, false",
      "inetsoft.org.org1.login.loginas, off",
      "some.other.property, foo"
   })
   void accepts(String name, String value) {
      assertNull(PropertyValueValidator.findProblem(name, value, null));
   }

   @ParameterizedTest
   @CsvSource({
      "format.date, foo",
      "format.date.time, yyyy-MM-dd b",
      "Format.Time, bbb",
      "inetsoft.org.org1.format.date.time, foo",
      "login.loginas, true",
      "inetsoft.org.org1.login.loginas, 1"
   })
   void refuses(String name, String value) {
      String problem = PropertyValueValidator.findProblem(name, value, null);

      assertNotNull(problem);
      assertTrue(problem.contains(name), problem);
   }

   @ParameterizedTest
   @CsvSource({
      "login.loginas, ON, on",
      "login.loginas, Off, off",
      "format.date, MEDIUM, MEDIUM"
   })
   void storesLoginAsInLowerCase(String name, String value, String stored) {
      assertEquals(stored, PropertyValueValidator.canonicalize(name, value));
   }

   @Test
   void storesADateFormatWithoutSurroundingSpaces() {
      assertEquals("medium", PropertyValueValidator.canonicalize("format.date", " medium "));
   }
}
