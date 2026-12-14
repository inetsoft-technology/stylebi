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
package inetsoft.report.composition;

import inetsoft.test.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #82612: a programmatic write and an export of the same runtime viewsheet never overlap; whichever
 * comes second is refused.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RuntimeViewsheetExportWriteTest {
   @Test
   void writeIsRefusedWhileExporting() {
      RuntimeViewsheet rvs = new RuntimeViewsheet();
      assertTrue(rvs.beginExport());
      assertTrue(rvs.isExporting());
      assertTrue(rvs.rejectWriteDuringExport());

      rvs.endExport();
      assertFalse(rvs.isExporting());
      assertFalse(rvs.rejectWriteDuringExport());
      rvs.endWrite();
   }

   @Test
   void exportIsRefusedWhileAWriteIsInFlight() {
      RuntimeViewsheet rvs = new RuntimeViewsheet();
      assertFalse(rvs.rejectWriteDuringExport());
      assertFalse(rvs.beginExport());
      assertFalse(rvs.isExporting(), "a refused claim must not leave the export flag set");

      rvs.endWrite();
      assertTrue(rvs.beginExport());
      rvs.endExport();
   }

   @Test
   void aRefusedWriteDoesNotBlockTheNextExport() {
      RuntimeViewsheet rvs = new RuntimeViewsheet();
      assertTrue(rvs.beginExport());
      assertTrue(rvs.rejectWriteDuringExport());
      rvs.endExport();
      assertTrue(rvs.beginExport(), "the refused write must not stay counted as in flight");
      rvs.endExport();
   }
}
