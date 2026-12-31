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
package inetsoft.web.composer.vs.kpicard;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import inetsoft.web.composer.model.vs.DataOutputPaneModel;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import org.immutables.serial.Serial;
import org.immutables.value.Value;

import javax.annotation.Nullable;

/**
 * What of the open text dialog decides how a card looks, to preview it.
 */
@Value.Immutable
@Serial.Structural
@JsonSerialize(as = ImmutableKpiCardPreviewRequest.class)
@JsonDeserialize(as = ImmutableKpiCardPreviewRequest.class)
@JsonIgnoreProperties(ignoreUnknown = true)
public abstract class KpiCardPreviewRequest {
   @Nullable
   public abstract KpiCardPaneModel pane();

   /**
    * @return the bound table, column and aggregate, or null for the stored ones.
    */
   @Nullable
   public abstract DataOutputPaneModel data();

   @Nullable
   public abstract Integer width();

   @Nullable
   public abstract Integer height();

   /**
    * @return true if the height follows the content, or null when the dialog doesn't say.
    */
   @Nullable
   public abstract Boolean followContent();

   @Nullable
   public abstract RichTitleDraft.Padding padding();

   /**
    * @return the title being edited in Advanced, or null to preview the form's own.
    */
   @Nullable
   public abstract RichTitleDraft draft();

   public static Builder builder() {
      return new Builder();
   }

   public static class Builder extends ImmutableKpiCardPreviewRequest.Builder {
   }
}
