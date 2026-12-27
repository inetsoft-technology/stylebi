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
package inetsoft.web.vswizard.handler;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.CalendarVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.CalendarVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A calendar the wizard creates gets the Date field defaults on a modern dashboard and stays
 * the Classic calendar on a legacy one (Bug #85437, criterion A1).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSWizardBindingHandlerDateFieldTest {
   @Test
   void a1WizardCalendarOnModernDashboardIsDateRangeField() {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      CalendarVSAssembly assembly = new CalendarVSAssembly(vs, "Calendar1");
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) assembly.getInfo();

      VSWizardBindingHandler.applyWizardCalendarDefaults(info);

      assertTrue(info.isDateField());
      assertEquals(CalendarVSAssemblyInfo.DOUBLE_CALENDAR_MODE, info.getViewModeValue());
      assertTrue(info.getDaySelectionValue());
      assertEquals(300, info.getPixelSize().width);
      assertTrue(info.getPixelSize().height <= 30);
   }

   @Test
   void a1WizardCalendarOnLegacyDashboardStaysClassic() {
      Viewsheet vs = new Viewsheet();
      vs.getVSAssemblyInfo().setVizMark(null);
      CalendarVSAssembly assembly = new CalendarVSAssembly(vs, "Calendar1");
      CalendarVSAssemblyInfo info = (CalendarVSAssemblyInfo) assembly.getInfo();

      VSWizardBindingHandler.applyWizardCalendarDefaults(info);

      assertFalse(info.isDateField());
   }
}
