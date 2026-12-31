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
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import org.immutables.serial.Serial;
import org.immutables.value.Value;

import javax.annotation.Nullable;
import java.util.List;

/**
 * The form of a KPI card. The title of the present settings is always worked out from the title
 * the form was opened on, so that no order of edits loses a change made in Advanced.
 */
@Value.Immutable
@Serial.Structural
@JsonSerialize(as = ImmutableKpiCardPaneModel.class)
@JsonDeserialize(as = ImmutableKpiCardPaneModel.class)
@JsonIgnoreProperties(ignoreUnknown = true)
public abstract class KpiCardPaneModel {
   /**
    * @return the present settings.
    */
   @Nullable
   public abstract KpiCardModel card();

   /**
    * @return the settings the title belongs to.
    */
   @Nullable
   public abstract KpiCardModel baseCard();

   /**
    * @return the title, which the form never changes.
    */
   @Nullable
   public abstract RichTitleDraft title();

   /**
    * @return true if the title isn't the one the settings alone would give.
    */
   @Value.Default
   public boolean edited() {
      return false;
   }

   /**
    * @return the pieces the base settings ask for and the title lacks.
    */
   public abstract List<String> missing();

   /**
    * @return those the author switched on again.
    */
   public abstract List<String> restored();

   /**
    * @return false if the card is drawn as plain text, or null when it isn't known.
    */
   @Nullable
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public abstract Boolean marked();

   /**
    * @return the accent of a card that has none of its own.
    */
   @Nullable
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public abstract String defaultAccent();

   /**
    * @return the pieces whose content is not what the form writes.
    */
   @JsonInclude(JsonInclude.Include.NON_EMPTY)
   public abstract List<String> ownText();

   /**
    * @return the pieces whose rules are not what the form writes.
    */
   @JsonInclude(JsonInclude.Include.NON_EMPTY)
   public abstract List<String> ownRules();

   /**
    * @return the author's locale, or null when it isn't known.
    */
   @Nullable
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public abstract String locale();

   /**
    * @return true if the script writes a title, else null.
    */
   @Nullable
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public abstract Boolean scriptSetsTitle();

   /**
    * @return the pieces the script names.
    */
   @JsonInclude(JsonInclude.Include.NON_EMPTY)
   public abstract List<String> scriptRunNames();

   public static Builder builder() {
      return new Builder();
   }

   public static class Builder extends ImmutableKpiCardPaneModel.Builder {
   }
}
