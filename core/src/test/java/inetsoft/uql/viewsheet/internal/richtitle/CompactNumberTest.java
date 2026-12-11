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

import inetsoft.report.internal.table.TableFormat;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XConstants;
import inetsoft.util.ExtendedDecimalFormat;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.Format;
import java.util.Date;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class CompactNumberTest {
   private static Format decimal(String pattern) {
      return TableFormat.getFormat(XConstants.DECIMAL_FORMAT, pattern);
   }

   @Test
   void theQ2Table() {
      assertEquals("$4.82M", CompactNumber.format(4823117, decimal("$#,##0")));
      assertEquals("12.6M", CompactNumber.format(12550000, decimal("#,##0")));
      assertEquals("412K", CompactNumber.format(412345, decimal("#,##0.00")));
      assertEquals("($4.82M)", CompactNumber.format(-4823117, decimal("$#,##0;($#,##0)")));
      assertEquals("1,230B", CompactNumber.format(1234000000000L, decimal("#,##0")));
   }

   @Test
   void trailingZerosAreDropped() {
      assertEquals("4.8M", CompactNumber.format(4800000, decimal("#,##0")));
      assertEquals("12M", CompactNumber.format(12000000, decimal("#,##0")));
   }

   @Test
   void roundingUpMovesToTheNextUnit() {
      assertEquals("1M", CompactNumber.format(999999, decimal("#,##0")));
      assertEquals("999K", CompactNumber.format(999499, decimal("#,##0")));
   }

   @Test
   void theRoundingOptionIsHonoured() {
      ExtendedDecimalFormat format = new ExtendedDecimalFormat("$#,##0");
      assertEquals("$4.83M", CompactNumber.format(4826000, format));

      format.setRounding(RoundingMode.DOWN);
      assertEquals("$4.82M", CompactNumber.format(4826000, format));

      format.setRounding(RoundingMode.FLOOR);
      assertEquals("-$4.83M", CompactNumber.format(-4826000, format));
   }

   @Test
   void noRoundingAllowedMeansCompactOnlyWhenExact() {
      ExtendedDecimalFormat format = new ExtendedDecimalFormat("$#,##0");
      format.setRounding(RoundingMode.UNNECESSARY);

      assertNull(CompactNumber.format(4823117, format));
      assertEquals("$4.82M", CompactNumber.format(4820000, format));
   }

   @Test
   void noFormatShowsPlainDigits() {
      assertEquals("4.82M", CompactNumber.format(4823117, null));
      assertEquals("-4.82M", CompactNumber.format(-4823117, null));
      assertEquals("1,230B", CompactNumber.format(1234000000000L, null));
   }

   @Test
   void exactDivisionRoundsHalfUp() {
      assertEquals("4.83M", CompactNumber.format(4825000.0, null));
   }

   @Test
   void theDigitsFollowTheFormatsSymbols() {
      DecimalFormat format =
         new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.GERMANY));
      assertEquals("4,82M", CompactNumber.format(4823117, format));
      assertEquals("1.230B", CompactNumber.format(1234000000000L, format));
   }

   @Test
   void noCompactForm() {
      Format plain = decimal("#,##0");
      assertNull(CompactNumber.format(999, plain));
      assertNull(CompactNumber.format(null, plain));
      assertNull(CompactNumber.format(Double.NaN, plain));
      assertNull(CompactNumber.format(Double.POSITIVE_INFINITY, plain));
      assertNull(CompactNumber.format(new Date(), TableFormat.getFormat(
         XConstants.DATE_FORMAT, "yyyy-MM-dd")));
      assertNull(CompactNumber.format(1234567,
                                      TableFormat.getFormat(XConstants.PERCENT_FORMAT, null)));
      assertNull(CompactNumber.format(1234567, decimal("#,##0‰")));
      assertNull(CompactNumber.format(1234567, decimal("#,##0.0M")));
      assertNull(CompactNumber.format("n/a", plain));
   }

   @Test
   void aNumericStringGoesCompact() {
      assertEquals("$4.82M", CompactNumber.format("4823117", decimal("$#,##0")));
      assertNull(CompactNumber.format("4823117", null));
   }
}
