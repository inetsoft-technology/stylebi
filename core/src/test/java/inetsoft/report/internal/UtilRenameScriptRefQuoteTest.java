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
package inetsoft.report.internal;

import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Source;
import org.junit.jupiter.api.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #86280: renaming a worksheet column to a name with a quote must leave scripts and script
 * expression columns valid JavaScript, while a SQL-mode expression keeps field['...'], the only
 * form the SQL push-down reads.
 */
@Tag("core")
class UtilRenameScriptRefQuoteTest {
   @BeforeAll
   static void createContext() {
      js = Context.newBuilder("js").option("engine.WarnInterpreterOnly", "false").build();
   }

   @AfterAll
   static void closeContext() {
      js.close();
   }

   @Test
   void singleQuotedReadSwitchesToDoubleQuotesForANameWithAnApostrophe() {
      assertScript("field[\"Customer's Total\"]*2", "amount", "Customer's Total",
                   "field['amount']*2");
   }

   @Test
   void doubleQuotedReadSwitchesToSingleQuotesForANameWithADoubleQuote() {
      assertScript("field['Say \"Hi\"']*2", "amount", "Say \"Hi\"", "field[\"amount\"]*2");
   }

   @Test
   void doubleQuotedReadKeepsItsQuoteForANameWithAnApostrophe() {
      assertScript("field[\"Customer's Total\"]*2", "amount", "Customer's Total",
                   "field[\"amount\"]*2");
   }

   @Test
   void renameBackFromANameWithAnApostrophe() {
      assertScript("field[\"amount\"]*2", "Customer's Total", "amount",
                   "field[\"Customer's Total\"]*2");
   }

   @Test
   void dotReadBecomesABracketReadWhenTheNewNameIsNotAnIdentifier() {
      assertScript("field[\"Customer's Total\"]*2", "amount", "Customer's Total",
                   "field.amount*2");
      assertScript("field['Net Amount'] + 1", "amount", "Net Amount", "field.amount + 1");
   }

   @Test
   void readOfAnotherTableIsQuotedTheSameWay() {
      assertScript("Other[\"Customer's Total\"] + 1", "amount", "Customer's Total",
                   "Other['amount'] + 1");
   }

   @Test
   void plainNamesKeepTheAuthorsQuote() {
      assertScript("field['Total']*2", "amount", "Total", "field['amount']*2");
      assertScript("field[\"Total\"]*2", "amount", "Total", "field[\"amount\"]*2");
      assertScript("field.Total*2", "amount", "Total", "field.amount*2");
   }

   @Test
   void sqlExpressionKeepsTheSingleQuotedForm() {
      // PreAssetQuery pushes field['Customer's Total'] down as a."Customer's Total"
      assertEquals("field['Customer's Total'] * 2",
                   Util.renameScriptRefDepended("amount", "Customer's Total",
                                                "field['amount'] * 2", null, true));
      assertEquals("field['Total'] * 2",
                   Util.renameScriptRefDepended("amount", "Total", "field['amount'] * 2",
                                                null, true));
   }

   @Test
   void lookupKeyLiteralKeepsTheOldNameWhenTheNewNameHasAQuote() {
      // Bug #79830 rewrites field['old'] inside the literal; a quote in the new name can't be
      // written there without escaping it for the literal, so the literal is left as it was
      String script = "CATEGORIES[\"CATEGORY_NAME? CATEGORY_ID==field['amount']\"]";

      assertScript(script, "amount", "Customer's Total", script);
      assertScript("CATEGORIES[\"CATEGORY_NAME? CATEGORY_ID==field['Total']\"]",
                   "amount", "Total", script);
   }

   private static void assertScript(String expected, String oname, String nname, String script) {
      String result = Util.renameScriptRefDepended(oname, nname, script);

      assertEquals(expected, result);
      // throws a PolyglotException with a syntax error if the script is not valid JS
      js.parse(Source.create("js", "function f(field, Other, CATEGORIES) { return " +
         result + "; }"));
   }

   private static Context js;
}
