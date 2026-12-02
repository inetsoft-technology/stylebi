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
package inetsoft.report.composition.execution;

import inetsoft.report.TableLens;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #83086. The ticks of a composite slider that come from the MV (association meta data)
 * are in the MV group order (a case-only tie is split by the first column: ABC::3 before
 * abc::1). TimeSliderVSAQuery.getData sorts them with sortNullFirst, as it does the ticks of a
 * table without the MV, so the order of the ticks is the same.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class TimeSliderMvTickOrderTest {
   @Test
   void mvTicksAreSortedLikeTheTicksWithoutMv() {
      // the order of the ticks read from the MV, as in the bug report
      Object[][] mv = {
         { null, 6 }, { " abc", 5 }, { "a%c", 7 }, { "a_c", 8 }, { "ABC", 3 }, { "abc", 1 },
         { "abc", 2 }, { "abc ", 4 }, { "abd", 11 }, { "null", 10 }, { "O'Brien", 9 }
      };
      // the order without the MV
      Object[][] expected = {
         { null, 6 }, { " abc", 5 }, { "a%c", 7 }, { "a_c", 8 }, { "abc", 1 }, { "abc", 2 },
         { "ABC", 3 }, { "abc ", 4 }, { "abd", 11 }, { "null", 10 }, { "O'Brien", 9 }
      };

      DefaultTableLens lens = new DefaultTableLens(mv.length + 1, 2);
      lens.setHeaderRowCount(1);
      lens.setObject(0, 0, "vs");
      lens.setObject(0, 1, "pid");

      for(int i = 0; i < mv.length; i++) {
         lens.setObject(i + 1, 0, mv[i][0]);
         lens.setObject(i + 1, 1, mv[i][1]);
      }

      TableLens sorted = TimeSliderVSAQuery.sortNullFirst(lens);
      List<String> actual = new ArrayList<>();

      for(int r = 1; sorted.moreRows(r); r++) {
         actual.add(sorted.getObject(r, 0) + "::" + sorted.getObject(r, 1));
      }

      List<String> exp = new ArrayList<>();

      for(Object[] row : expected) {
         exp.add(row[0] + "::" + row[1]);
      }

      assertEquals(exp, actual);
   }
}
