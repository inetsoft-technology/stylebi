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
package inetsoft.uql.util.filereader;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bug #83918: a fraction-less and a fractional variant of one date-time shape merge to the
 * fractional format, whichever row comes first.
 */
@Tag("core")
class ColumnTypeMergerFractionTest {
   @Test
   void fractionVariant() {
      assertTrue(ColumnTypeMerger.isFractionVariant("yyyy-M-d'T'H:mm:ssXXX",
                                                    "yyyy-M-d'T'H:mm:ss.SSSXXX"));
      assertTrue(ColumnTypeMerger.isFractionVariant("yyyy-M-d H:mm:ss", "yyyy-M-d H:mm:ss.SSS"));
      assertFalse(ColumnTypeMerger.isFractionVariant("yyyy-M-d H:mm:ss.SSS", "yyyy-M-d H:mm:ss"));
      assertFalse(ColumnTypeMerger.isFractionVariant("yyyy-M-d H:mm:ssXXX",
                                                     "yyyy-M-d H:mm:ss.SSS"));
      assertFalse(ColumnTypeMerger.isFractionVariant("yyyy-M-d", "yyyy-M-d H:mm:ss.SSS"));
   }

   @Test
   void mergesToTheFractionalFormat() {
      for(String[] rows : new String[][] {
         { "2026-02-05T14:30:00Z", "2026-02-05T14:30:00.123456Z" },
         { "2026-02-05T14:30:00.123456Z", "2026-02-05T14:30:00Z" } })
      {
         ColumnTypeMerger merger = new ColumnTypeMerger(1);
         merger.add(0, rows[0]);
         merger.add(0, rows[1]);
         assertEquals("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", merger.getTypeFormat(0).getFormat());
      }
   }
}
