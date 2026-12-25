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

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.web.wiz.model.MeasureFieldInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #83763: an explicit chart binding (apply_binding, bindingInfo.y[] measure) dropped the
 * measure's {@code nOrP}, so NthLargest(field, 2) was bound as NthLargest(field, 1).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizVsServiceChartAggregateNOrPTest {
   private final WizVsService service = new WizVsService(
      mock(ViewsheetService.class), mock(AssetRepository.class), mock(SecurityEngine.class), null, null, null);

   private static <T> T mock(Class<T> type) {
      return org.mockito.Mockito.mock(type);
   }

   private static MeasureFieldInfo nth(Integer n) {
      MeasureFieldInfo m = new MeasureFieldInfo();
      m.setField("NUMBER_INSTOCK");
      m.setAggregateFormula("NthLargest");
      m.setNOrP(n);
      return m;
   }

   @Test
   void explicitChartMeasureCarriesNOrP() {
      VSChartAggregateRef ref = service.createVSChartAggregateRef(nth(2));

      assertEquals(2, ref.getN());
      assertEquals("NthLargest(NUMBER_INSTOCK, 2)", ref.getFullName());
   }

   @Test
   void explicitChartMeasureWithoutNOrPKeepsTheFormulaDefault() {
      VSChartAggregateRef ref = service.createVSChartAggregateRef(nth(null));

      assertEquals("NthLargest(NUMBER_INSTOCK, 1)", ref.getFullName());
   }
}
