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
package inetsoft.web.composer.vs.event;

import java.io.Serializable;

/**
 * Modernize the focused dashboard, keeping the author's formatting.
 */
public class ModernizeViewsheetEvent implements Serializable {
   /**
    * The light or dark choice, or null for the org's mark.
    */
   public Boolean getDark() {
      return dark;
   }

   public void setDark(Boolean dark) {
      this.dark = dark;
   }

   private Boolean dark;
}
