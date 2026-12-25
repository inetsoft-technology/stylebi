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

import inetsoft.util.log.LogLevel;
import inetsoft.web.viewsheet.service.ExportInProgressException;

/**
 * Bug #83364 (BUG-153): an export was refused because an earlier whole-viewsheet image render by
 * the same agent (get_viewsheet_image) is still running on the server and holds the export claim.
 * Unlike a user's own export, that render was abandoned by its caller and ends only when its data
 * queries finish or time out, so the generic "retry after 2s should succeed" advice is wrong.
 */
public class WizRenderHoldsExportException extends ExportInProgressException {
   public WizRenderHoldsExportException() {
      super("A whole-viewsheet image render started earlier by this agent (get_viewsheet_image) " +
            "is still running on this viewsheet and holds its export slot, so this export was " +
            "refused. The render ends when the data queries it is waiting for finish or time " +
            "out, which can take up to the query timeout.", LogLevel.INFO, false);
   }
}
