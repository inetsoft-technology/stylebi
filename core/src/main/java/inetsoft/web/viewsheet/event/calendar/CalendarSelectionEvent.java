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
package inetsoft.web.viewsheet.event.calendar;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import org.immutables.serial.Serial;
import org.immutables.value.Value;

import javax.annotation.Nullable;

/**
 * Class that encapsulates the parameters for applying a selection.
 *
 * @since 12.3
 */
@Value.Immutable
@Serial.Structural
@JsonSerialize(as = ImmutableCalendarSelectionEvent.class)
@JsonDeserialize(as = ImmutableCalendarSelectionEvent.class)
public abstract class CalendarSelectionEvent {
   /**
    * The first calendar's position. Null from a Date field, which has no month position of its
    * own: the stored position is then left as it is (Bug #85437).
    */
   @Nullable
   public abstract String getCurrentDate1();

   @Nullable
   public abstract String getCurrentDate2();

   @Nullable
   public abstract String[] getDates();

   @Nullable
   public abstract String getEventSource();

   /**
    * The built-in id of the quick range the viewer picked in a Date field (for example
    * "last7days"), or null for a hand pick or a typed value. The server resolves it on its own
    * today and ignores the dates sent with it (Bug #85437).
    */
   @Nullable
   public abstract String getQuickRange();
}

