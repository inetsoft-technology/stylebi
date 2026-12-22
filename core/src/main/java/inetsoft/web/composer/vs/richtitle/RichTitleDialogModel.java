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
package inetsoft.web.composer.vs.richtitle;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.io.Serializable;
import java.util.List;

/**
 * What the rich title dialog opens on.
 */
public class RichTitleDialogModel implements Serializable {
   public RichTitleDialogModel() {
   }

   public RichTitleDialogModel(RichTitleDraft draft, boolean rich) {
      this.draft = draft;
      this.rich = rich;
   }

   public RichTitleDialogModel(RichTitleDraft draft, boolean rich, boolean scriptSetsTitle,
                               List<String> scriptRunNames)
   {
      this(draft, rich);
      this.scriptSetsTitle = scriptSetsTitle;
      this.scriptRunNames = scriptRunNames;
   }

   public RichTitleDraft getDraft() {
      return draft;
   }

   public void setDraft(RichTitleDraft draft) {
      this.draft = draft;
   }

   /**
    * @return true if the draft is the stored rich title, false if it is converted from the
    *         plain title.
    */
   public boolean isRich() {
      return rich;
   }

   public void setRich(boolean rich) {
      this.rich = rich;
   }

   /**
    * @return true if the chart's script sets the title.
    */
   public boolean isScriptSetsTitle() {
      return scriptSetsTitle;
   }

   public void setScriptSetsTitle(boolean scriptSetsTitle) {
      this.scriptSetsTitle = scriptSetsTitle;
   }

   /**
    * @return the run names the chart's script uses.
    */
   @JsonInclude(JsonInclude.Include.NON_EMPTY)
   public List<String> getScriptRunNames() {
      return scriptRunNames;
   }

   public void setScriptRunNames(List<String> scriptRunNames) {
      this.scriptRunNames = scriptRunNames;
   }

   private RichTitleDraft draft;
   private boolean rich;
   private boolean scriptSetsTitle;
   private List<String> scriptRunNames;
}
