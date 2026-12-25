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
package inetsoft.web.wiz.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.PhysicalBoundTableAssembly;
import inetsoft.uql.asset.Worksheet;
import inetsoft.web.wiz.model.VisualizationConfig;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bug #83862: /viewsheet/create always bound the worksheet's primary (last-built) table, so an
 * explicit-planner chart-type change moved a chart bound to an older table onto other data. The
 * request may now name the table in config.data.table.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizVsServiceSourceTableTest {
   private static Worksheet worksheetWithPrimaryB() {
      Worksheet worksheet = new Worksheet();
      worksheet.addAssembly(new PhysicalBoundTableAssembly(worksheet, "A"));
      worksheet.addAssembly(new PhysicalBoundTableAssembly(worksheet, "B"));
      worksheet.setPrimaryAssembly("B");
      return worksheet;
   }

   @Test
   void namedTableIsHonoredOverThePrimary() {
      assertEquals("A", WizVsService.resolveSourceTableName(worksheetWithPrimaryB(), "A"));
   }

   @Test
   void absentTableKeepsThePrimary() {
      assertEquals("B", WizVsService.resolveSourceTableName(worksheetWithPrimaryB(), null));
      assertEquals("B", WizVsService.resolveSourceTableName(worksheetWithPrimaryB(), ""));
   }

   @Test
   void unknownTableFailsLoudInsteadOfFallingBackToThePrimary() {
      IllegalArgumentException e = assertThrows(
         IllegalArgumentException.class,
         () -> WizVsService.resolveSourceTableName(worksheetWithPrimaryB(), "GONE"));
      assertTrue(e.getMessage().contains("config.data.table"), e.getMessage());
      assertTrue(e.getMessage().contains("GONE"), e.getMessage());
   }

   @Test
   void configDataTableIsReadFromTheRequestBody() throws Exception {
      ObjectMapper mapper = new ObjectMapper();
      VisualizationConfig.DataSource named = mapper.readValue(
         "{\"source\":\"ws\",\"table\":\"A\"}", VisualizationConfig.DataSource.class);
      assertEquals("A", named.getTable());
      assertNull(mapper.readValue("{\"source\":\"ws\"}", VisualizationConfig.DataSource.class).getTable());
   }
}
