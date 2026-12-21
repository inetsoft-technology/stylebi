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
package inetsoft.web.admin.presentation;

import inetsoft.sree.PropertiesEngine;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.portal.FontFaceModel;
import inetsoft.sree.portal.PortalThemesManager;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.uql.viewsheet.internal.VSDensityDefaults;
import inetsoft.util.*;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.util.css.CSSDictionary;
import inetsoft.web.admin.model.FileData;
import inetsoft.web.admin.presentation.model.*;
import inetsoft.web.notifications.NotificationService;
import inetsoft.web.portal.ShellDarkMode;
import inetsoft.web.viewsheet.Audited;
import org.apache.commons.io.IOUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class LookAndFeelService {
   /**
    * Method for getting the model dedicated to the look-and-feel of Portal
    *
    * @return LookAndFeelSettingsModel
    */
   public LookAndFeelSettingsModel getModel(Principal principal, boolean globalProperty) {
      final PortalThemesManager manager = portalThemesManager;
      manager.loadThemes(); // to get past change listener bug
      final String orgID = OrganizationManager.getInstance().getCurrentOrgID();

      boolean asc = "Ascending".equals(SreeEnv.getProperty("repository.tree.sort", false, !globalProperty));
      boolean modernVisualization = SreeEnv.getBooleanProperty("viewsheet.modernVisualization", false, !globalProperty);
      String visualizationDensity = SreeEnv.getProperty("viewsheet.density", false, !globalProperty);
      boolean darkMode = SreeEnv.getBooleanProperty("viewsheet.darkMode", false, !globalProperty);
      String shellDefaultAppearance;
      String shellAllowUsersChoose;

      if(globalProperty) {
         ShellSiteSettings site = getShellSiteSettings();
         shellDefaultAppearance = site.defaultAppearance();
         shellAllowUsersChoose = site.allowUsersChoose();
      }
      else {
         shellDefaultAppearance = hasOrgValue(orgID, ShellDarkMode.PROPERTY) ?
            (ShellDarkMode.isDefaultDark(orgID) ? ShellDarkMode.DARK : ShellDarkMode.LIGHT) : SHELL_SITE;
         shellAllowUsersChoose = hasOrgValue(orgID, ShellDarkMode.LOCK_PROPERTY) ?
            (ShellDarkMode.isLocked(orgID) ? SHELL_NO : SHELL_YES) : SHELL_SITE;
      }

      if(visualizationDensity == null || visualizationDensity.isEmpty()) {
         visualizationDensity = "compact";
      }
      boolean repositoryTree = manager.getReportListType() == 0;
      boolean expand = manager.isAutoExpand();
      boolean defaultLogo = !manager.hasCustomLogo(globalProperty ? null : orgID);
      boolean defaultFavicon = !manager.isFaviconStyle();
      boolean defaultViewsheet = !manager.getCSSStyle(); // method returns true for custom
      boolean defaultFont = !manager.getFontStyle(); // method returns true for custom

      String logo = "";
      String favicon = "";
      String viewsheet = "";
      List<String> userfonts = new ArrayList<>();
      List<FontFaceModel> fontFaces = new ArrayList<>();

      if(globalProperty) {
         if(!defaultViewsheet) {
            viewsheet = manager.getCSSFile();
         }

         if(!defaultLogo) {
            logo = manager.getLogo();
         }

         if(!defaultFavicon) {
            favicon = manager.getFavicon();
         }
      }
      else {
         viewsheet = manager.getCssEntries().get(orgID);
         defaultViewsheet = viewsheet == null;

         if(defaultViewsheet) {
            viewsheet = "";
         }

         //getLogoEntry
         logo = manager.getLogoEntries().get(orgID);
         defaultLogo = logo == null;

         if(defaultLogo) {
            logo = "";
         }

         //getFaviconEntry
         favicon = manager.getFaviconEntries().get(orgID);
         defaultFavicon = favicon == null;

         if(defaultFavicon) {
            favicon = "";
         }
      }

      if(!defaultFont) {
         userfonts = manager.getUserFonts();
         fontFaces = manager.getUserFontFaces();
      }

      // an org-scoped read must not expose other organizations' entries
      final Map<String, String> cssEntries = globalProperty ? manager.getCssEntries() :
         defaultViewsheet ? Collections.emptyMap() : Collections.singletonMap(orgID, viewsheet);

      return LookAndFeelSettingsModel
         .builder()
         .ascending(asc)
         .repositoryTree(repositoryTree)
         .expand(expand)
         .defaultLogo(defaultLogo)
         .logoName(logo)
         .defaultFavicon(defaultFavicon)
         .faviconName(favicon)
         .defaultViewsheet(defaultViewsheet)
         .viewsheetName(viewsheet)
         .defaultFont(defaultFont)
         .userFonts(userfonts)
         .fontFaces(fontFaces)
         .viewsheetCSSEntries(
            cssEntries.entrySet().stream()
               .map(this::createViewsheetCSSEntry)
               .collect(Collectors.toList())
         )
         .vsEnabled(true)
         .modernVisualization(modernVisualization)
         .darkMode(darkMode)
         .visualizationDensity(visualizationDensity)
         .shellDefaultAppearance(shellDefaultAppearance)
         .shellAllowUsersChoose(shellAllowUsersChoose)
         .build();
   }

   /**
    * The site values of the portal and composer appearance.
    *
    * @param defaultAppearance {@code "light"} or {@code "dark"}.
    * @param allowUsersChoose  {@code "yes"} or {@code "no"}.
    */
   public record ShellSiteSettings(String defaultAppearance, String allowUsersChoose) {
   }

   /**
    * Gets the site values of the portal and composer appearance, which an organization without a
    * value of its own follows.
    */
   public ShellSiteSettings getShellSiteSettings() {
      return new ShellSiteSettings(
         ShellDarkMode.isDefaultDark(null) ? ShellDarkMode.DARK : ShellDarkMode.LIGHT,
         ShellDarkMode.isLocked(null) ? SHELL_NO : SHELL_YES);
   }

   /**
    * Determines whether the organization has a value of its own for a shell property, read the way
    * {@link ShellDarkMode} reads it before falling back to the site value.
    */
   private static boolean hasOrgValue(String orgID, String property) {
      return orgID != null && SreeEnv.getProperty(
         PropertiesEngine.getOrgPropertyPrefix(orgID) + property, false, false) != null;
   }

   /**
    * Refuses a portal appearance or lock value the save can't store, before anything is written:
    * a value outside its set, "site" at global scope, where there is nothing to fall back to, or
    * "site" at organization scope with no current organization, whose value it would remove.
    */
   private static void validateShellFields(LookAndFeelSettingsModel model, boolean globalSettings) {
      validateShellField("shellDefaultAppearance", model.shellDefaultAppearance(),
                         ShellDarkMode.LIGHT, ShellDarkMode.DARK, globalSettings);
      validateShellField("shellAllowUsersChoose", model.shellAllowUsersChoose(),
                         SHELL_YES, SHELL_NO, globalSettings);

      if(!globalSettings && (SHELL_SITE.equals(model.shellDefaultAppearance()) ||
         SHELL_SITE.equals(model.shellAllowUsersChoose())) &&
         OrganizationManager.getInstance().getCurrentOrgID() == null)
      {
         throw new MessageException(
            "Cannot apply \"site\" to the portal appearance: there is no current organization");
      }
   }

   /**
    * Gets the stored key of the current organization's own value of a shell property, the key
    * {@link #getModel} and {@link #hasOrgValue} read, or {@code null} with no current organization.
    * The organization comes from {@link OrganizationManager}, never from the thread's principal:
    * a scoped remove falls back to the bare site key when the thread has no principal, so the two
    * shell keys are always removed by this exact key at organization scope.
    */
   private static String getOrgShellKey(String property) {
      final String orgID = OrganizationManager.getInstance().getCurrentOrgID();
      return orgID == null ? null : PropertiesEngine.getOrgPropertyPrefix(orgID) + property;
   }

   /**
    * Removes the current organization's own value of a shell property, so the organization follows
    * the site again. With no current organization nothing is removed, so the site value is never
    * touched.
    */
   private static void removeOrgShellValue(String property) {
      final String key = getOrgShellKey(property);

      if(key == null) {
         LOG.warn("No current organization, {} is not removed", property);
         return;
      }

      SreeEnv.remove(key);
   }

   private static void validateShellField(String field, String value, String falseValue,
                                          String trueValue, boolean globalSettings)
   {
      if(value == null || falseValue.equals(value) || trueValue.equals(value) ||
         !globalSettings && SHELL_SITE.equals(value))
      {
         return;
      }

      throw new MessageException(
         "Invalid " + field + " \"" + value + "\": expected " + (globalSettings ? "" : "\"site\", ") +
         "\"" + falseValue + "\" or \"" + trueValue + "\"");
   }

   /**
    * Writes a validated portal appearance or lock value in the save's scope: {@code null} writes
    * nothing, "site" (organization scope only) removes the organization's own value.
    */
   private static void applyShellField(String property, String value, String trueValue,
                                       boolean globalSettings)
   {
      if(value == null) {
         return;
      }

      if(SHELL_SITE.equals(value)) {
         removeOrgShellValue(property);
      }
      else {
         SreeEnv.setProperty(property, Boolean.toString(trueValue.equals(value)), !globalSettings);
      }
   }

   private ViewsheetCSSEntry createViewsheetCSSEntry(Map.Entry<String, String> entry) {
      return ViewsheetCSSEntry.builder()
         .identityName(entry.getKey())
         .fileName(entry.getValue())
         .build();
   }

   /**
    * Method for setting the look-and-feel of Portal
    */
   @Audited(
      actionName = ActionRecord.ACTION_NAME_EDIT,
      objectName = "Presentation-Look and Feel",
      objectType = ActionRecord.OBJECT_TYPE_EMPROPERTY
   )
   public void setModel(LookAndFeelSettingsModel model, Principal principal, boolean globalSettings) throws Exception {
      // refuse a bad value before anything is written, so a save is never half applied
      validateShellFields(model, globalSettings);
      // read, modify and save atomically, see PortalThemesManager.update(); the logo, favicon
      // and css helpers read and change the manager too, so they run inside the update
      portalThemesManager.updateChecked(
         manager -> applyModel(manager, model, principal, globalSettings));
      SreeEnv.save();
   }

   private void applyModel(PortalThemesManager manager, LookAndFeelSettingsModel model,
                           Principal principal, boolean globalSettings) throws Exception
   {
      String sort = model.ascending() ? "Ascending" : "Descending";
      int repoTree = model.repositoryTree() ? 0 : 1;

      SreeEnv.setProperty("repository.tree.sort", sort, !globalSettings);

      SreeEnv.setProperty("viewsheet.modernVisualization",
                          Boolean.toString(model.modernVisualization()), !globalSettings);
      SreeEnv.setProperty("viewsheet.density",
                          VSDensityDefaults.normalizeMode(model.visualizationDensity()), !globalSettings);
      SreeEnv.setProperty("viewsheet.darkMode",
                          Boolean.toString(model.darkMode()), !globalSettings);
      applyShellField(ShellDarkMode.PROPERTY, model.shellDefaultAppearance(), ShellDarkMode.DARK,
                      globalSettings);
      applyShellField(ShellDarkMode.LOCK_PROPERTY, model.shellAllowUsersChoose(), SHELL_NO,
                      globalSettings);
      // the report list type, auto expand, user format file and user fonts are global, so
      // they may only be changed by a global save
      if(globalSettings) {
         manager.setReportListType(repoTree);
         manager.setAutoExpand(model.expand());
      }

      String dir = "portal";

      final boolean defaultViewsheet = model.defaultViewsheet();
      final boolean defaultLogo = model.defaultLogo();
      final boolean defaultFavicon = model.defaultFavicon();

      if(globalSettings) {
         manager.setCSSStyle(!defaultViewsheet);
         manager.setLogoStyle(!defaultLogo);
         manager.setFaviconStyle(!defaultFavicon);
      }

      if(globalSettings && model.userformatFile() != null &&
         model.userformatFile().content() != null)
      {
         InputStream in = new ByteArrayInputStream(Base64.getDecoder().decode(model.userformatFile().content()));
         ActionRecord actionRecord = SUtil.getActionRecord(principal, ActionRecord.ACTION_NAME_CREATE,
                                                           "userformat.xml", ActionRecord.OBJECT_TYPE_FILE);

         try {
            dataSpace.withOutputStream(null, "userformat.xml", out -> Tool.fileCopy(in, out));
         }
         catch(Exception e) {
            LOG.error("Error saving file: " + e);
            actionRecord.setActionError("Error saving file.");
            actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         }

         Audit.getInstance().auditAction(actionRecord, principal);
      }

      if(!defaultViewsheet && model.viewsheetFile() != null &&
         model.viewsheetFile().content() != null)
      {
         setViewsheet(model.viewsheetFile(), dataSpace, dir, principal, globalSettings);
      }
      else if(defaultViewsheet) {
         setViewsheet(null, dataSpace, dir, principal, globalSettings);
      }

      if(!defaultLogo && model.logoFile() != null &&
         model.logoFile().content() != null)
      {
         setLogo(model.logoFile(), dataSpace, dir, principal, globalSettings);
      }
      else if(defaultLogo) {
         setLogo(null, dataSpace, dir, principal, globalSettings);
      }

      if(!defaultFavicon && model.faviconFile() != null &&
         model.faviconFile().content() != null)
      {
         setFavicon(model.faviconFile(), dataSpace, dir, principal, globalSettings);
      }
      else if(defaultFavicon) {
         setFavicon(null, dataSpace, dir, principal, globalSettings);
      }

      // need to reset here so new entries can be rebuilt over any existing ones
      // e.g. user scope file removed, global scope file already exists
      CSSDictionary.resetDictionaryCache();

      if(globalSettings) {
         updateFonts(
            model.userFonts(), model.fontFaces(), model.deleteFontFaces(), model.newFontFaces(),
            model.defaultFont(), dataSpace, principal);
      }
   }

   /**
    * Method for setting the look-and-feel of Portal
    */
   @Audited(
      actionName = ActionRecord.ACTION_NAME_EDIT,
      objectName = "Presentation-Look and Feel",
      objectType = ActionRecord.OBJECT_TYPE_EMPROPERTY
   )
   public void resetSettings(Principal principal, boolean globalSettings) throws Exception {
      portalThemesManager.updateChecked(manager -> applyReset(manager, principal, globalSettings));
      SreeEnv.save();
   }

   private void applyReset(PortalThemesManager manager, Principal principal,
                           boolean globalSettings) throws Exception
   {
      // setModel() writes the sort org-scoped for an org admin, so reset it in that scope too;
      // an org-scoped reset removes the org value so the org falls back to the global one
      SreeEnv.resetProperty("repository.tree.sort", !globalSettings);
      // the same for the portal appearance and its lock: an org reset removes the org's own
      // values, a global reset returns the site values to their defaults
      if(globalSettings) {
         SreeEnv.resetProperty(ShellDarkMode.PROPERTY, false);
         SreeEnv.resetProperty(ShellDarkMode.LOCK_PROPERTY, false);
      }
      else {
         removeOrgShellValue(ShellDarkMode.PROPERTY);
         removeOrgShellValue(ShellDarkMode.LOCK_PROPERTY);
      }

      if(globalSettings) {
         int repoTree = 0;

         manager.setReportListType(repoTree);
         manager.setAutoExpand(false);
         manager.setLogoStyle(false);
         manager.setFaviconStyle(false);
         manager.setCSSStyle(false);
      }

      String dir = "portal";
      setViewsheet(null, dataSpace, dir, principal, globalSettings);
      setLogo(null, dataSpace, dir, principal, globalSettings);
      setFavicon(null, dataSpace, dir, principal, globalSettings);

      if(globalSettings) {
         // need to reset here so new entries can be rebuilt over any existing ones
         // e.g. user scope file removed, global scope file already exists
         CSSDictionary.resetDictionaryCache();

         updateFonts(
            Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(),
            true, dataSpace, principal);
         resetUserFormatFile();
      }
      else {
         CSSDictionary.resetDictionaryCache();
      }
   }

   private void resetUserFormatFile() {
      String home = ConfigurationContext.getContext().getHome();

      if(home == null) {
         return;
      }

      DataSpace space;

      try {
         space = dataSpace;
      }
      catch(Exception ex) {
         LOG.error("Failed to get dataspace", ex);
         return;
      }

      String file = "userformat.xml";

      try(InputStream fis = ExtendedDecimalFormat.class.getResourceAsStream(file)) {
         if(fis != null) {
            space.withOutputStream(home, file, out -> IOUtils.copy(fis, out));
         }
      }
      catch(Throwable ex) {
         LOG.error("Failed to write user format file", ex);
      }
   }

   private void updateFonts(List<String> userFonts, List<FontFaceModel> fontFaces, List<FontFaceModel> deletedFontFaces,
                            List<UserFontModel> newFontFaces, boolean defaultFont, DataSpace space, Principal principal)
      throws Exception
   {
      PortalThemesManager ptm = portalThemesManager;
      String fontPath = SreeEnv.getProperty("sree.home") + "/portal/font";

      if(defaultFont || userFonts.isEmpty()) {
         final List<String> fontFileNamePrefixesToDelete = ptm.getUserFontFaces().stream()
            .map(FontFaceModel::getFileNamePrefix)
            .collect(Collectors.toList());
         deleteFontFiles(fontFileNamePrefixesToDelete, fontPath, space);

         ptm.setUserFontFaces(Collections.emptyMap());
         ptm.setFontStyle(false);
      }
      else {
         if(deletedFontFaces != null && !deletedFontFaces.isEmpty()) {
            final List<String> deletedFontFacePaths = deletedFontFaces.stream()
               .map(FontFaceModel::getFileNamePrefix)
               .collect(Collectors.toList());
            deleteFontFiles(deletedFontFacePaths, fontPath, space);
         }

         if(newFontFaces != null && !newFontFaces.isEmpty()) {
            for(UserFontModel newFontFace : newFontFaces) {
               saveFontFaceFiles(newFontFace, fontPath, space, principal);
            }
         }

         for(String userFont : userFonts) {
            List<FontFaceModel> matchingFontFaces = fontFaces.stream().filter(f -> f.fontName().equals(userFont))
               .collect(Collectors.toList());
            writeFontCSS(userFont, matchingFontFaces, fontPath, space);
         }

         if(!Tool.equals(userFonts, ptm.getUserFonts())) {
            notificationService.sendNotification(
               Catalog.getCatalog().getString("user.fontsChanged"));
         }

         final Map<String, List<FontFaceModel>> fontFaceMap = new LinkedHashMap<>();

         for(FontFaceModel fontFace : fontFaces) {
            fontFaceMap.computeIfAbsent(fontFace.fontName(), k -> new ArrayList<>()).add(fontFace);
         }

         ptm.setUserFontFaces(fontFaceMap);
         ptm.setFontStyle(true);
      }
   }

   private void deleteFontFiles(List<String> fontNames, String fontPath, DataSpace space) {
      if(fontNames == null || fontNames.isEmpty()) {
         return;
      }

      for(String fontName : fontNames) {
         fontName = requireSafeFileName(fontName);

         if(space.exists(fontPath, fontName + ".ttf")) {
            space.delete(fontPath, fontName + ".ttf");
         }

         if(space.exists(fontPath, fontName + ".eot")) {
            space.delete(fontPath, fontName + ".eot");
         }

         if(space.exists(fontPath, fontName + ".woff")) {
            space.delete(fontPath, fontName + ".woff");
         }

         if(space.exists(fontPath, fontName + ".svg")) {
            space.delete(fontPath, fontName + ".svg");
         }

         if(fontName.contains("^")) {
            fontName = fontName.substring(0, fontName.indexOf("^"));
         }

         if(space.exists(fontPath, fontName + ".css")) {
            space.delete(fontPath, fontName + ".css");
         }
      }
   }

   private void saveFontFaceFiles(UserFontModel fontFaceModel, String fontPath, DataSpace space, Principal principal)
      throws Exception
   {
      final String fileName = requireSafeFileName(fontFaceModel.getFileNamePrefix());
      deleteFontFiles(Collections.singletonList(fileName), fontPath, space);

      Base64.Decoder decoder = Base64.getDecoder();

      String ttf = fileName + ".ttf";
      byte[] fontData = decoder.decode(fontFaceModel.ttf().content());
      writeStyleFile(fontData, space, fontPath, ttf, principal);

      String eot = null;
      String woff = null;
      String svg = null;

      if(fontFaceModel.eot() != null) {
         eot = fileName + ".eot";
         fontData = decoder.decode(Objects.requireNonNull(fontFaceModel.eot()).content());
         writeStyleFile(fontData, space, fontPath, eot, principal);
      }

      if(fontFaceModel.woff() != null) {
         woff = fileName + ".woff";
         fontData = decoder.decode(Objects.requireNonNull(fontFaceModel.woff()).content());
         writeStyleFile(fontData, space, fontPath, woff, principal);
      }

      if(fontFaceModel.svg() != null) {
         svg = fileName + ".svg";
         fontData = decoder.decode(Objects.requireNonNull(fontFaceModel.svg()).content());
         writeStyleFile(fontData, space, fontPath, svg, principal);
      }
   }

   private void writeFontCSS(String family, List<FontFaceModel> fontFaces, String dir, DataSpace space)
      throws IOException
   {
      final String file = requireSafeFileName(family) + ".css";

      try(DataSpace.Transaction tx = space.beginTransaction();
          OutputStream output = tx.newStream(dir, file))
      {
         PrintWriter pw = new PrintWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
         String path = "../portal/font";

         for(FontFaceModel fontFace : fontFaces) {
            final String fileNamePrefix = fontFace.getFileNamePrefix();

            pw.println("@font-face {");
            pw.format("  font-family: %s;%n", family);
            final String eot = fileNamePrefix + ".eot";

            if(space.exists(dir, eot)) {
               pw.format("  src: url('%s/%s?jbj2y');%n", path, eot);
            }

            List<String> urls = new ArrayList<>();

            if(space.exists(dir, eot)) {
               urls.add(String.format(
                  "url('%s/%s?jbj21y#iefix') format('embedded-opentype')", path, eot));
            }

            final String ttf = fileNamePrefix + ".ttf";

            if(space.exists(dir, ttf)) {
               urls.add(String.format("url('%s/%s?jbj21y') format('truetype')", path, ttf));
            }

            final String woff = fileNamePrefix + ".woff";

            if(space.exists(dir, woff)) {
               urls.add(String.format("url('%s/%s?jbj21y') format('woff')", path, woff));
            }

            final String svg = fileNamePrefix + ".svg";

            if(space.exists(dir, svg)) {
               urls.add(String.format("url('%s/%s?jbj21y#%s') format('svg')", path, svg, family));
            }

            pw.format("  src: %s;%n", String.join(",\n    ", urls));
            final String fontWeight = fontFace.fontWeight();

            if(fontWeight != null && !fontWeight.isEmpty()) {
               pw.format("  font-weight: %s;%n", fontWeight);
            }

            final String fontStyle = fontFace.fontStyle();

            if(fontStyle != null && !fontStyle.isEmpty()) {
               pw.format("  font-style: %s;%n", fontStyle);
            }

            pw.format("}%n");
            pw.flush();
         }

         tx.commit();
      }
   }

   /**
    * Rejects a caller-supplied file name that contains a path separator, a ".." traversal
    * segment, or a NUL byte, since none of these are valid in a CSS/logo/favicon/font file name.
    */
   private static String requireSafeFileName(String name) {
      if(name == null || name.isEmpty() || name.contains("/") || name.contains("\\") ||
         name.contains("..") || name.contains("\0"))
      {
         throw new IllegalArgumentException("Invalid file name: " + name);
      }

      return name;
   }

   private void setLogo(FileData logo, DataSpace space, String directory, Principal principal, boolean globalSettings) throws Exception {
      final PortalThemesManager manager = portalThemesManager;
      final String orgID = OrganizationManager.getInstance().getCurrentOrgID();

      if(logo == null) { // in the case that the logo file does not exist, clear logo
         if(globalSettings) {
            manager.setLogo(null);
         }
         else {
            final String file = manager.getLogoEntries().get(orgID);

            if(file != null) {
               manager.removeLogoEntry(orgID);
               // the entry is stored as a full path (see addLogoEntry below), so it must not
               // be resolved against directory again or it would become portal/portal/<org>/...
               space.delete(null, file);
            }
         }
      }
      else {
         byte[] logoData = Base64.getDecoder().decode(logo.content());
         int dotIndex = requireSafeFileName(logo.name()).lastIndexOf(".");
         String logoName = "logo" + (dotIndex >= 0 ? logo.name().substring(dotIndex) : ".gif");
         InputStream in = new ByteArrayInputStream(logoData);

         if(globalSettings) {
            try {
               space.withOutputStream(directory, logoName, out -> Tool.copyTo(in, out));
            }
            catch(Throwable ex) {
               throw new Exception("Failed to write logo", ex);
            }

            writeStyleFile(logoData, space, directory, logoName, principal);
            manager.setLogo(directory + "/" + logoName);
         }
         else {
            directory += "/" + orgID;

            try {
               space.withOutputStream(directory, logoName, out -> Tool.copyTo(in, out));
            }
            catch(Throwable ex) {
               throw new Exception("Failed to write logo", ex);
            }

            writeStyleFile(logoData, space, directory, logoName, principal);
            manager.addLogoEntry(orgID, directory + "/" + logoName);
         }
      }
   }

   private void setFavicon(FileData favi, DataSpace space, String directory, Principal principal, boolean globalSettings) throws Exception {
      final PortalThemesManager manager = portalThemesManager;
      final String orgID = OrganizationManager.getInstance().getCurrentOrgID();

      if(favi != null) {
         byte[] faviData = Base64.getDecoder().decode(favi.content());
         int dotIndex = requireSafeFileName(favi.name()).lastIndexOf(".");
         String faviconName = "favicon" + (dotIndex >= 0 ? favi.name().substring(dotIndex) : ".gif");
         InputStream in = new ByteArrayInputStream(faviData);

         if(globalSettings) {
            try {
               space.withOutputStream(directory, faviconName, out -> Tool.copyTo(in, out));
            }
            catch(Throwable ex) {
               throw new Exception("Failed to write icon", ex);
            }

            writeStyleFile(faviData, space, directory, faviconName, principal);
            manager.setFavicon(directory + "/" + faviconName);
         }
         else {
            directory += "/" + orgID;

            try {
               space.withOutputStream(directory, faviconName, out -> Tool.copyTo(in, out));
            }
            catch(Throwable ex) {
               throw new Exception("Failed to write logo", ex);
            }

            writeStyleFile(faviData, space, directory, faviconName, principal);
            manager.addFaviconEntry(orgID, directory + "/" + faviconName);
         }
      }
      else { // in the case that the favicon file does not exist, we go back to default favicon style
         if(globalSettings) {
            manager.setFavicon(null);
         }
         else {
            final String file = manager.getFaviconEntries().get(orgID);

            if(file != null) {
               manager.removeFaviconEntry(orgID);
               // the entry is stored as a full path (see addFaviconEntry above), so it must not
               // be resolved against directory again or it would become portal/portal/<org>/...
               space.delete(null, file);
            }
         }
      }
   }

   private void setViewsheet(FileData vs, DataSpace space, String directory, Principal principal, boolean globalSettings) throws Exception {
      PortalThemesManager manager = portalThemesManager;
      String cssName = "format.css";
      byte[] cssData;

      if(vs != null) {
         cssData = Base64.getDecoder().decode(vs.content());
      }
      else { // in the case that the css file does not exist, we go back to default css style
         cssData = new byte[0];
      }

      if(globalSettings) {
         writeStyleFile(cssData, space, directory, cssName, principal);
         manager.setCSSFile(directory + "/" + cssName);
      }
      else {
         final String orgID = OrganizationManager.getInstance().getCurrentOrgID();

         if(vs != null) {
            cssName = requireSafeFileName(vs.name());
            directory += "/" + orgID;
            writeStyleFile(cssData, space, directory, cssName, principal);
            CSSDictionary.parseCSSFile(cssName, cssData);
            manager.addCSSEntry(orgID, orgID + "/" + cssName);
         }
         else {
            final String file = manager.getCssEntries().get(orgID);

            if(file != null) {
               manager.removeCSSEntry(orgID);
               space.delete(directory, file);
            }
         }
      }
   }

   private void writeStyleFile(byte[] data, DataSpace space, String directory, String fileName, Principal principal)
      throws Exception
   {
      ActionRecord actionRecord = SUtil.getActionRecord(principal, ActionRecord.ACTION_NAME_CREATE,
                                                        directory + "/" + fileName, ActionRecord.OBJECT_TYPE_FILE);
      InputStream in = new ByteArrayInputStream(data);

      try {
         space.withOutputStream(directory, fileName, out -> Tool.copyTo(in, out));
      }
      catch(Throwable ex) {
         actionRecord.setActionError("Failed to write style file.");
         actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         throw new Exception("Failed to write style file: " + fileName, ex);
      }
      finally {
         Audit.getInstance().auditAction(actionRecord, principal);
      }
   }

   @Autowired
   private NotificationService notificationService;
   @Autowired
   private PortalThemesManager portalThemesManager;
   @Autowired
   private DataSpace dataSpace;

   private static final Logger LOG = LoggerFactory.getLogger(LookAndFeelService.class);
   private static final String SHELL_SITE = "site";
   private static final String SHELL_YES = "yes";
   private static final String SHELL_NO = "no";
}
