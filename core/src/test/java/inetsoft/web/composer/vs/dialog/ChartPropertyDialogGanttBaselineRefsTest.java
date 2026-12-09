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
package inetsoft.web.composer.vs.dialog;

import inetsoft.report.internal.binding.BaseField;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.graph.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The Gantt's fields offered as tooltip fields in the properties dialog include the Baseline
 * Start and End, after the Progress.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartPropertyDialogGanttBaselineRefsTest {
   @Test
   void testBaselineFieldsFollowProgress() throws Exception {
      GanttVSChartInfo gantt = new GanttVSChartInfo();
      VSChartAggregateRef start = agg("Start");
      VSChartAggregateRef end = agg("End");
      VSChartAggregateRef progress = agg("Progress");
      VSChartAggregateRef blStart = agg("BaselineStart");
      VSChartAggregateRef blEnd = agg("BaselineEnd");
      gantt.setRTStartField(start);
      gantt.setRTEndField(end);
      gantt.setRTProgressField(progress);
      gantt.setRTBaselineStartField(blStart);
      gantt.setRTBaselineEndField(blEnd);

      Method method = ChartPropertyDialogService.class
         .getDeclaredMethod("fixSpecialRefs", ChartInfo.class, List.class);
      method.setAccessible(true);
      @SuppressWarnings("unchecked")
      List<ChartRef> refs = (List<ChartRef>) method.invoke(null, gantt, new ArrayList<ChartRef>());

      // Start, End, Milestone (unbound), Progress, Baseline Start, Baseline End
      assertEquals(java.util.Arrays.asList(start, end, null, progress, blStart, blEnd), refs);
   }

   private static VSChartAggregateRef agg(String name) {
      VSChartAggregateRef agg = new VSChartAggregateRef();
      agg.setDataRef(new BaseField(name));
      return agg;
   }
}
