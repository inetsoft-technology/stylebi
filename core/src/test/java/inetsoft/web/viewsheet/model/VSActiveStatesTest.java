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
package inetsoft.web.viewsheet.model;

import inetsoft.test.*;
import inetsoft.uql.asset.DateRangeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.graph.DefaultVSChartInfo;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSActiveStatesTest {
   @Test
   void drillTooltipHtmlBecomesFieldValueLines() {
      String html = "<p><b><u>Drill Filter</u></b></p><p><p><b>SUBCATEGORY_NAME</b>: Storage</p><p>" +
         "<i>Select a dimension and click 'Drill Up Filter' to drill up.</i></p>";
      assertEquals("SUBCATEGORY_NAME: Storage", VSActiveStates.plainDrillText(html));
   }

   private static VSChartInfo chartAtLevel(int level) {
      VSChartDimensionRef dim = new VSChartDimensionRef();
      dim.setGroupColumnValue("ORDER_DATE");
      dim.setDataType(XSchema.DATE);
      dim.setDateLevel(level);
      VSChartInfo info = new DefaultVSChartInfo();
      info.addXField(dim);
      return info;
   }

   @Test
   void aChartDrilledUpToAnotherDateLevelHasALevelState() {
      String level = VSActiveStates.levelText(
         chartAtLevel(DateRangeRef.MONTH_INTERVAL), chartAtLevel(DateRangeRef.QUARTER_INTERVAL));
      assertNotNull(level);
      assertTrue(level.contains("ORDER_DATE"), level);
   }

   @Test
   void aChartAtItsOriginalLevelHasNoLevelState() {
      assertNull(VSActiveStates.levelText(
         chartAtLevel(DateRangeRef.MONTH_INTERVAL), chartAtLevel(DateRangeRef.MONTH_INTERVAL)));
   }

   @Test
   void aLevelChangeJoinsTheDrillFilterOfTheSameComponent() {
      java.util.List<ActiveStateModel> states = new java.util.ArrayList<>();
      states.add(new ActiveStateModel("drill", "Month: 2023 Dec", "dashboard", null, true));
      ActiveStateModel merged = VSActiveStates.levelState(states, "Day(ORDER_DATE)", false);
      assertEquals("drill", merged.getKind());
      assertTrue(merged.getText().startsWith("Month: 2023 Dec"));
      assertTrue(merged.getText().endsWith("Day(ORDER_DATE)"));
      assertTrue(merged.isOwn());
      assertTrue(states.isEmpty(), "the plain drill state is replaced, not duplicated");
   }

   @Test
   void aLevelChangeAloneIsItsOwnState() {
      ActiveStateModel state = VSActiveStates.levelState(
         new java.util.ArrayList<>(), "Quarter(ORDER_DATE)", true);
      assertEquals("level", state.getKind());
      assertTrue(state.isOwn());
   }

   @Test
   void unknownBindingsGiveNoLevelState() {
      assertNull(VSActiveStates.levelText(null, chartAtLevel(DateRangeRef.MONTH_INTERVAL)));
      assertNull(VSActiveStates.levelText("x", "y"));
   }

   @Test
   void severalFieldsAreJoined() {
      String html = "<p><b><u>Drill Filter</u></b></p><p><b>A</b>: x</p><p><b>B</b>: y &amp; z</p>";
      assertEquals("A: x; B: y & z", VSActiveStates.plainDrillText(html));
   }
}
