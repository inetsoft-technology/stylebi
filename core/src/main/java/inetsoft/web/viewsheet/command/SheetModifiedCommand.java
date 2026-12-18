/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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
package inetsoft.web.viewsheet.command;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import org.immutables.value.Value;

/**
 * Sent instead of saving when the stored sheet was saved by someone else after the composer tab
 * opened (or last saved) it, see {@link inetsoft.uql.asset.SheetBaseline}. The client asks the
 * user to save the sheet under another name, to overwrite the other version, or to cancel.
 */
@Value.Immutable
@JsonSerialize(as = ImmutableSheetModifiedCommand.class)
public abstract class SheetModifiedCommand implements ViewsheetCommand {
   /**
    * The message for the user, which says who saved the sheet and when. It is HTML.
    */
   public abstract String message();

   /**
    * Whether the sheet is closed after it is saved.
    */
   @Value.Default
   public boolean close() {
      return false;
   }

   /**
    * Whether the dependencies of the sheet are updated by the save.
    */
   @Value.Default
   public boolean updateDepend() {
      return false;
   }

   public static Builder builder() {
      return new Builder();
   }

   public static class Builder extends ImmutableSheetModifiedCommand.Builder {
   }
}
