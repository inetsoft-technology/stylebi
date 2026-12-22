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
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.internal.VSAssemblyInfo;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * The default layout change guard: reports no trap and leaves the warning text unchanged.
 */
@Component
public class DefaultLayoutChangeGuard implements LayoutChangeGuard {
   @Override
   public Optional<String> check(RuntimeViewsheet rvs, DataSourceRegistry registry,
                                 VSAssemblyInfo oldInfo, VSAssemblyInfo newInfo)
   {
      return Optional.empty();
   }

   @Override
   public String formatWarning(String condition) {
      return condition;
   }
}
