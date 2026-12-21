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
package inetsoft.web.admin.presentation.model;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import inetsoft.web.admin.general.model.WebMapSettingsModel;
import org.immutables.value.Value;

import javax.annotation.Nullable;

@Value.Immutable
@JsonSerialize(as = ImmutablePresentationSettingsModel.class)
@JsonDeserialize(as = ImmutablePresentationSettingsModel.class)
public interface PresentationSettingsModel {
   @Nullable
   PresentationReportToolbarOptionsModel reportToolbarOptionsModel();

   @Nullable
   PresentationViewsheetToolbarOptionsModel viewsheetToolbarOptionsModel();

   @Nullable
   PortalIntegrationSettingsModel portalIntegrationSettingsModel();

   @Nullable
   LookAndFeelSettingsModel lookAndFeelSettingsModel();

   @Nullable
   WelcomePageSettingsModel welcomePageSettingsModel();

   @Nullable
   PresentationFormatsSettingsModel formatsSettingsModel();

   @Nullable
   PresentationReportViewerSettingsModel reportViewerSettingsModel();

   @Nullable
   PresentationLoginBannerSettingsModel loginBannerSettingsModel();

   @Nullable
   PresentationDashboardSettingsModel dashboardSettingsModel();

   @Nullable
   PresentationPdfGenerationSettingsModel pdfGenerationSettingsModel();

   @Nullable
   PresentationExportMenuSettingsModel exportMenuSettingsModel();

   @Nullable
   PresentationFontMappingSettingsModel fontMappingSettingsModel();

   @Nullable
   PresentationShareSettingsModel shareSettingsModel();

   @Nullable
   PresentationComposerMessageSettingsModel composerSettingMessageModel();

   @Nullable
   PresentationTimeSettingsModel timeSettingsModel();

   @Nullable
   PresentationDataSourceVisibilitySettingsModel dataSourceVisibilitySettingsModel();

   @Nullable
   WebMapSettingsModel webMapSettingsModel();

   @Nullable
   PresentationAISettingsModel aiSettingsModel();

   @Nullable
   Boolean securityEnabled();

   @Nullable
   Boolean orgSettings();

   /**
    * The site's portal and composer default appearance, {@code "light"} or {@code "dark"}, shown
    * as the inherited value at organization scope. {@code null} at global scope. Read only.
    */
   @Nullable
   String shellSiteDefaultAppearance();

   /**
    * Whether the site lets users choose, {@code "yes"} or {@code "no"}, shown as the inherited
    * value at organization scope. {@code null} at global scope. Read only.
    */
   @Nullable
   String shellSiteAllowUsersChoose();

   static PresentationSettingsModel.Builder builder() {
      return new PresentationSettingsModel.Builder();
   }

   class Builder extends ImmutablePresentationSettingsModel.Builder {
   }
}
