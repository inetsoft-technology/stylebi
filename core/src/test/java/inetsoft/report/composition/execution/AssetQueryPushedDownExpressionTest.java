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
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.PluginsTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.test.SwapperTestConfiguration;
import inetsoft.uql.VariableTable;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.asset.AggregateInfo;
import inetsoft.uql.asset.AggregateRef;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.GroupRef;
import inetsoft.uql.erm.ExpressionRef;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static inetsoft.report.composition.execution.MergeableFixture.column;
import static inetsoft.report.composition.execution.MergeableFixture.integer;
import static org.junit.jupiter.api.Assertions.*;

/**
 * After a group by with an aggregate was pushed down to the database, a visible SQL expression
 * column that the aggregate only consumed (the secondary column of a covariance, correlation or
 * weighted average) is not in the result and must not be re-evaluated in memory as a script
 * (Bug #83365).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class, PluginsTestConfiguration.class,
                                  MergeableFixture.Config.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class AssetQueryPushedDownExpressionTest {
   private static final String CASE_SQL =
      "CASE WHEN field['k'] % 2 = 0 THEN field['v'] END";

   private static ColumnRef expression(String name, String sql, boolean isSql) {
      ExpressionRef exp = new ExpressionRef();
      exp.setName(name);
      exp.setExpression(sql);
      ColumnRef column = new ColumnRef(exp);
      column.setDataType(XSchema.DOUBLE);
      column.setSQL(isSql);
      return column;
   }

   /** The aggregated result the database returns: the group and the aliased aggregate. */
   private static TableLens base(String... headers) {
      DefaultTableLens lens = new DefaultTableLens(2, headers.length);

      for(int i = 0; i < headers.length; i++) {
         lens.setObject(0, i, headers[i]);
         lens.setObject(1, i, 1.0);
      }

      return lens;
   }

   private static MergeableFixture.Built build(ColumnRef e) throws Exception {
      return MergeableFixture.build("postgresql", integer("k"), column("p", XSchema.DOUBLE),
                                    integer("v"), e);
   }

   private static AssetQuery query(MergeableFixture.Built built, AggregateRef aggregate,
                                   boolean merge) throws Exception
   {
      AggregateInfo info = new AggregateInfo();
      info.addGroup(new GroupRef(integer("k")));
      info.addAggregate(aggregate);
      built.table.setAggregateInfo(info);
      AssetQuery query = built.queryOf(built.table);

      if(merge) {
         query.merge(new VariableTable());
      }

      return query;
   }

   @ParameterizedTest
   @ValueSource(strings = { "covariance", "correlation", "weighted average" })
   void sqlExpressionAsSecondaryColumnIsNotEvaluatedAsScript(String formula)
      throws Exception
   {
      AggregateFormula f = switch(formula) {
         case "covariance" -> AggregateFormula.COVARIANCE;
         case "correlation" -> AggregateFormula.CORRELATION;
         default -> AggregateFormula.WEIGHTED_AVG;
      };
      ColumnRef e = expression("E", CASE_SQL, true);
      MergeableFixture.Built built = build(e);
      AssetQuery query = query(built, new AggregateRef(column("p", XSchema.DOUBLE), e, f), true);
      TableLens base = base("k", "p");

      assertSame(base, query.getFormulaTableLens(base, new VariableTable()));
   }

   @Test
   void validScriptSqlExpressionDoesNotAppendNullColumn() throws Exception {
      ColumnRef e = expression("E", "field['v'] * 1", true);
      MergeableFixture.Built built = build(e);
      AssetQuery query = query(built, new AggregateRef(column("p", XSchema.DOUBLE), e,
                                                       AggregateFormula.COVARIANCE), true);
      TableLens base = base("k", "p");
      TableLens result = query.getFormulaTableLens(base, new VariableTable());

      assertSame(base, result);
      assertEquals(2, result.getColCount());
   }

   @Test
   void sqlExpressionAsPrimaryColumnIsFoundInBase() throws Exception {
      ColumnRef e = expression("E", CASE_SQL, true);
      MergeableFixture.Built built = build(e);
      AssetQuery query = query(built, new AggregateRef(e, AggregateFormula.VARIANCE), true);
      TableLens base = base("k", "E");

      assertSame(base, query.getFormulaTableLens(base, new VariableTable()));
   }

   @Test
   void scriptExpressionColumnIsStillEvaluated() throws Exception {
      ColumnRef e = expression("E", "field['v'] * 1", false);
      MergeableFixture.Built built = build(e);
      AssetQuery query = query(built, new AggregateRef(column("p", XSchema.DOUBLE), e,
                                                       AggregateFormula.COVARIANCE), true);
      TableLens base = base("k", "p");

      assertNotSame(base, query.getFormulaTableLens(base, new VariableTable()));
   }

   @Test
   void notMergedPathStillEvaluatesExpression() throws Exception {
      ColumnRef e = expression("E", "field['v'] * 1", true);
      MergeableFixture.Built built = build(e);
      AssetQuery query = query(built, new AggregateRef(column("p", XSchema.DOUBLE), e,
                                                       AggregateFormula.COVARIANCE), false);
      TableLens base = base("k", "p");

      assertNotSame(base, query.getFormulaTableLens(base, new VariableTable()));
   }
}
