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
package inetsoft.report.script.viewsheet;

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.uql.asset.ConfirmException;
import inetsoft.uql.util.TableLoadException;
import inetsoft.util.*;
import inetsoft.util.script.ScriptException;
import inetsoft.util.stall.LockStallException;
import inetsoft.util.swap.SwapFileReadException;
import org.junit.jupiter.api.*;

import java.io.File;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * A title expression that fails leaves the chart without its plot, so the functions don't fail.
 */
@Tag("core")
class ChartDateComparisonScriptableTest {
   @Test
   void aFailureIsNothingToCompare() {
      ChartDateComparisonScriptable comparison = failing(new IllegalStateException("broken"));

      assertNull(comparison.label());
      assertNull(comparison.change("Sum(Sales)"));
      assertNull(comparison.percentChange(null));
   }

   @Test
   void aStopAndUnavailableDataPassThrough() {
      ScriptException stop = new ScriptException("stopped");
      stop.setStopped(true);

      for(RuntimeException ex : new RuntimeException[] {
         mock(LockRestoreException.class), new CancelledException(), stop,
         new TableLoadException("fetch failed", new RuntimeException()),
         new LockStallException("site", "thread", 1000, null),
         new SwapFileReadException(new File("lost.swap"), new IOException()) })
      {
         ChartDateComparisonScriptable comparison = failing(ex);

         assertSame(ex, assertThrows(RuntimeException.class, comparison::label));
         assertSame(ex, assertThrows(RuntimeException.class, () -> comparison.change("a")));
         assertSame(ex, assertThrows(RuntimeException.class, () -> comparison.percentChange("a")));
      }
   }

   // the engine would make a script error of it, which costs the chart its plot
   @Test
   void aQuestionToTheUserIsLeftToTheChartsOwnQuery() {
      assertNull(failing(new ConfirmException("confirm")).change("a"));
   }

   private static ChartDateComparisonScriptable failing(RuntimeException ex) {
      ChartVSAScriptable chart = mock(ChartVSAScriptable.class);
      chart.box = mock(ViewsheetSandbox.class);
      when(chart.getAssembly()).thenReturn("Chart1");
      when(chart.getVSAssemblyInfo()).thenThrow(ex);
      when(chart.box.getDateComparisonPeriods(anyString())).thenThrow(ex);
      return new ChartDateComparisonScriptable(chart);
   }
}
