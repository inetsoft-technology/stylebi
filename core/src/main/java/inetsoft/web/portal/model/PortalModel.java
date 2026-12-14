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
package inetsoft.web.portal.model;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import org.immutables.value.Value;

import javax.annotation.Nullable;

@Value.Immutable
@JsonSerialize(as = ImmutablePortalModel.class)
@JsonDeserialize(as = ImmutablePortalModel.class)
public abstract class PortalModel {
   public abstract CurrentUserModel currentUser();
   public abstract boolean helpVisible();
   public abstract boolean aiAssistantVisible();
   public abstract boolean wizVisible();
   /**
    * Whether the visible assistant button can be used: the user also holds Visual Composer > Viewsheet
    * and Worksheet. A button that is visible but not enabled is shown disabled.
    */
   public abstract boolean wizEnabled();
   @Nullable
   public abstract String wizUrl();
   public abstract boolean preferencesVisible();
   public abstract boolean logoutVisible();
   public abstract boolean homeVisible();
   public abstract String homeLink();
   public abstract boolean reportEnabled();
   public abstract boolean composerEnabled();
   public abstract boolean dashboardEnabled();
   public abstract boolean customLogo();
   public abstract String helpURL();
   public abstract String logoutUrl();
   public abstract boolean accessible();
   public abstract boolean hasDashboards();
   public abstract String title();
   public abstract boolean newWorksheetEnabled();
   public abstract boolean newViewsheetEnabled();
   public abstract boolean newDatasourceEnabled();
   public abstract boolean profile();
   public abstract boolean profiling();

   @Value.Default
   public boolean elasticLicenseExhausted() {
      return false;
   }

   public static Builder builder() {
      return new Builder();
   }

   public static final class Builder extends ImmutablePortalModel.Builder {
   }
}
