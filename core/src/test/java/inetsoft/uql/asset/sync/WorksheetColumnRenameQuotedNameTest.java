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
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.CalculateRef;
import inetsoft.uql.viewsheet.Viewsheet;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Source;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #86280: a column of a worksheet is renamed to a name with an apostrophe, and the rename is
 * carried into a stored dashboard on the worksheet as the composer does it (the worksheet is
 * saved, then the dependency transform rewrites the stored dashboard and its bookmarks). A
 * calculated field with the script option must stay valid JavaScript, and the name written by
 * the formula editor, field["Customer's Total"], must be followed when it is renamed back. A
 * calculated field with the SQL option (the default) keeps field['...'], the only form the SQL
 * push-down reads. The calculated fields are real {@link CalculateRef}s, written to XML by the
 * repository, not hand-built XML.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  RenameTestSupport.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class WorksheetColumnRenameQuotedNameTest extends RenameTestSupport {
   private static final String NAME = "Customer's Total";

   @BeforeAll
   static void createContext() {
      js = Context.newBuilder("js").option("engine.WarnInterpreterOnly", "false").build();
   }

   @AfterAll
   static void closeContext() {
      js.close();
   }

   @Test
   void renameToANameWithAnApostrophe() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry entry = dashboard(ws, "amount", "field['amount']*2", "T['amount'];");
      addBookmark(entry, ALICE);

      renameInWorksheet(ws, "T.amount", NAME);

      for(Viewsheet vs : new Viewsheet[] { load(entry), restore(entry, ALICE) }) {
         assertEquals("field[\"Customer's Total\"]*2", expression(vs, "script"));
         assertEquals("field['Customer's Total']*2", expression(vs, "sql"));
      }

      Viewsheet vs = load(entry);
      assertEquals("T[\"Customer's Total\"];", vs.getViewsheetInfo().getOnInit());
      assertValidScript(expression(vs, "script"));
      assertValidScript(vs.getViewsheetInfo().getOnInit());
   }

   @Test
   void renameBackFromANameWithAnApostrophe() throws Exception {
      AssetEntry ws = worksheet("ws", new Object[][] { { "region", NAME, "qty" },
                                                       { "E", 1, 2 }, { "W", 10, 9 } }, "T");
      AssetEntry entry = dashboard(ws, NAME, "field[\"Customer's Total\"]*2",
                                   "T[\"Customer's Total\"];");
      addBookmark(entry, ALICE);

      renameInWorksheet(ws, "T." + NAME, "amount");

      for(Viewsheet vs : new Viewsheet[] { load(entry), restore(entry, ALICE) }) {
         assertEquals("field[\"amount\"]*2", expression(vs, "script"));
         assertEquals("field[\"amount\"]*2", expression(vs, "sql"));
      }

      assertEquals("T[\"amount\"];", load(entry).getViewsheetInfo().getOnInit());
   }

   @Test
   void plainNameIsWrittenAsBefore() throws Exception {
      AssetEntry ws = worksheet("ws", "T");
      AssetEntry entry = dashboard(ws, "amount", "field['amount']*2", "T['amount'];");

      renameInWorksheet(ws, "T.amount", "total");

      Viewsheet vs = load(entry);
      assertEquals("field['total']*2", expression(vs, "script"));
      assertEquals("field['total']*2", expression(vs, "sql"));
      assertEquals("T['total'];", vs.getViewsheetInfo().getOnInit());
   }

   /**
    * A dashboard on table T with a chart of the column, a calculated field "script" with the
    * script option and a calculated field "sql" with the SQL option, both of the same expression,
    * and an onInit script.
    */
   private AssetEntry dashboard(AssetEntry ws, String column, String expression, String onInit)
      throws Exception
   {
      Viewsheet vs = new Viewsheet(ws);
      addChart(vs, "Chart1", table("T"), column);
      vs.addCalcField("T", calcField("script", expression, false));
      vs.addCalcField("T", calcField("sql", expression, true));
      vs.getViewsheetInfo().setOnInit(onInit);
      return viewsheet("vs", vs);
   }

   private static CalculateRef calcField(String name, String expression, boolean sql) {
      ExpressionRef ref = new ExpressionRef(null, name);
      ref.setExpression(expression);
      ref.setDataType(XSchema.DOUBLE);
      CalculateRef calc = new CalculateRef();
      calc.setDataRef(ref);
      calc.setName(name);
      calc.setSQL(sql);
      return calc;
   }

   private static String expression(Viewsheet vs, String name) {
      return ((ExpressionRef) vs.getCalcField("T", name).getDataRef()).getExpression();
   }

   private static void assertValidScript(String script) {
      js.parse(Source.create("js", "function f(field, T) { return " + script + " }"));
   }

   private static Context js;
}
