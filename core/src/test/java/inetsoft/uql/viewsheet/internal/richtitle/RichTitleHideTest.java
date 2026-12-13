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

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;

/**
 * When a run hides: a series run follows its series' presence, an info symbol its tooltip.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleHideTest {
   @Test
   void aSeriesRunHidesOnlyWhenAbsent() {
      TextRun run = seriesText();
      assertNull(run.getDriverValue(), "premise: the value is null");

      run.setSeriesPresent(false);
      assertTrue(run.isHidden());

      run.setSeriesPresent(true);
      assertFalse(run.isHidden(), "a present series shows even with a null value");

      run.setSeriesPresent(null);
      assertFalse(run.isHidden(), "an unknown presence shows");

      run.setHideWhenEmpty(false);
      run.setSeriesPresent(false);
      assertFalse(run.isHidden(), "only a run that hides when empty hides");
   }

   @Test
   void aSeriesRunWithADriverAlsoHidesOnAnEmptyDriver() {
      TextRun run = seriesText();
      run.setDriver("=null");
      run.setSeriesPresent(true);

      run.getDriver().setRValue(null);
      assertTrue(run.isHidden());

      run.getDriver().setRValue(3);
      assertFalse(run.isHidden());
   }

   @Test
   void aSeriesDotWithNoDriverShowsWhilePresent() {
      SymbolRun dot = new SymbolRun("r1", SymbolShape.DOT);
      dot.setForeground(RunColor.series(SeriesKey.value("Region", "West")));
      dot.setHideWhenEmpty(true);

      dot.setSeriesPresent(true);
      assertFalse(dot.isHidden());

      dot.setSeriesPresent(false);
      assertTrue(dot.isHidden());
   }

   @Test
   void aRunWithoutASeriesKeepsTodaysRule() {
      SymbolRun symbol = new SymbolRun("r1", SymbolShape.DOT);
      symbol.setHideWhenEmpty(true);
      symbol.setSeriesPresent(true);
      assertTrue(symbol.isHidden(), "a flagged symbol with no driver hides");

      TextRun text = new TextRun("r2", "=null");
      text.setHideWhenEmpty(true);
      text.setSeriesPresent(true);
      text.getValue().setRValue(null);
      assertTrue(text.isHidden(), "a text run with a null value hides");
   }

   @Test
   void anInfoSymbolHidesOnABlankTooltip() {
      SymbolRun info = new SymbolRun("r1", SymbolShape.INFO);
      assertTrue(info.isHidden(), "no tooltip");

      info.setTooltipValue("=x");
      info.getTooltip().setRValue("");
      assertTrue(info.isHidden(), "an empty tooltip");

      info.getTooltip().setRValue("  ");
      assertTrue(info.isHidden(), "a blank tooltip");

      info.setTooltipValue("x");
      assertFalse(info.isHidden());

      info.setHideWhenEmpty(true);
      assertFalse(info.isHidden(), "hide when empty is ignored");
   }

   @Test
   void resetClearsPresence() {
      TextRun run = seriesText();
      run.setSeriesPresent(false);

      TitleRun copy = run.clone();
      assertEquals(Boolean.FALSE, copy.getSeriesPresent(), "a clone keeps the presence");
      assertEquals(run, copy);
      assertEquals(xml(run), xml(copy));

      run.resetRuntimeValues();
      assertNull(run.getSeriesPresent());
      assertEquals(run, copy, "presence is not part of equals");
      assertEquals(xml(run), xml(copy), "presence is not written");
   }

   // a text run with a null value, following the West series, hidden when empty
   private static TextRun seriesText() {
      TextRun run = new TextRun("r1", "=null");
      run.setForeground(RunColor.series(SeriesKey.value("Region", "West")));
      run.setHideWhenEmpty(true);
      return run;
   }

   private static String xml(TitleRun run) {
      StringWriter out = new StringWriter();

      try(PrintWriter writer = new PrintWriter(out)) {
         run.writeXML(writer);
      }

      return out.toString();
   }
}
