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
package inetsoft.web.vswizard.recommender;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XConstants;
import inetsoft.uql.viewsheet.VSDimensionRef;
import inetsoft.uql.viewsheet.graph.VSChartDimensionRef;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class CrosstabRecommenderUtilTest {
   @Test
   void createVSDimensionCopiesManualOrder() {
      List<String> manualOrder = new ArrayList<>(List.of("NJ", "CA"));
      VSChartDimensionRef ref = new VSChartDimensionRef();
      ref.setGroupColumnValue("STATE");
      ref.setOrder(XConstants.SORT_SPECIFIC);
      ref.setManualOrderList(manualOrder);

      VSDimensionRef dim = CrosstabRecommenderUtil.createVSDimension(ref);

      assertEquals(XConstants.SORT_SPECIFIC, dim.getOrder());
      assertEquals(List.of("NJ", "CA"), dim.getManualOrderList());

      manualOrder.add("NY");
      assertEquals(List.of("NJ", "CA"), dim.getManualOrderList(), "the list must be a copy");
   }
}
