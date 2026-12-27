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
package inetsoft.web.viewsheet.command;

import java.io.Serializable;

/**
 * Command sent after a Date field pick or typed value was stored, when the clamping setter had
 * to change what was asked for, or always so that the client can clear an earlier message
 * (Bug #85437). The client shows {@link #getMessage()} in the panel's message line (muted, info
 * icon) until the next edit or until the panel closes.
 */
public class CalendarSelectionResultCommand implements ViewsheetCommand, Serializable {
   public CalendarSelectionResultCommand() {
   }

   /**
    * The absolute name of the calendar assembly.
    */
   public String getAssemblyName() {
      return assemblyName;
   }

   public void setAssemblyName(String assemblyName) {
      this.assemblyName = assemblyName;
   }

   /**
    * True when the end was before the start and the two were swapped.
    */
   public boolean isSwapped() {
      return swapped;
   }

   public void setSwapped(boolean swapped) {
      this.swapped = swapped;
   }

   /**
    * The day (ISO "yyyy-MM-dd") the begin was moved to because it was before the first allowed
    * date, or null when it was not moved.
    */
   public String getBeginLimitedTo() {
      return beginLimitedTo;
   }

   public void setBeginLimitedTo(String beginLimitedTo) {
      this.beginLimitedTo = beginLimitedTo;
   }

   /**
    * The day (ISO "yyyy-MM-dd") the end was moved to because it was after the last allowed
    * date, or null when it was not moved.
    */
   public String getEndLimitedTo() {
      return endLimitedTo;
   }

   public void setEndLimitedTo(String endLimitedTo) {
      this.endLimitedTo = endLimitedTo;
   }

   /**
    * The localized message for the message line, formatted with the control's date format; the
    * end message has priority over the start message, which has priority over the swap
    * message. Null when nothing was changed.
    */
   public String getMessage() {
      return message;
   }

   public void setMessage(String message) {
      this.message = message;
   }

   private String assemblyName;
   private boolean swapped;
   private String beginLimitedTo;
   private String endLimitedTo;
   private String message;
}
