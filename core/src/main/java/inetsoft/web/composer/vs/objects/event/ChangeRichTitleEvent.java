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
import inetsoft.web.composer.vs.richtitle.RichTitleLegendSymbolEdits;

import java.io.Serializable;

/**
 * Applies a rich title draft to a chart, or converts its rich title back to plain.
 */
public class ChangeRichTitleEvent extends VSObjectEvent implements Serializable {
   public RichTitleDraft getDraft() {
      return draft;
   }

   public void setDraft(RichTitleDraft draft) {
      this.draft = draft;
   }

   public boolean isToPlain() {
      return toPlain;
   }

   public void setToPlain(boolean toPlain) {
      this.toPlain = toPlain;
   }

   public boolean isHideColorLegend() {
      return hideColorLegend;
   }

   public void setHideColorLegend(boolean hideColorLegend) {
      this.hideColorLegend = hideColorLegend;
   }

   public RichTitleLegendSymbolEdits getLegendSymbols() {
      return legendSymbols;
   }

   public void setLegendSymbols(RichTitleLegendSymbolEdits legendSymbols) {
      this.legendSymbols = legendSymbols;
   }

   private RichTitleLegendSymbolEdits legendSymbols;
   private RichTitleDraft draft;
   private boolean toPlain;
   private boolean hideColorLegend;
}
