/*
 * This file is part of StyleBI.
 * Copyright (C) 2026 InetSoft Technology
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
package inetsoft.uql;

import inetsoft.test.*;
import inetsoft.uql.schema.XSchema;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83027 (feedback): a one-of condition of 2^53 (a Double, exactly representable) and
 * 2^53+1 (an exact BigDecimal) must match the rows of both values.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ConditionOneOfLargeMixedTest {
   @Test
   void oneOfMatchesBothNeighbours() {
      Condition cond = oneOf("9007199254740992", "9007199254740993");

      assertTrue(cond.evaluate(new BigDecimal("9007199254740992")));
      assertTrue(cond.evaluate(new BigDecimal("9007199254740993")));
      assertFalse(cond.evaluate(new BigDecimal("9007199254740994")));
      assertTrue(cond.evaluate(9007199254740992L));
      assertTrue(cond.evaluate(9007199254740993L));
   }

   @Test
   void oneOfMatchesBothNeighboursHighFirst() {
      Condition cond = oneOf("9007199254740993", "9007199254740992");

      assertTrue(cond.evaluate(new BigDecimal("9007199254740992")));
      assertTrue(cond.evaluate(new BigDecimal("9007199254740993")));
      assertFalse(cond.evaluate(new BigDecimal("9007199254740994")));
   }

   @Test
   void selectionConditionOfViewerValuesMatchesBothNeighbours() {
      // a double column: the viewer sends the 2^53 item as its double text
      inetsoft.uql.erm.AttributeRef attr = new inetsoft.uql.erm.AttributeRef(null, "BIG");
      inetsoft.uql.asset.ColumnRef ref = new inetsoft.uql.asset.ColumnRef(attr);
      ref.setDataType(XSchema.DOUBLE);

      java.util.List<Object> vals = new java.util.ArrayList<>();
      vals.add(inetsoft.util.Tool.getData(XSchema.DOUBLE, "9.007199254740992E15", true));
      vals.add(new BigDecimal("9007199254740993"));
      inetsoft.uql.ConditionList built =
         inetsoft.uql.viewsheet.internal.VSUtil.createSelectionConditionList(ref, vals);
      java.util.List<inetsoft.uql.ConditionList> lists = new java.util.ArrayList<>();
      lists.add(built);
      inetsoft.uql.ConditionList merged =
         inetsoft.uql.viewsheet.internal.VSUtil.mergeConditionList(lists,
            inetsoft.uql.JunctionOperator.AND);

      inetsoft.uql.ConditionList viaXml = new inetsoft.uql.ConditionList();

      try {
         java.io.StringWriter sw = new java.io.StringWriter();
         java.io.PrintWriter pw = new java.io.PrintWriter(sw);
         built.writeXML(pw);
         pw.flush();
         org.w3c.dom.Element root = inetsoft.util.Tool.parseXML(
            new java.io.StringReader(sw.toString())).getDocumentElement();
         viaXml.parseXML(root);
      }
      catch(Exception ex) {
         throw new RuntimeException(ex);
      }

      for(inetsoft.uql.ConditionList list : new inetsoft.uql.ConditionList[] {
         built, built.clone(), merged, merged.clone(), viaXml })
      {
         Condition cond = (Condition) list.getConditionItem(0).getXCondition();
         assertTrue(cond.evaluate(new BigDecimal("9007199254740992")), cond.toString());
         assertTrue(cond.evaluate(new BigDecimal("9007199254740993")), cond.toString());
         assertFalse(cond.evaluate(new BigDecimal("9007199254740994")));

         inetsoft.report.filter.ConditionGroup group =
            new inetsoft.report.filter.ConditionGroup(0, list);
         assertTrue(group.evaluate(new Object[] { new BigDecimal("9007199254740992") }));
         assertTrue(group.evaluate(new Object[] { new BigDecimal("9007199254740993") }));
         assertFalse(group.evaluate(new Object[] { new BigDecimal("9007199254740994") }));

         // the filter of a selection over a table of BigDecimal values
         inetsoft.report.lens.DefaultTableLens lens = new inetsoft.report.lens.DefaultTableLens(
            new Object[][] { { "BIG" }, { new BigDecimal("9007199254740992") },
                             { new BigDecimal("9007199254740993") },
                             { new BigDecimal("9007199254740994") } });
         inetsoft.report.filter.ConditionFilter filter = new inetsoft.report.filter.ConditionFilter(
            lens, new inetsoft.report.filter.ConditionGroup(list, java.util.Map.of("BIG", 0)));
         int count = 0;

         for(int r = 1; filter.moreRows(r); r++) {
            count++;
         }

         assertEquals(2, count);
      }
   }

   private static Condition oneOf(String... values) {
      Condition cond = new Condition(XSchema.DOUBLE);
      cond.setOperation(XCondition.ONE_OF);

      for(String value : values) {
         cond.addValue(value);
      }

      return cond;
   }
}
