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
package inetsoft.uql.viewsheet.internal.richtitle;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleProgressRatioTest {
   @Test
   void ratioAndFractionAcrossTheRange() {
      // value, target, ratio, fraction
      double[][] rows = {
         { 0, 100, 0, 0 }, { 36, 100, 0.36, 0.36 }, { 50, 100, 0.5, 0.5 },
         { 72, 100, 0.72, 0.72 }, { 100, 100, 1, 1 }, { 104, 100, 1.04, 1 },
         { 118, 100, 1.18, 1 }, { 120, 100, 1.2, 1 }, { -20, 100, -0.2, 0 },
         { 2304000, 3200000, 0.72, 0.72 }, { 99.6, 100, 0.996, 0.996 },
         { 0.4, 100, 0.004, 0.004 }, { 12345, 1, 12345, 1 } };

      for(double[] row : rows) {
         ProgressRun bar = bar(row[0], row[1]);
         String name = row[0] + " / " + row[1];
         assertNotNull(bar.ratio(), name);
         assertEquals(row[2], bar.ratio(), 1e-12, name);
         assertEquals(row[3], bar.fraction(), 1e-12, name);
      }
   }

   @Test
   void theDivisionMatchesTheLiteral() {
      assertEquals(Double.valueOf(0.72), bar(72, 100).ratio());
      assertEquals(Double.valueOf(0.72), bar(2304000, 3200000).ratio());
      assertEquals(Double.valueOf(1.0), bar(100, 100).ratio());
   }

   @Test
   void valueFormsReadTheSame() {
      // literal design values, read as text
      assertEquals(0.72, new ProgressRun("r1", "72", "100").ratio(), 1e-12);
      assertEquals(0.72, new ProgressRun("r1", " 72 ", "\t100\n").ratio(), 1e-12);
      assertEquals(0.72, new ProgressRun("r1", "7.2e1", "1e2").ratio(), 1e-12);

      // runtime values as a variable or an expression leaves them
      Object[] values = { 72, 72L, 72.0, 72f, new BigDecimal("72"), "72", " 72" };

      for(Object value : values) {
         ProgressRun bar = new ProgressRun("r1", "$(v)", "=Target.value");
         bar.getValue().setRValue(value);
         bar.getTarget().setRValue(100);
         assertEquals(0.72, bar.ratio(), 1e-6, value.getClass().getSimpleName());
      }
   }

   @Test
   void unexecutedVariablesAndExpressionsAreMissing() {
      assertNull(new ProgressRun("r1", "$(v)", "100").ratio());
      assertNull(new ProgressRun("r1", "72", "$(t)").ratio());
      assertNull(new ProgressRun("r1", "=Sales.value", "100").ratio());
      assertNull(new ProgressRun("r1", "72", "=Target.value").ratio());
   }

   @Test
   void aValueThatIsNotAFiniteNumberIsMissing() {
      Object[] values = {
         null, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Float.NaN,
         "abc", "", "   ", "72%", "$3.2M", "1,234", "0,72", "N/A", "NaN", "Infinity",
         "-Infinity", new Date(0), Boolean.TRUE, new Object[] { 72 }, new Object[] { 72, 80 },
         new Object[0] };

      for(Object value : values) {
         ProgressRun bar = new ProgressRun("r1", "$(v)", "100");
         bar.getValue().setRValue(value);
         String name = String.valueOf(value);
         assertNull(bar.ratio(), name);
         assertEquals(0, bar.fraction(), name);
         assertNull(bar.getDriverValue(), name);
         assertTrue(TitleRun.isEmptyValue(bar.getDriverValue()), name);
      }
   }

   @Test
   void aTargetThatIsMissingZeroOrNegativeIsMissing() {
      Object[] targets = {
         null, 0, 0.0, -0.0, -5, -0.001, Double.NaN, Double.POSITIVE_INFINITY,
         Double.NEGATIVE_INFINITY, "abc", "", "0", "-5", new Object[] { 100 } };

      for(Object target : targets) {
         ProgressRun bar = new ProgressRun("r1", "72", "$(t)");
         bar.getTarget().setRValue(target);
         String name = String.valueOf(target);
         assertNull(bar.ratio(), name);
         assertEquals(0, bar.fraction(), name);
         assertNull(bar.getDriverValue(), name);
      }

      assertNull(bar(0, 0).ratio(), "a zero target wins over a zero value");
   }

   @Test
   void aRatioThatOverflowsIsMissing() {
      assertNull(bar(1e308, 1e-300).ratio());
      assertNull(bar(Double.MAX_VALUE, 0.5).ratio());
      assertNull(bar(1e307, 0.5).ratio(), "ratio 2e307 is finite but its percent is not");
      assertNull(bar(1e306, 0.5).ratio(), "ratio 2e306, percent 2e308 overflows");
      assertEquals(2e305, bar(1e305, 0.5).ratio(), 1e291);
      assertEquals(Double.valueOf(0.0), bar(4.9e-324, 100).ratio());
      assertEquals(Long.MAX_VALUE / 100.0, bar(Long.MAX_VALUE, 100).ratio(), 1e5);
   }

   @Test
   void numberReadsNumbersAndTrimmedText() {
      assertEquals(72.0, ProgressRun.number(72));
      assertEquals(72.5, ProgressRun.number(" 72.5 "));
      assertEquals(-3.0, ProgressRun.number("-3"));
      assertNull(ProgressRun.number(null));
      assertNull(ProgressRun.number("72%"));
      assertNull(ProgressRun.number(Double.NaN));
      assertNull(ProgressRun.number(Double.POSITIVE_INFINITY));
      assertNull(ProgressRun.number("Infinity"));
      assertNull(ProgressRun.number(new BigDecimal("1e400")));
      assertNull(ProgressRun.number(new Date(0)));
      assertNull(ProgressRun.number(new Object[] { 1 }));
   }

   @Test
   void theDriverDefaultsToTheRealRatio() {
      assertEquals(0.72, (Double) bar(72, 100).getDriverValue(), 1e-12);
      assertEquals(1.2, (Double) bar(120, 100).getDriverValue(), 1e-12, "not clamped");
      assertEquals(-0.2, (Double) bar(-20, 100).getDriverValue(), 1e-12);
      assertEquals(Double.valueOf(0.0), bar(0, 100).getDriverValue());
      assertNull(bar(72, 0).getDriverValue());
   }

   @Test
   void aCustomDriverWins() {
      ProgressRun bar = bar(72, 100);
      bar.setDriver("$(pace)");
      bar.getDriver().setRValue(23);
      assertEquals(23, bar.getDriverValue());

      ProgressRun missing = bar(72, 0);
      missing.setDriver("$(pace)");
      missing.getDriver().setRValue(35);
      assertEquals(35, missing.getDriverValue(), "read even when the ratio is missing");
      assertNull(missing.ratio());
   }

   @Test
   void hideWhenMissingFollowsTheRatio() {
      ProgressRun missing = bar(72, 0);
      assertFalse(missing.isHidden(), "hide is off");
      missing.setHideWhenEmpty(true);
      assertTrue(missing.isHidden());

      ProgressRun present = bar(72, 100);
      present.setHideWhenEmpty(true);
      assertFalse(present.isHidden());

      ProgressRun zero = bar(0, 100);
      zero.setHideWhenEmpty(true);
      assertFalse(zero.isHidden(), "0% is a value, not missing");

      // a custom driver neither shows a missing bar nor hides a present one
      ProgressRun driven = bar(72, 0);
      driven.setHideWhenEmpty(true);
      driven.setDriver("$(pace)");
      driven.getDriver().setRValue(35);
      assertTrue(driven.isHidden());

      ProgressRun emptyDriver = bar(72, 100);
      emptyDriver.setHideWhenEmpty(true);
      emptyDriver.setDriver("$(pace)");
      assertTrue(TitleRun.isEmptyValue(emptyDriver.getDriverValue()));
      assertFalse(emptyDriver.isHidden());
   }

   @Test
   void dynamicValuesAreValueTargetThenDriver() {
      ProgressRun bar = new ProgressRun("r1", "$(v)", "$(t)");
      List<?> values = bar.getDynamicValues();
      assertEquals(2, values.size());
      assertSame(bar.getValue(), values.get(0));
      assertSame(bar.getTarget(), values.get(1));

      bar.setDriver("=x");
      values = bar.getDynamicValues();
      assertEquals(3, values.size());
      assertSame(bar.getDriver(), values.get(2));
   }

   @Test
   void resetClearsTheRuntimeValues() {
      ProgressRun bar = new ProgressRun("r1", "$(v)", "$(t)");
      bar.setDriver("$(d)");
      bar.getValue().setRValue(72);
      bar.getTarget().setRValue(100);
      bar.getDriver().setRValue(1);
      bar.setMatchName("Good");
      bar.resetRuntimeValues();
      assertNull(bar.ratio());
      assertNull(bar.getDriverValue());
      assertNull(bar.getMatchName());

      ProgressRun literal = new ProgressRun("r1", "72", "100");
      literal.resetRuntimeValues();
      assertEquals(0.72, literal.ratio(), 1e-12, "literal values read again after a reset");
   }

   @Test
   void defaultFillIsTheModernBlue() {
      assertEquals(new Color(0x0490FF), ProgressRun.DEFAULT_FILL_LIGHT);
      assertEquals(new Color(0x4FA5FF), ProgressRun.DEFAULT_FILL_DARK);
      assertEquals(ProgressRun.DEFAULT_FILL_LIGHT, ProgressRun.defaultFill(false));
      assertEquals(ProgressRun.DEFAULT_FILL_DARK, ProgressRun.defaultFill(true));
   }

   private static ProgressRun bar(double value, double target) {
      ProgressRun bar = new ProgressRun("r1", "$(v)", "$(t)");
      bar.getValue().setRValue(value);
      bar.getTarget().setRValue(target);
      return bar;
   }
}
