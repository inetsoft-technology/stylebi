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

import inetsoft.report.io.Builder;
import inetsoft.report.io.ExportType;
import inetsoft.sree.*;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.*;
import inetsoft.util.*;
import inetsoft.web.portal.ShellDarkMode;
import inetsoft.web.portal.model.PreferencesDialogModel;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.lang.SecurityException;
import java.security.Principal;
import java.util.*;

/**
 * Controller that provides a REST endpoint for the preferences dialog
 *
 * @since 12.3
 */
@RestController
public class PreferencesDialogController {
   /**
    * Creates a new instance of <tt>PreferencesDialogController</tt>.
    *
    * @param analyticRepository the analytic repository.
    */
   @Autowired
   public PreferencesDialogController(AnalyticRepository analyticRepository,
                                       SecurityEngine securityEngine,
                                       PortalThemesManager portalThemesManager,
                                       CustomThemesManager customThemesManager)
   {
      this.analyticRepository = analyticRepository;
      this.securityEngine = securityEngine;
      this.portalThemesManager = portalThemesManager;
      this.customThemesManager = customThemesManager;
   }

   @GetMapping("/api/portal/get-history-bar-status")
   public boolean getHistoryBarStatus(Principal principal) {
      Object userSetting = UserEnv.getProperty(principal, "historyBarEnable", null);

      // If the user does not manually set it in the Preference, the default value
      // in properties is used. If the user manually sets it, the value set by
      // the current user is used first.
      return userSetting != null ? Boolean.parseBoolean((String) userSetting)
         : SreeEnv.getBooleanProperty("portal.history.bar");
   }

   @GetMapping(value = "/api/portal/preferences-dialog-model")
   public PreferencesDialogModel getPreferencesDialogModel(
      Principal principal, HttpServletRequest request) throws Exception
   {
      checkAvailable(principal);

      PreferencesDialogModel model = new PreferencesDialogModel();

      if(ShellDarkMode.isBrowserChoice(principal)) {
         model.setEmailHidden(true);
      }
      else {
         setEmail(model, principal);
      }

      model.setChangePasswordAvailable(SUtil.canChangePWD(principal));
      model.setHistoryBarEnabled(this.getHistoryBarStatus(principal));

      // the shell appearance fields are filled only when the choice is offered, so a client
      // that is not offered it learns nothing new
      ShellAppearanceOffer offer = getShellAppearanceOffer(principal);

      if(offer.offered()) {
         model.setShellAppearanceVisible(true);
         model.setShellAppearanceLocked(ShellDarkMode.isLocked(offer.orgId()));
         model.setShellDefaultDark(ShellDarkMode.isDefaultDark(offer.orgId()));
         String choice = ShellDarkMode.getUserChoice(request, principal);
         model.setShellAppearance(choice == null ? SHELL_APPEARANCE_DEFAULT : choice);
      }

      return model;
   }

   @PostMapping(value = "/api/portal/preferences-dialog-model")
   public PreferencesDialogModel setPreferencesDialogModel(
      @RequestBody PreferencesDialogModel model, Principal principal,
      HttpServletRequest request, HttpServletResponse response)
   {
      // the resolved mode is the server's answer, never the client's
      model.setShellDark(null);
      checkAvailable(principal);
      // the guest with security off: no account, so no email, and the appearance is the browser's
      boolean browserChoice = ShellDarkMode.isBrowserChoice(principal);

      // a missing value is no change, an empty one clears the addresses
      if(model.getEmail() != null && !browserChoice) {
         String email = model.getEmail().trim();
         String[] emails = StringUtils.isEmpty(email) ? new String[0] : email.split(",");
         SecurityProvider provider = securityEngine.getSecurityProvider();
         IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
         EditableAuthenticationProvider eprovider =
            SUtil.getEditableAuthenticationProvider(provider, pId);
         User user = provider.getUser(pId);

         if(user instanceof FSUser fsUser && !Tool.equals(fsUser.getEmails(), emails)) {
            if(eprovider == null) {
               throw new MessageException("The authentication provider is not editable!");
            }

            fsUser.setEmails(emails);
            eprovider.setUser(user.getIdentityID(), fsUser);
         }
      }

      // a missing value is no change, UserEnv would remove the stored setting for a null
      if(model.isHistoryBarEnabled() != null) {
         UserEnv.setProperty(principal, "historyBarEnable", model.isHistoryBarEnabled() + "");
      }

      ShellAppearanceOffer offer = getShellAppearanceOffer(principal);

      // when the choice is not offered, nothing of it is written and no cookie is set
      if(offer.offered()) {
         String appearance = model.getShellAppearance();

         // a missing or unknown value is no change, and under the lock the choice is kept
         boolean changed = appearance != null && SHELL_APPEARANCES.contains(appearance) &&
            !ShellDarkMode.isLocked(offer.orgId());
         String choice = SHELL_APPEARANCE_DEFAULT.equals(appearance) ? null : appearance;
         ShellDarkMode.Resolution resolution;
         Cookie cookie;

         if(browserChoice) {
            cookie = changed ? ShellDarkMode.saveBrowserChoice(request, choice) : null;
            resolution = changed ? ShellDarkMode.resolveChoice(choice, offer.themed()) :
               ShellDarkMode.resolve(request, principal, offer.themed());
         }
         else {
            if(changed) {
               UserEnv.setProperty(principal, ShellDarkMode.USER_PREFERENCE, choice);
            }

            resolution = ShellDarkMode.resolve(principal, offer.themed());
            cookie = ShellDarkMode.getCookieUpdate(request, resolution);
         }

         if(cookie != null) {
            response.addCookie(cookie);
         }

         model.setShellDark(resolution.dark());
      }

      return model;
   }

   /**
    * Determines whether a user has the Preferences dialog: the site shows it, and the user is not
    * the guest of an installation with security on, whose settings would be every visitor's.
    *
    * @param themes    the portal themes manager.
    * @param principal the current user, or {@code null}.
    *
    * @return {@code true} if the dialog is available.
    */
   static boolean isAvailable(PortalThemesManager themes, Principal principal) {
      return themes.isButtonVisible(PortalThemesManager.PREFERENCES_BUTTON) &&
         !SUtil.isSecuredGuest(principal);
   }

   private void checkAvailable(Principal principal) {
      if(!isAvailable(portalThemesManager, principal)) {
         Catalog catalog = Catalog.getCatalog();
         throw new SecurityException(catalog.getString("em.common.security.no.permission",
                                                       catalog.getString("Preferences")));
      }
   }

   private void setEmail(PreferencesDialogModel model, Principal principal) {
      SecurityProvider provider = securityEngine.getSecurityProvider();
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
      User user = provider.getUser(pId);
      boolean editableUser = SUtil.isEditableUser(provider, pId);

      if(user instanceof FSUser) {
         FSUser fsUser = (FSUser) user;
         String[] emails = fsUser.getEmails();
         model.setEmail(emails == null ? null : StringUtils.join(emails, ","));
         model.setdisable(!editableUser);
      }
      else if(user != null) {
         String[] emails = user.getEmails();
         model.setEmail(emails == null ? null : StringUtils.join(emails, ","));
         model.setdisable(!editableUser);
      }
      else {
         String SSOName = IdentityID.getIdentityIDFromKey(principal.getName()).name; //SSO users email claim stored as name
         model.setEmail(SSOName);
         model.setdisable(true);
      }
   }

   /**
    * Determines whether the Preferences dialog offers the user the shell appearance choice, for
    * the user's organization and with the same theme check as the portal page.
    */
   private ShellAppearanceOffer getShellAppearanceOffer(Principal principal) {
      String orgId = ShellDarkMode.getPrincipalOrgId(principal);
      boolean themed = ShellDarkMode.isPortalThemed(
         customThemesManager, securityEngine.getSecurityProvider(), orgId);
      return new ShellAppearanceOffer(
         orgId, themed, ShellDarkMode.isAppearanceOffered(principal, orgId, themed));
   }

   private record ShellAppearanceOffer(String orgId, boolean themed, boolean offered) {
   }

   private boolean checkDashboardPermissionWithBC(AnalyticRepository engine,
      Principal principal, ResourceType type, String source, ResourceAction access) throws Exception
   {
      //maybe caused by BC
      return engine.checkPermission(principal, type, source, access) ||
         engine.checkPermission(principal, ResourceType.DASHBOARD, "*", access);

   }

   private List<Integer> getInvisibleFormats() {
      String globalSetting = SreeEnv.getProperty("export.menu.options");
      List<String> formatsList = Arrays.asList(Tool.split(globalSetting, ','));
      int[] formats = Builder.getSupportedExportTypes();
      List<Integer> invisibleFormats = new ArrayList<>();

      if(formatsList.size() > 0) {
         for(int format : formats) {
            ExportType type = Builder.getExportType(format);

            if(!formatsList.contains(type.getFormatOption())) {
               invisibleFormats.add(type.getFormatId());
            }
         }
      }

      return invisibleFormats;
   }

   private final AnalyticRepository analyticRepository;
   private final SecurityEngine securityEngine;
   private final PortalThemesManager portalThemesManager;
   private final CustomThemesManager customThemesManager;
   // the dialog's "use the organization default" value, which removes the stored choice
   private static final String SHELL_APPEARANCE_DEFAULT = "default";
   private static final Set<String> SHELL_APPEARANCES =
      Set.of(SHELL_APPEARANCE_DEFAULT, ShellDarkMode.LIGHT, ShellDarkMode.DARK);
   private static final String EMAIL_REGEX =
      "^[\\w\\d\\-_]+(\\.[\\w\\d\\-_]+)*@[\\w\\d\\-_]+(\\.[\\w\\d\\-_]+)*$";
}
