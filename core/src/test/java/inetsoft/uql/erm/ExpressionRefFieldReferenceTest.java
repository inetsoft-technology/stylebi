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
package inetsoft.uql.erm;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.viewsheet.CalculateRef;
import inetsoft.uql.viewsheet.internal.VSUtil;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #85772: an empty field[''] reference in a calculated field script was reported as an
 * element by the attribute enumeration but returned as null, which threw a
 * NullPointerException and hid every later reference.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ExpressionRefFieldReferenceTest {
   @ParameterizedTest
   @ValueSource(strings = {
      "field['']", "field[\"\"]", "field[``]", "field[''] + 1", "field['", "field['a",
      "field['abc", "field['abc\"]", "field['  ']", "field['Sum()']", "// field['\n1"
   })
   void emptyOrUnterminatedReferenceIsNotAnElement(String script) {
      ExpressionRef ref = expression(script, true);
      assertEquals(List.of(), names(ref.getAttributes()));

      // the detail form doesn't parse formulas, so Sum() is a literal column name there
      if(!script.contains("Sum()")) {
         assertEquals(List.of(), names(ref.getCalcAttributes()));
      }
   }

   @Test
   void referencesAroundAnEmptyOneAreKept() {
      for(String script : new String[] {
         "field[''] + field['abc']", "field['abc'] + field['']",
         "field[''] + field[``] + field['abc'] + field[\"\"]", "field['a + field[\"abc\"]" })
      {
         ExpressionRef ref = expression(script, false);
         assertEquals(List.of("abc"), names(ref.getAttributes()), script);
         assertEquals(List.of("abc"), names(ref.getCalcAttributes()), script);
      }
   }

   @Test
   void formulaWithEmptySecondColumnDoesNotThrow() {
      ExpressionRef ref = expression("field[''] + field['Sum(a,)'] + field['b']", true);
      assertEquals(List.of("a", "b"), names(ref.getAttributes()));
   }

   @Test
   void validReferencesAreUnchanged() {
      assertEquals(List.of("price", "quantity", "a", "b"),
         names(expression("field['orders.price'] * field[\"quantity\"] + field['Correlation(a, b)']",
                          true).getAttributes()));
   }

   @Test
   void exhaustedEnumerationReturnsNull() {
      Enumeration<?> attrs = expression("field['a'] + field['']", false).getAttributes();
      assertNotNull(attrs.nextElement());
      assertFalse(attrs.hasMoreElements());
      assertNull(attrs.nextElement());
   }

   @ParameterizedTest
   @ValueSource(booleans = { true, false })
   void addCalcBaseRefsSkipsEmptyReference(boolean baseOnDetail) {
      CalculateRef calc = new CalculateRef(baseOnDetail);
      ExpressionRef eref = expression("field[''] + field['price']", !baseOnDetail);
      eref.setName("calc");
      calc.setDataRef(eref);
      ColumnSelection selection = new ColumnSelection();
      ColumnSelection base = new ColumnSelection();
      base.addAttribute(new ColumnRef(new AttributeRef("price")));

      assertTrue(VSUtil.addCalcBaseRefs(selection, base, List.of(calc)));
      assertEquals(1, selection.getAttributeCount());
      assertEquals("price", selection.getAttribute(0).getName());
   }

   private static ExpressionRef expression(String script, boolean onAggregate) {
      ExpressionRef ref = new ExpressionRef();
      ref.setExpression(script);
      ref.setOnAggregate(onAggregate);
      return ref;
   }

   private static List<String> names(Enumeration<?> attrs) {
      List<String> names = new ArrayList<>();

      while(attrs.hasMoreElements()) {
         names.add(((AttributeRef) attrs.nextElement()).getAttribute());
      }

      return names;
   }
}
