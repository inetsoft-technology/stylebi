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
package inetsoft.web.viewsheet.event;

import java.io.Serializable;

/**
 * Asks the server to return a kind of interaction state to its authored state. Only the shared
 * drill filter needs this event: brush and zoom/exclude are cleared by the chart brush and zoom
 * events with an empty selection.
 */
public class VSClearInteractionEvent implements Serializable {
   /**
    * Gets the kind of state to clear: <tt>"drill"</tt>.
    */
   public String getKind() {
      return kind;
   }

   public void setKind(String kind) {
      this.kind = kind;
   }

   private String kind = "drill";
}
