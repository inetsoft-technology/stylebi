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
package inetsoft.web.admin;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.portal.*;
import inetsoft.sree.security.*;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import inetsoft.web.portal.ShellDarkMode;
import inetsoft.web.viewsheet.service.LinkUri;
import inetsoft.web.viewsheet.service.LinkUriArgumentResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.ModelAndView;

import java.net.URLEncoder;
import java.security.Principal;
import java.util.Set;

@Controller
public class AdminPageController {
   @Autowired
   public AdminPageController(SecurityEngine securityEngine, CustomThemesManager customThemesManager,
                              PortalThemesManager portalThemesManager)
   {
      this.securityEngine = securityEngine;
      this.customThemesManager = customThemesManager;
      this.portalThemesManager = portalThemesManager;
   }

   @GetMapping({
      "/em", "/em/", "/em/index.html", "/em/monitoring", "/em/monitoring/**",
      "/em/settings", "/em/settings/**", "/em/password", "/em/favorites",
      "/em/auditing", "/em/auditing/**"
   })
   public ModelAndView showAdminPage(HttpServletRequest request, HttpServletResponse response,
                                     Principal principal, @LinkUri String linkUri) throws Exception
   {
      String header = CacheControl.noCache()
         .cachePrivate()
         .mustRevalidate()
         .getHeaderValue();
      response.setHeader(HttpHeaders.CACHE_CONTROL, header);
      ModelAndView model;
      boolean restricted = !securityEngine.checkPermission(
         principal, ResourceType.EM, "*", ResourceAction.ACCESS);

      if(restricted) {
         model = new ModelAndView("restricted");
         PortalThemesManager manager = this.portalThemesManager;
         String redirectUri = LinkUriArgumentResolver.transformUri(request);
         String baseLink = SreeEnv.getProperty("sso.logout.url", linkUri + "logout");
         String paramAppend = baseLink.contains("?") ? "&" : "?";
         String logoutUrl =  baseLink + paramAppend +
            "fromEm=true&redirectUri=" + URLEncoder.encode(redirectUri, "UTF-8");
         model.addObject("logoutUrl", logoutUrl);
         String orgId = OrganizationManager.getInstance().getCurrentOrgID();
         model.addObject("customLogo", manager.hasCustomLogo(orgId));
      }
      else {
         model = new ModelAndView("em/index");
      }

      boolean hasOrgTheme = false;
      boolean hasDarkEMTheme = false;

      if(OrganizationManager.getInstance().getCurrentOrgID() != null) {
         String orgId = OrganizationManager.getInstance().getCurrentOrgID();
         SecurityProvider provider = securityEngine.getSecurityProvider();

         if(provider.getOrganization(orgId) != null &&
            !Tool.isEmptyString(provider.getOrganization(orgId).getTheme())
            && !(Tool.equals("default", provider.getOrganization(orgId).getTheme())))
         {
            String orgThemeId = provider.getOrganization(orgId).getTheme();
            Set<CustomTheme> themes = customThemesManager.getCustomThemes();

            // same rule as GlobalStyleController: a theme of another organization is not served,
            // so it must not set the flags either (Bug #77285)
            hasOrgTheme = !CustomTheme.isHiddenFromOrganization(themes, orgThemeId, orgId);

            hasDarkEMTheme = themes.stream()
               .filter(t -> t.getId().equals(orgThemeId) && t.isVisibleToOrganization(orgId))
               .findAny()
               .map(CustomTheme::isEMDark)
               .orElse(false);
         }
      }

      boolean customTheme = customThemesManager.isCustomThemeApplied() || hasOrgTheme;

      // the Enterprise Manager has its own dark theme, only the restricted page follows the shell
      if(restricted) {
         Principal user = request.getUserPrincipal() != null ?
            request.getUserPrincipal() : ThreadContext.getContextPrincipal();
         model.addObject("shellDark", ShellDarkMode.isServerPageDark(
            request, user, ShellDarkMode.getPrincipalOrgId(user),
            ShellDarkMode.getLoginPageOrgId(request), customTheme));
      }

      model.addObject("linkUri", linkUri);
      model.addObject("customTheme", customTheme);
      model.addObject("darkTheme", customThemesManager.isEMDarkTheme() || hasDarkEMTheme);
      model.addObject("scriptThemeCssPath", customThemesManager.getScriptThemeCssPath(false));
      return model;
   }

   private final SecurityEngine securityEngine;
   private final CustomThemesManager customThemesManager;
   private final PortalThemesManager portalThemesManager;
}
