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
package inetsoft.uql.asset.sync;

import inetsoft.test.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.viewsheet.Viewsheet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Map;

/**
 * Bug #86186: a chain or swap of columns whose names have special characters, or are a part of
 * each other.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChainedColumnNamesTest extends RenameTestSupport {
   // names before the save, and the new name of the second column
   @ParameterizedTest
   @CsvSource(quoteCharacter = '`', value = {
      "total amount, unit qty, total amount", "a$1, $b, c$\\1", "a.b, b.c, c.d.e",
      "say \"x\", it's, old", "\u91d1\u989d, \u6570\u91cf, \u91d1\u989d", "Amount, AMOUNT, Amount",
      "a<b>&c, x]]>y, a<b>&c", "m, e, f", "qty, total qty, qty", "value, formula, Sum" })
   void renamesInChain(String first, String second, String newSecond) throws Exception {
      AssetEntry ws = worksheet("ws", new Object[][] {
         { "region", first, second }, { "E", 1, 2 }, { "W", 10, 9 } }, "T");
      Viewsheet vs = addAll(new Viewsheet(ws), "1", table("T"), first);
      AssetEntry entry = viewsheet("vs", addAll(vs, "2", table("T"), second));
      addBookmark(entry, ALICE);

      renameInWorksheet(ws, "T." + first, second, "T." + second, newSecond);

      Map<String, String> expected = allStates("", "1", "T", second);
      expected.putAll(allStates("", "2", "T", newSecond));
      assertStates(expected, entry, ALICE);
   }
}
