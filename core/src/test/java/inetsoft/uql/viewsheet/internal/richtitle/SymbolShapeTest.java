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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.geom.Rectangle2D;

import static inetsoft.uql.viewsheet.internal.richtitle.SymbolShape.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SymbolShapeTest {
   @Test
   void eachShapeHasOnePath() {
      assertEquals("M5 1L9.5 9L0.5 9Z", UP.svgPath());
      assertEquals("M5 9L9.5 1L0.5 1Z", DOWN.svgPath());

      assertEquals(new Rectangle2D.Double(1, 4, 8, 2), FLAT.outline().getBounds2D());
      assertEquals(new Rectangle2D.Double(1, 1, 8, 8), DOT.outline().getBounds2D());

      for(SymbolShape shape : new SymbolShape[] { FLAT, DOT }) {
         String path = shape.svgPath();
         assertTrue(path.startsWith("M"), path);
         assertTrue(path.endsWith("Z"), path);
         assertFalse(path.matches(".*\\s[MLCQZ].*"), "no space before a command: " + path);
         assertFalse(path.matches(".*\\.\\d{4}.*"), "at most 3 decimals: " + path);
         assertFalse(path.contains("E"), "no exponent: " + path);
      }

      assertNull(AUTO.outline());
      assertNull(AUTO.svgPath());
   }

   @Test
   void directionReadsTheDriver() {
      assertEquals(UP, direction(5));
      assertEquals(DOWN, direction(-3));

      for(Object driver : new Object[] { 0, null, Double.NaN, Double.POSITIVE_INFINITY,
                                         Double.NEGATIVE_INFINITY })
      {
         assertEquals(FLAT, direction(driver), String.valueOf(driver));
      }

      assertEquals(UP, direction("12.4"));
      assertEquals(DOWN, direction(" -2 "));
      assertEquals(FLAT, direction("12.4%"));
      assertEquals(FLAT, direction(Boolean.TRUE));
   }

   @Test
   void resolveKeepsAFixedShape() {
      assertEquals(UP, UP.resolve(-1));
      assertEquals(DOWN, AUTO.resolve(-1));
   }

   @Test
   void wordsComeFromTheCatalog() {
      assertEquals("up", UP.word());
      assertEquals("down", DOWN.word());
      assertEquals("no change", FLAT.word());
      assertEquals("", DOT.word());
      assertNull(AUTO.word());
   }

   @Test
   void ofReadsANameInAnyCase() {
      assertEquals(UP, SymbolShape.of("up", null));
      assertEquals(FLAT, SymbolShape.of("FLAT", null));
      assertEquals(AUTO, SymbolShape.of("sideways", AUTO));
      assertNull(SymbolShape.of(null, null));
   }
}
