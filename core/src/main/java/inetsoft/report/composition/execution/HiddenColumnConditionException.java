/*
 * This file is part of StyleBI.
 * Copyright (C) 2027  InetSoft Technology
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
package inetsoft.report.composition.execution;

import inetsoft.uql.erm.DataRef;
import inetsoft.util.Catalog;
import inetsoft.util.MessageException;

/**
 * A filter condition uses a column that a VPM hides from the current user, so the condition
 * can't be applied. The query fails instead of returning data that isn't filtered.
 */
public class HiddenColumnConditionException extends MessageException {
   public HiddenColumnConditionException(DataRef column) {
      super(Catalog.getCatalog().getString(
         "common.viewsheet.hiddenConditionColumn", column.getAttribute()));
   }
}
