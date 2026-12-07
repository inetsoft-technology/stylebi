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

import inetsoft.uql.tabular.Property;
import inetsoft.uql.tabular.PropertyEditor;
import inetsoft.uql.tabular.TabularQuery;
import inetsoft.uql.tabular.View;
import inetsoft.uql.tabular.View1;

/**
 * Real (non-mock) query shaped like the file connectors' unpivot pair: {@code firstRowHeader}
 * is derived ({@code unpivotData || firstRowHeader}), so asking for false while
 * {@code unpivotData} is true cannot take effect. It is disabled by an {@code enabledMethod},
 * not hidden by a {@code visibleMethod}.
 *
 * <p>{@code @View} is REQUIRED -- see {@link FakeNamedConnectorQuery}'s own doc for why.</p>
 */
@View(vertical = true, value = {
   @View1("unpivotData"),
   @View1("firstRowHeader"),
})
public class FakeUnpivotDerivedQuery extends TabularQuery {
   public FakeUnpivotDerivedQuery() {
      super("FakeUnpivotDerived");
   }

   @Property(label = "Unpivot Data")
   public boolean isUnpivotData() {
      return unpivotData;
   }

   public void setUnpivotData(boolean unpivotData) {
      this.unpivotData = unpivotData;
   }

   @Property(label = "First Row as Header")
   @PropertyEditor(enabledMethod = "isUnpivot", dependsOn = {"unpivotData"})
   public boolean isFirstRowHeader() {
      return unpivotData || firstRowHeader;
   }

   public void setFirstRowHeader(boolean firstRowHeader) {
      this.firstRowHeader = firstRowHeader;
   }

   public boolean isUnpivot() {
      return !unpivotData;
   }

   private boolean unpivotData;
   private boolean firstRowHeader;
}
