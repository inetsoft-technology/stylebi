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
package inetsoft.web.portal.controller;

import inetsoft.report.internal.license.LicenseManager;
import inetsoft.sree.AnalyticRepository;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.portal.PortalTab;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.*;
import inetsoft.sree.security.SecurityException;
import inetsoft.sree.web.WebService;
import inetsoft.sree.web.dashboard.DashboardManager;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.admin.presentation.AISettingsService;
import inetsoft.web.factory.RemainingPath;
import inetsoft.web.portal.GlobalParameterProvider;
import inetsoft.web.portal.WizPortalEntry;
import inetsoft.web.portal.model.*;
import inetsoft.web.reportviewer.model.ParameterPageModel;
import inetsoft.web.security.RequiredPermission;
import inetsoft.web.security.Secured;
import inetsoft.web.viewsheet.service.ComposerClientService;
import inetsoft.web.viewsheet.service.LinkUri;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.*;

/**
 * Controller that provides a REST endpoint for the portal
 *
 * @since 12.3
 */
@RestController
public class PortalController {
   @Autowired
   public PortalController(SecurityEngine securityEngine,
                           AnalyticRepository analyticRepository,
                           ComposerClientService composerClientService,
                           AISettingsService aiSettingsService,
                           LicenseManager licenseManager,
                           DashboardManager dashboardManager,
                           PortalThemesManager portalThemesManager)
   {
      this.securityEngine = securityEngine;
      this.analyticRepository = analyticRepository;
      this.composerClientService = composerClientService;
      this.aiSettingsService = aiSettingsService;
      this.licenseManager = licenseManager;
      this.dashboardManager = dashboardManager;
      this.portalThemesManager = portalThemesManager;
   }

   @GetMapping("/api/portal/get-portal-model")
   public PortalModel getUserPortal(Principal principal, @LinkUri String linkUri,
                                    HttpServletRequest request) throws Exception
   {
      PortalThemesManager manager = portalThemesManager;
      boolean accessible = "true".equalsIgnoreCase(SreeEnv.getProperty("accessibility.enabled"));
      String logoutUrl = SreeEnv.getProperty("sso.logout.url");
      String homeLink = SreeEnv.getProperty("portal.home.link", "..");
      IdentityID pId = principal == null ? null : IdentityID.getIdentityIDFromKey(principal.getName());

      if(logoutUrl == null || logoutUrl.isEmpty()) {
         logoutUrl = linkUri + "logout";

         if(!securityEngine.isSecurityEnabled() &&
            (principal == null || XPrincipal.ANONYMOUS.equals(pId.name)))
         {
            logoutUrl = logoutUrl + "?showLogin=true";
         }
      }

      boolean porfile =
         securityEngine.checkPermission(principal, ResourceType.PROFILE, "*", ResourceAction.ACCESS);

      boolean profiling = porfile && ((XPrincipal) principal).isProfiling();
      boolean elasticLicenseExhausted = false;

      if(licenseManager.isElasticLicense() && licenseManager.getElasticRemainingHours() == 0) {
         elasticLicenseExhausted = true;
      }
      else if(licenseManager.isHostedLicense()) {
         if(principal instanceof SRPrincipal srp) {
            String orgId = srp.getOrgId();
            String user = srp.getName();

            if(licenseManager.getHostedRemainingHours(orgId, user) == 0) {
               elasticLicenseExhausted = true;
            }
         }
      }

      PortalCreationPermisisons creationModel = refreshPortalCreationPermissions(principal);
      boolean aiAssistantVisible = aiSettingsService.isAiAssistantVisible() &&
         securityEngine.checkPermission(principal, ResourceType.AI_ASSISTANT, "*", ResourceAction.ACCESS);

      // The Wiz button has three states. Hidden: Wiz is not configured, or the user lacks the
      // portal.tab.chat Wiz permission. Disabled: shown, but the user lacks Visual Composer >
      // Viewsheet or Worksheet, both of which a chat turn needs to build its worksheet and chart.
      // Enabled: the user holds all of them. A disabled button is not given the Wiz URL.
      boolean wizVisible = WizPortalEntry.isVisible() && securityEngine.checkPermission(
         principal, ResourceType.WIZ_PERMISSION, "portal.tab.chat", ResourceAction.ACCESS);
      boolean wizEnabled = wizVisible && creationModel.newViewsheetEnabled() &&
         creationModel.newWorksheetEnabled();

      return PortalModel.builder()
         .currentUser(getCurrentUser(principal))
         .helpVisible(manager.isButtonVisible(PortalThemesManager.HELP_BUTTON))
         .aiAssistantVisible(aiAssistantVisible)
         .aiAssistantVisible(aiAssistantVisible)
         .wizVisible(wizVisible)
         .wizEnabled(wizEnabled)
         .wizUrl(wizEnabled ? WizPortalEntry.getUrl(request) : null)
         .preferencesVisible(manager.isButtonVisible(PortalThemesManager.PREFERENCES_BUTTON))
         .logoutVisible(manager.isButtonVisible(PortalThemesManager.LOGOUT_BUTTON))
         .homeLink(homeLink)
         .homeVisible(manager.isButtonVisible(PortalThemesManager.HOME_BUTTON))
         .reportEnabled(true)
         .composerEnabled(creationModel.composerEnabled())
         .dashboardEnabled(creationModel.dashboardEnabled())
         .customLogo(manager.hasCustomLogo(OrganizationManager.getInstance().getCurrentOrgID()))
         .helpURL(Tool.getHelpBaseURL())
         .logoutUrl(logoutUrl)
         .accessible(accessible)
         .hasDashboards(dashboardManager.getDashboards(new User(pId), false).length > 0)
         .title(getPageTitle(principal))
         .newDatasourceEnabled(creationModel.newDatasourceEnabled())
         .newWorksheetEnabled(creationModel.newWorksheetEnabled())
         .newViewsheetEnabled(creationModel.newViewsheetEnabled())
         .profile(porfile)
         .profiling(profiling)
         .elasticLicenseExhausted(elasticLicenseExhausted)
         .build();
   }

   @GetMapping("/api/portal/refresh-creation-permissions")
   public PortalCreationPermisisons refreshPortalCreationPermissions(Principal principal) {
      boolean composerEnabled = WebService
         .isWebExtEnabled(analyticRepository, principal, "DataWorksheet");
      boolean dashboardEnabled = WebService
         .isWebExtEnabled(analyticRepository, principal, "Dashboard");
      boolean newDatasourceEnabled = false;
      boolean newWorksheetEnabled = false;
      boolean newViewsheetEnabled = false;

      try {
         newDatasourceEnabled = securityEngine.checkPermission(
            principal, ResourceType.PORTAL_TAB, "Data", ResourceAction.ACCESS);

         if(newDatasourceEnabled) {
            newDatasourceEnabled = securityEngine.checkPermission(
               principal, ResourceType.DATA_SOURCE_FOLDER, "/", ResourceAction.WRITE) ||
               securityEngine.checkPermission(
                  principal, ResourceType.CREATE_DATA_SOURCE, "*", ResourceAction.ACCESS);
         }

         newWorksheetEnabled = securityEngine.checkPermission(
            principal, ResourceType.WORKSHEET, "*", ResourceAction.ACCESS);
         newViewsheetEnabled = securityEngine.checkPermission(
            principal, ResourceType.VIEWSHEET, "*", ResourceAction.ACCESS);
      }
      catch(SecurityException ex) {
         // ignore
      }

      return PortalCreationPermisisons.builder()
         .composerEnabled(composerEnabled)
         .dashboardEnabled(dashboardEnabled)
         .newDatasourceEnabled(newDatasourceEnabled)
         .newWorksheetEnabled(newWorksheetEnabled)
         .newViewsheetEnabled(newViewsheetEnabled)
         .build();
   }

   @GetMapping("/api/portal/is-composer-open")
   public boolean isComposerOpened(HttpServletRequest request) {
      HttpSession session = request.getSession();
      String sessionId = session.getId();
      String simpSessionId = composerClientService.getFirstSimpSessionId(sessionId);

      return simpSessionId != null;
   }

   @GetMapping("/api/portal/get-current-user")
   public CurrentUserModel getCurrentUser(Principal principal) {
      if(securityEngine == null) {
         return null;
      }

      String localeLanguage = null;
      String localeCountry = null;

      if(principal instanceof XPrincipal) {
         String localeName = ((XPrincipal) principal).getProperty(XPrincipal.LOCALE);
         Locale locale = Catalog.parseLocale(localeName);

         if(locale != null) {
            localeLanguage = locale.getLanguage();
            localeCountry = locale.getCountry();
         }
      }

      IdentityID pId = principal == null ? null :IdentityID.getIdentityIDFromKey(principal.getName());
      String alias = VSUtil.getUserAlias(pId);

      return CurrentUserModel.builder()
         .anonymous(principal == null || pId.name.equals(XPrincipal.ANONYMOUS))
         .name(principal == null ? new IdentityID(XPrincipal.ANONYMOUS, OrganizationManager.getInstance().getCurrentOrgID()) : pId)
         .alias(alias)
         // a null principal reaches here on SSO sites (no @Secured); the providers can't look up a null id
         .email(pId == null ? new String[0] : securityEngine.getEmails(pId))
         .isSysAdmin(principal != null && OrganizationManager.getInstance().isSiteAdmin(principal))
         .localeLanguage(localeLanguage)
         .localeCountry(localeCountry)
         .build();
   }

   @GetMapping("/api/portal/get-portal-tabs")
   public List<PortalTabModel> getPortalTabs(Principal principal) throws Exception {
      PortalThemesManager manager = portalThemesManager;
      List<PortalTabModel> portalTabModels = new ArrayList<>();

      for(PortalTab portalTab : manager.getPortalTabsSnapshot()) {
         PortalTab tab = (PortalTab) portalTab.clone();
         String name = tab.getName();

         if("Dashboard".equals(name)) {
            if(!isDashboardAvailable(principal)) {
               continue;
            }
         }
         else if("Report".equals(name)) {
            boolean viewReport = analyticRepository.checkPermission(
               principal, ResourceType.PORTAL_TAB, "Report", ResourceAction.READ);

            if(!viewReport) {
               continue;
            }
         }
         else if("Schedule".equals(name)) {
            boolean viewSchedule = analyticRepository.checkPermission(
               principal, ResourceType.SCHEDULER, "*", ResourceAction.ACCESS);

            if(!viewSchedule) {
               continue;
            }
         }
         else if("Design".equals(name)) {
         }
         else if("Data".equals(name)) {
            boolean viewDataTab = securityEngine.checkPermission(
               principal, ResourceType.PORTAL_TAB, "Data", ResourceAction.ACCESS);

            if(!viewDataTab) {
               continue;
            }
         }
         else if(!analyticRepository.checkPermission(
            principal, ResourceType.PORTAL_TAB, name, ResourceAction.ACCESS))
         {
            continue;
         }

         PortalTabModel portalTabModel = new PortalTabModel();
         portalTabModel.setName(tab.getName());
         portalTabModel.setLabel(tab.getLabel());
         portalTabModel.setUri(tab.getURI());
         portalTabModel.setCustom(tab.isEditable());
         portalTabModel.setVisible(tab.isVisible());
         portalTabModels.add(portalTabModel);
      }

      return portalTabModels;
   }

   @GetMapping("/api/portal/set-profiling/{profiling}")
   @Secured(@RequiredPermission(
      resourceType = ResourceType.PROFILE,
      resource = "*",
      actions = ResourceAction.ACCESS)
   )
   public void setProfiling(@PathVariable("profiling") Boolean profiling, Principal principal) {
      if(principal instanceof XPrincipal) {
         ((XPrincipal) principal).setProfiling(profiling);
      }
   }

   @GetMapping("/api/portal/global-parameters/{type}/**")
   public GlobalParameterModel getGlobalParameters(@PathVariable("type") String type,
                                                   @RemainingPath String path, Principal principal)
   {
      String providerClassName = SreeEnv.getProperty("global.parameter.provider", (String) null);
      ParameterPageModel model = null;

      if(providerClassName != null) {
         try {
            Class<?> providerClass = Class.forName(providerClassName);
            GlobalParameterProvider provider =
               (GlobalParameterProvider) providerClass.getConstructor().newInstance();
            model = provider.getParameters(path, false, principal);
         }
         catch(Exception e) {
            LOG.error("Failed to instantiate global parameter provider {}", providerClassName, e);
         }
      }

      return GlobalParameterModel.builder()
         .required(model != null)
         .model(model)
         .build();
   }

   private String getPageTitle(Principal principal) {
      Catalog catalog = Catalog.getCatalog(principal);
      return catalog.getString("InetSoft");
   }

   /**
    * Return if the dashboard tab is available.
    */
   private boolean isDashboardAvailable(Principal principal) throws Exception {
      return WebService.isWebExtEnabled(analyticRepository, principal, "Dashboard") &&
         !"false".equals(SreeEnv.getProperty("dashboard.enabled")) &&
         analyticRepository.checkPermission(
            principal, ResourceType.DASHBOARD, "*", ResourceAction.READ);
   }

   private final SecurityEngine securityEngine;
   private final AnalyticRepository analyticRepository;
   private final ComposerClientService composerClientService;
   private final AISettingsService aiSettingsService;
   private final LicenseManager licenseManager;
   private final DashboardManager dashboardManager;
   private final PortalThemesManager portalThemesManager;
   private static final Logger LOG = LoggerFactory.getLogger(PortalController.class);
}