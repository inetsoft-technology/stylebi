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
package inetsoft.web.binding.controller;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.internal.TableVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Without a guard bean, {@link LayoutChangeGuard#get()} returns the community default: no layout
 * change produces a warning, and a warning condition is shown as it is.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class LayoutChangeGuardDefaultTest {
   @Test
   void getReturnsTheDefaultGuardWhenNoBeanIsDefined() {
      assertInstanceOf(DefaultLayoutChangeGuard.class, LayoutChangeGuard.get());
   }

   @Test
   void noChangeIsReported() {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      DataSourceRegistry registry = mock(DataSourceRegistry.class);
      VSAssemblyInfo oldInfo = new TableVSAssemblyInfo();
      VSAssemblyInfo newInfo = new TableVSAssemblyInfo();

      assertEquals(Optional.empty(), LayoutChangeGuard.get().check(rvs, registry, oldInfo, newInfo));
      assertEquals(Optional.empty(), LayoutChangeGuard.get().check(null, null, null, null));
      verifyNoInteractions(rvs, registry);
   }

   @Test
   void theWarningIsTheConditionItself() {
      String condition = "the binding changed";

      assertSame(condition, LayoutChangeGuard.get().formatWarning(condition));
      assertNull(LayoutChangeGuard.get().formatWarning(null));
   }
}
