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

package inetsoft.report.script.formula;

import inetsoft.test.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #81588 (fixed on the 13.8 line): the text of a formula cell range such as [2,1]:[5,3] is
 * parsed with CellRange.parse and adjusted when a row or a column is inserted in the composer.
 * The bounds are set only by init(), which runs on a clone, so the adjust of the parsed range
 * started from zeros and gave [0,0]:[0,0].
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class PositionalCellRangeAdjustTest {
   /**
    * adjustIndex(row, col, rdiff, cdiff): a row or a column is inserted (diff 1) or deleted (-1)
    * at the given position. The row of the insert before the top moves the whole range, inside
    * the range it grows the range, after it nothing changes.
    */
   @ParameterizedTest(name = "{0} adjust({1}, {2}, {3}, {4}) = {5}")
   @CsvSource({
      // a row inserted inside the range grows it (the example of the bug)
      "'[2,1]:[5,3]', 3, 0, 1, 0, '[2,1]:[6,3]'",
      // a row inserted before the range moves it
      "'[2,1]:[5,3]', 1, 0, 1, 0, '[3,1]:[6,3]'",
      // a row inserted after the range leaves it alone
      "'[2,1]:[5,3]', 9, 0, 1, 0, '[2,1]:[5,3]'",
      // a row deleted inside the range shrinks it
      "'[2,1]:[5,3]', 4, 0, -1, 0, '[2,1]:[4,3]'",
      // a column inserted inside the range grows it, before the range moves it
      "'[2,1]:[5,3]', 0, 2, 0, 1, '[2,1]:[5,4]'",
      "'[2,1]:[5,3]', 0, 0, 0, 1, '[2,2]:[5,4]'",
      // a * bound stays a *
      "'[2,1]:[*,3]', 3, 0, 1, 0, '[2,1]:[*,3]'",
      // relative (negative) bounds move with the formula cell and stay as they are
      "'[-2,1]:[-1,3]', -1, -1, 1, 1, '[-2,2]:[-1,4]'",
      "'[-4,1]:[5,3]', 3, 0, 1, 0, '[-4,1]:[6,3]'",
      // a named column stays, the rows are still adjusted
      "'[2,state]:[5,state]', 3, 0, 1, 0, '[2,state]:[6,state]'",
      // the composer passes -1 to move the whole range with a pasted cell
      "'[2,1]:[5,3]', -1, -1, 2, 1, '[4,2]:[7,4]'",
      // reversed bounds keep their order
      "'[5,3]:[2,1]', 3, 0, 1, 0, '[6,3]:[2,1]'",
      // an absolute bound moved above row or column 0 stays absolute at 0
      "'[0,1]:[3,1]', -1, -1, -1, 0, '[0,1]:[2,1]'",
      "'[2,0]:[5,2]', -1, -1, 0, -1, '[2,0]:[5,1]'" })
   void aParsedRangeKeepsItsBoundsWhenARowOrColumnIsInserted(String range, int row, int col,
                                                            int rdiff, int cdiff,
                                                            String expected)
      throws Exception
   {
      CellRange parsed = CellRange.parse(range);
      parsed.adjustIndex(row, col, rdiff, cdiff);
      assertEquals(expected, parsed.toString());
   }
}
