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
package inetsoft.report.composition.execution;

import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.web.composer.ws.RenameColumnController;
import inetsoft.web.viewsheet.service.CommandDispatcher;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Source;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Bug #86280: a column of a table bound to a database is renamed in the worksheet to a name with
 * an apostrophe, through the composer's rename entry point. The expression columns of the same
 * table are rewritten by their option: the script column gets the quote that keeps it valid
 * JavaScript, and the SQL expression keeps field['...'] and is still pushed down to the database
 * on the column under the alias.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  MergeableFixture.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RenameColumnQuotedNamePushDownTest {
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
      MergeableFixture.Built built = MergeableFixture.build(
         "derby", physical("k"), physical("amount"),
         expression("s", "field['amount'] * 2", false),
         expression("e", "field['amount'] * 2", true));
      PreAssetQuery before = built.query();
      ColumnRef e0 = column(built, "e");
      assertTrue(before.isAttributeMergeable(e0));
      String sqlBefore = before.getColumn(e0);
      assertNotNull(sqlBefore, "the SQL expression has a SQL column before the rename");
      assertTrue(sqlBefore.contains("amount"), sqlBefore);

      boolean failed = RenameColumnController.renameColumn(
         built.ws, mock(CommandDispatcher.class), built.table, column(built, "amount"),
         "Customer's Total");

      assertFalse(failed, "the rename must succeed");
      assertEquals("Customer's Total", column(built, "amount").getAlias());

      String script = expressionOf(column(built, "s"));
      assertEquals("field[\"Customer's Total\"] * 2", script);
      js.parse(Source.create("js", "function f(field) { return " + script + " }"));

      ColumnRef e = column(built, "e");
      assertEquals("field['Customer's Total'] * 2", expressionOf(e));

      PreAssetQuery after = built.query();
      assertTrue(after.isAttributeMergeable(e), "the SQL expression is pushed down");
      assertEquals(sqlBefore, after.getColumn(e),
                   "the pushed down SQL reads the same database column as before the rename");
   }

   /**
    * A column of a table dragged from a physical table: the composer gives its attribute no
    * entity (WorksheetOpenAssetService), so the name of the column is the bare column name.
    */
   private static ColumnRef physical(String name) {
      ColumnRef column = new ColumnRef(new AttributeRef(null, name));
      column.setDataType(XSchema.INTEGER);
      return column;
   }

   private static ColumnRef expression(String name, String text, boolean sql) {
      ExpressionRef exp = new ExpressionRef();
      exp.setName(name);
      exp.setExpression(text);
      ColumnRef column = new ColumnRef(exp);
      column.setDataType(XSchema.INTEGER);
      column.setSQL(sql);
      return column;
   }

   private static ColumnRef column(MergeableFixture.Built built, String name) {
      ColumnSelection columns = built.table.getColumnSelection(false);

      for(int i = 0; i < columns.getAttributeCount(); i++) {
         ColumnRef column = (ColumnRef) columns.getAttribute(i);

         if(name.equals(column.getAttribute())) {
            return column;
         }
      }

      throw new AssertionError("no column " + name);
   }

   private static String expressionOf(ColumnRef column) {
      return ((ExpressionRef) column.getDataRef()).getExpression();
   }

   private static Context js;
}
