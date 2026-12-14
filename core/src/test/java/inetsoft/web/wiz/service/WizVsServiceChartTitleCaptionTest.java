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

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.graph.VSChartAggregateRef;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The derived chart title names a field by its caption when it has one, so a chart whose fields
 * are titled "Top Price" and "Product" reads "Top Price by Product" rather than the raw
 * "Max(PRICE) by PRODUCT_NAME". ChartSettingsCarry must not mistake either derivation for a
 * user-set title.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class WizVsServiceChartTitleCaptionTest {
   private ChartVSAssembly chart(String measureCaption, String dimCaption) {
      VSChartAggregateRef price = new VSChartAggregateRef();
      price.setColumnValue("PRICE");
      price.setFormulaValue("Max");
      price.setCaption(measureCaption);
      VSChartDimensionRef product = new VSChartDimensionRef();
      product.setGroupColumnValue("PRODUCT_NAME");
      product.setCaption(dimCaption);

      VSChartInfo info = new VSChartInfo();
      info.addXField(product);
      info.addYField(price);

      ChartVSAssembly assembly = mock(ChartVSAssembly.class);
      when(assembly.getVSChartInfo()).thenReturn(info);
      return assembly;
   }

   private ChartVSAssemblyInfo infoWithTitle(String title) {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();
      info.setTitleValue(title);
      return info;
   }

   @Test
   void captionedFieldsGiveACaptionTitle() {
      assertEquals("Top Price by Product",
                   WizVsService.deriveChartTitle(chart("Top Price", "Product")));
   }

   @Test
   void uncaptionedFieldsKeepTheRawTitle() {
      assertEquals("Max(PRICE) by PRODUCT_NAME", WizVsService.deriveChartTitle(chart(null, null)));
   }

   @Test
   void blankCaptionCountsAsUnset() {
      assertEquals("Max(PRICE) by PRODUCT_NAME",
                   WizVsService.deriveChartTitle(chart("  ", "")));
   }

   @Test
   void rawDerivationIgnoresCaptions() {
      assertEquals("Max(PRICE) by PRODUCT_NAME",
                   WizVsService.deriveChartTitle(chart("Top Price", "Product"), false));
   }

   @Test
   void derivedTitlesAreNotUserSet() {
      ChartVSAssembly chart = chart("Top Price", "Product");
      assertNull(ChartSettingsCarry.userSetTitle(chart, infoWithTitle("Top Price by Product")));
      assertNull(ChartSettingsCarry.userSetTitle(
         chart, infoWithTitle("Max(PRICE) by PRODUCT_NAME")));
   }

   @Test
   void customTitleIsUserSet() {
      assertEquals("Best sellers", ChartSettingsCarry.userSetTitle(
         chart("Top Price", "Product"), infoWithTitle("Best sellers")));
   }
}
