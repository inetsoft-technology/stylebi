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
package inetsoft.uql.viewsheet.internal;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.internal.richtitle.ProgressRun;
import inetsoft.util.css.CSSDictionary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The progress bar's default fill is the shipped Modern palette's first colour, kept as
 * constants so the rich title needs no chart class.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ProgressDefaultFillTest {
   @BeforeEach
   void readTheShippedCss() {
      CSSDictionary.resetDictionaryCache();
   }

   @Test
   void theLightFillIsTheModernPalettesFirstColour() {
      assertEquals(VSChartPaletteDefaults.modernPalette()[0], ProgressRun.DEFAULT_FILL_LIGHT);
      assertEquals(ProgressRun.DEFAULT_FILL_LIGHT, ProgressRun.defaultFill(false));
   }

   @Test
   void theDarkFillIsTheModernDarkPalettesFirstColour() {
      assertEquals(VSChartPaletteDefaults.darkPalette()[0], ProgressRun.DEFAULT_FILL_DARK);
      assertEquals(ProgressRun.DEFAULT_FILL_DARK, ProgressRun.defaultFill(true));
   }
}
