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
package inetsoft.web.composer.vs.objects.event;

import inetsoft.web.composer.vs.richtitle.RichTitleDraft;

import java.io.Serializable;

/**
 * Applies a footer draft to a chart, or removes its footer.
 */
public class ChangeChartFooterEvent extends VSObjectEvent implements Serializable {
   /**
    * @return the footer, or null to remove it.
    */
   public RichTitleDraft getDraft() {
      return draft;
   }

   public void setDraft(RichTitleDraft draft) {
      this.draft = draft;
   }

   private RichTitleDraft draft;
}
