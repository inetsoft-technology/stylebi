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
package inetsoft.web.composer.ws;

import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link JoinKeyResolver#resolveJoinKey}: a join key resolves to the column the table outputs,
 * with the type its rows carry. Bug #78258: on an aggregated table an aggregate alias resolves to
 * the output column (with the aggregate's type), any other key to the source column as before.
 * Bug #78961: on a concatenation the type is the merged type of the subtables.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class JoinKeyResolverTest {
   @Test
   void nullTableOrKeyResolvesToNull() {
      Worksheet ws = new Worksheet();
      BoundTableAssembly t = table(ws, "A", "K", XSchema.STRING);

      assertNull(JoinKeyResolver.resolveJoinKey(null, "K"));
      assertNull(JoinKeyResolver.resolveJoinKey(t, null));
   }

   @Test
   void plainTableResolvesTheColumnByNameOrAlias() {
      Worksheet ws = new Worksheet();
      BoundTableAssembly t = table(ws, "A", "K", XSchema.INTEGER);
      ColumnRef k = (ColumnRef) t.getColumnSelection(false).getAttribute("K");
      ColumnRef aliased = column("S", XSchema.STRING);
      aliased.setAlias("Label");
      t.getColumnSelection(false).addAttribute(aliased);

      assertSame(k, JoinKeyResolver.resolveJoinKey(t, "K"), "the stored column, not a copy");
      assertEquals(XSchema.INTEGER, JoinKeyResolver.resolveJoinKey(t, "K").getDataType());
      assertSame(aliased, JoinKeyResolver.resolveJoinKey(t, "Label"));
      assertNull(JoinKeyResolver.resolveJoinKey(t, "Missing"));
   }

   @Test
   void aggregateAliasResolvesToTheOutputColumnWithItsType() {
      TableAssembly cust = aggregated(new Worksheet());
      DataRef ref = JoinKeyResolver.resolveJoinKey(cust, "N_CUST");

      assertSame(cust.getColumnSelection(true).getAttribute("N_CUST"), ref);
      assertEquals(XSchema.DOUBLE, ref.getDataType());
   }

   @Test
   void groupKeyOnAnAggregatedTableResolvesToTheGroupColumn() {
      TableAssembly cust = aggregated(new Worksheet());
      DataRef ref = JoinKeyResolver.resolveJoinKey(cust, "STATE");

      assertEquals("STATE", ref.getName());
      assertEquals(XSchema.STRING, ref.getDataType());
   }

   @Test
   void sourceNameKeyOnAnAggregatedTableResolvesToTheSourceColumn() {
      TableAssembly cust = aggregated(new Worksheet());
      DataRef ref = JoinKeyResolver.resolveJoinKey(cust, "COMPANY_NAME");

      assertSame(cust.getColumnSelection(false).getAttribute("COMPANY_NAME"), ref);
      assertEquals(XSchema.STRING, ref.getDataType());
   }

   @Test
   void concatenationKeyCarriesTheMergedType() {
      Worksheet ws = new Worksheet();
      ConcatenatedTableAssembly u = concatenation(ws, XSchema.INTEGER, XSchema.DOUBLE);
      ColumnRef stored = (ColumnRef) u.getColumnSelection(false).getAttribute("K");
      assertEquals(XSchema.INTEGER, stored.getDataType(), "the stored type is the first table's");

      DataRef ref = JoinKeyResolver.resolveJoinKey(u, "K");

      assertEquals(XSchema.DOUBLE, ref.getDataType());
      assertNotSame(stored, ref, "the stored column is left alone");
      assertEquals(XSchema.INTEGER, stored.getDataType());
   }

   @Test
   void concatenationOfTheSameTypesKeepsTheStoredColumn() {
      Worksheet ws = new Worksheet();
      ConcatenatedTableAssembly u = concatenation(ws, XSchema.INTEGER, XSchema.INTEGER);
      ColumnRef stored = (ColumnRef) u.getColumnSelection(false).getAttribute("K");

      assertSame(stored, JoinKeyResolver.resolveJoinKey(u, "K"));
   }

   /**
    * CUST(STATE, COMPANY_NAME) grouped by STATE with Count(COMPANY_NAME) AS N_CUST, whose output
    * column is a double.
    */
   private static TableAssembly aggregated(Worksheet ws) {
      BoundTableAssembly cust = new BoundTableAssembly(ws, "CUST");
      ColumnRef state = column("STATE", XSchema.STRING);
      ColumnRef company = column("COMPANY_NAME", XSchema.STRING);
      ColumnSelection priv = new ColumnSelection();
      priv.addAttribute(state);
      priv.addAttribute(company);
      cust.setColumnSelection(priv, false);

      AggregateInfo ainfo = new AggregateInfo();
      ainfo.addGroup(new GroupRef(state));
      ainfo.addAggregate(new AggregateRef(company, AggregateFormula.COUNT_ALL));
      cust.setAggregateInfo(ainfo);
      cust.setAggregate(true);

      ColumnSelection pub = new ColumnSelection();
      pub.addAttribute(column("STATE", XSchema.STRING));
      ColumnRef count = column("COMPANY_NAME", XSchema.DOUBLE);
      count.setAlias("N_CUST");
      pub.addAttribute(count);
      cust.setColumnSelection(pub, true);
      ws.addAssembly(cust);

      assertTrue(cust.isAggregate());
      return cust;
   }

   /**
    * U = A UNION B, where K is {@code typeA} in A and {@code typeB} in B. The stored column of U
    * is the outer column of the first table, with the first table's type.
    */
   private static ConcatenatedTableAssembly concatenation(Worksheet ws, String typeA,
                                                          String typeB)
   {
      BoundTableAssembly a = table(ws, "A", "K", typeA);
      BoundTableAssembly b = table(ws, "B", "K", typeB);
      ws.addAssembly(a);
      ws.addAssembly(b);

      TableAssemblyOperator op = new TableAssemblyOperator(
         "A", null, "B", null, TableAssemblyOperator.UNION);
      ConcatenatedTableAssembly u = new ConcatenatedTableAssembly(
         ws, "U", new TableAssembly[] { a, b }, new TableAssemblyOperator[] { op });
      ColumnSelection selection = new ColumnSelection();
      ColumnRef k = new ColumnRef(
         AssetUtil.getOuterAttribute("A", a.getColumnSelection(true).getAttribute("K")));
      k.setDataType(typeA);
      selection.addAttribute(k);
      u.setColumnSelection(selection, false);
      u.setColumnSelection(selection.clone(), true);
      ws.addAssembly(u);
      return u;
   }

   private static BoundTableAssembly table(Worksheet ws, String name, String col,
                                              String type)
   {
      BoundTableAssembly t = new BoundTableAssembly(ws, name);
      ColumnSelection selection = new ColumnSelection();
      selection.addAttribute(column(col, type));
      t.setColumnSelection(selection, false);
      t.setColumnSelection(selection.clone(), true);
      return t;
   }

   private static ColumnRef column(String name, String type) {
      ColumnRef ref = new ColumnRef(new AttributeRef(null, name));
      ref.setDataType(type);
      return ref;
   }
}
