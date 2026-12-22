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
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.*;
import inetsoft.util.*;
import inetsoft.web.portal.model.PreferencesDialogModel;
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
                                       PortalThemesManager portalThemesManager)
   {
      this.analyticRepository = analyticRepository;
      this.securityEngine = securityEngine;
      this.portalThemesManager = portalThemesManager;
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
      Principal principal) throws Exception
   {
      if(!portalThemesManager.isButtonVisible(PortalThemesManager.PREFERENCES_BUTTON)) {
         Catalog catalog = Catalog.getCatalog();
         throw new SecurityException(catalog.getString("em.common.security.no.permission",
                                                       catalog.getString("Preferences")));
      }

      PreferencesDialogModel model = new PreferencesDialogModel();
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

      model.setChangePasswordAvailable(SUtil.canChangePWD(principal));
      model.setHistoryBarEnabled(this.getHistoryBarStatus(principal));
      return model;
   }

   @PostMapping(value = "/api/portal/preferences-dialog-model")
   public PreferencesDialogModel setPreferencesDialogModel(
      @RequestBody PreferencesDialogModel model, Principal principal)
   {
      if(!portalThemesManager.isButtonVisible(PortalThemesManager.PREFERENCES_BUTTON)) {
         Catalog catalog = Catalog.getCatalog();
         throw new SecurityException(catalog.getString("em.common.security.no.permission",
                                                       catalog.getString("Preferences")));
      }

      // a missing value is no change, an empty one clears the addresses
      if(model.getEmail() != null) {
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

      return model;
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
   private static final String EMAIL_REGEX =
      "^[\\w\\d\\-_]+(\\.[\\w\\d\\-_]+)*@[\\w\\d\\-_]+(\\.[\\w\\d\\-_]+)*$";
}
