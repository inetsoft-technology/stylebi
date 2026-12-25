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
package inetsoft.web.wiz.viewsheet;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.util.Catalog;
import inetsoft.util.log.LogLevel;
import inetsoft.web.viewsheet.service.ExportInProgressException;

import java.security.Principal;

/**
 * Refuses an agent write to a runtime viewsheet while an export of it is running (Bug #82612).
 * An export swaps a working clone into the runtime and restores the original when it ends, so
 * an edit made in between is reported as applied and then discarded. The write is refused with
 * the same retryable {@link ExportInProgressException} the export claim itself uses, and a
 * write that is in flight makes a starting export fail the same way, so the two never overlap.
 *
 * <p>This deliberately takes no monitor: the export holds the runtime's monitor for its whole
 * duration, so waiting on it would block the request until the export finishes.</p>
 */
public final class ExportWriteGuard implements AutoCloseable {
   private final RuntimeViewsheet rvs;

   private ExportWriteGuard(RuntimeViewsheet rvs) {
      this.rvs = rvs;
   }

   /**
    * Registers a write to {@code rvs}; the caller must close the result when the write ends.
    *
    * @throws ExportInProgressException if an export of {@code rvs} is in progress.
    */
   public static ExportWriteGuard begin(RuntimeViewsheet rvs, Principal principal) {
      if(rvs.rejectWriteDuringExport()) {
         throw new ExportInProgressException(Catalog.getCatalog(principal).getString(
            "viewer.viewsheet.exporting"), LogLevel.INFO, false);
      }

      return new ExportWriteGuard(rvs);
   }

   @Override
   public void close() {
      rvs.endWrite();
   }
}
