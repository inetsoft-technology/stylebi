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

import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.uql.XPrincipal;
import inetsoft.util.*;
import inetsoft.web.factory.RemainingPath;
import inetsoft.web.portal.ShellDarkMode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.ModelAndView;

import java.security.Principal;

@Controller
public class SessionErrorController {
   public SessionErrorController(CustomThemesManager customThemesManager,
                                 SecurityEngine securityEngine)
   {
      this.customThemesManager = customThemesManager;
      this.securityEngine = securityEngine;
   }

   /**
    * Shows the login page.
    * @return the error page model and view.
    */
   @RequestMapping(value = "/error/**", method = { RequestMethod.GET, RequestMethod.POST })
   public ModelAndView showErrorPage(HttpServletRequest request, @RemainingPath String path) {
      final Catalog catalog = Catalog.getCatalog();
      final ModelAndView model = new ModelAndView("error/error-template");
      final String error;
      String title = catalog.getString("Error");

      switch(path) {
      case NO_COMPOSER_LICENSE:
         error = catalog.getString("composer.license.error");
         break;
      case NO_COMPOSER_PERMISSION:
         error = catalog.getString("composer.permission.error");
         break;
      case INVALID_LICENSE:
         error = catalog.getString("dhtmlservice.invalidkey.componentError");
         break;
      case REMOTE_DEVELOPER_LICENSE:
         error = catalog.getString("common.sree.license");
         break;
      case SESSIONS_EXCEEDED:
         error = catalog.getString("common.sessionsExceed");
         title = catalog.getString("common.sessionsExceedTitle");
         break;
      case NAMED_USER_WITHOUT_SECURITY:
         error = catalog.getString("common.namedUserWithoutSecurity");
         break;
      case GOOGLE_USER_SIGN_UP_DENIED:
         error = catalog.getString("common.noPermission");
         break;
      case USER_INACTIVE:
         error = catalog.getString("em.common.security.user.inactive");
         break;
      default:
         error = "";
         break;
      }

      final String contactAdmin = catalog.getString("common.contactAdmin");
      final String errorMsg = String.format("%s %s", error, contactAdmin);
      model.addObject("errorMsg", errorMsg);
      model.addObject("errorTitle", title);
      boolean isCustomTheme = !Tool.isEmptyString(customThemesManager.getSelectedTheme()) &&
                              !"default".equals(customThemesManager.getSelectedTheme());
      model.addObject("customTheme", isCustomTheme);
      model.addObject("shellDark", isShellDark(
         request, customThemesManager, securityEngine, isCustomTheme));
      return model;
   }

   /**
    * Resolves the shell mode of a page that can be shown before the user is known (signup, signup
    * detail, error). The theme that keeps the page light is the portal's or the page's for a named
    * user, the page's or the login page's for an unknown user, and any of them for the guest.
    *
    * @param request             the page request.
    * @param customThemesManager the custom themes manager.
    * @param securityEngine      the security engine.
    * @param pageTheme           {@code true} when the page links a custom theme style sheet.
    *
    * @return {@code true} if the page is drawn dark.
    */
   static boolean isShellDark(HttpServletRequest request, CustomThemesManager customThemesManager,
                              SecurityEngine securityEngine, boolean pageTheme)
   {
      Principal principal = request.getUserPrincipal() != null ?
         request.getUserPrincipal() : ThreadContext.getContextPrincipal();
      String orgId = ShellDarkMode.getPrincipalOrgId(principal);
      boolean themed = pageTheme || (principal != null && ShellDarkMode.isPortalThemed(
         customThemesManager, securityEngine.getSecurityProvider(), orgId));

      if(principal == null || XPrincipal.isAnonymous(principal)) {
         themed = themed || isLoginPageThemed(request, customThemesManager);
      }

      return ShellDarkMode.isServerPageDark(
         request, principal, orgId, ShellDarkMode.getLoginPageOrgId(request), themed);
   }

   /**
    * Checks the login page's theme for a request, as {@link LoginController#isCustomTheme} does:
    * on a multi-tenant host, the theme selected for the organization the host or path names,
    * pinned only when no principal is on the thread and no organization is current; otherwise the
    * theme selected for the current organization.
    *
    * @param request             the page request.
    * @param customThemesManager the custom themes manager.
    *
    * @return {@code true} if the login page links a custom theme style sheet.
    */
   public static boolean isLoginPageThemed(HttpServletRequest request,
                                           CustomThemesManager customThemesManager)
   {
      return LoginController.isCustomTheme(request, customThemesManager);
   }

   private final CustomThemesManager customThemesManager;
   private final SecurityEngine securityEngine;

   public static final String NO_COMPOSER_LICENSE = "no-composer-license";
   public static final String NO_COMPOSER_PERMISSION = "no-composer-permission";
   public static final String INVALID_LICENSE = "invalid-license";
   public static final String REMOTE_DEVELOPER_LICENSE = "remote-developer-license";
   public static final String SESSIONS_EXCEEDED = "sessions-exceeded";
   public static final String NAMED_USER_WITHOUT_SECURITY = "named-user-without-security";
   public static final String GOOGLE_USER_SIGN_UP_DENIED = "google-user-sign-up-denied";
   public static final String USER_INACTIVE = "user-inactive";
}
