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
package inetsoft.sree.portal;

import inetsoft.sree.PropertiesEngine;
import inetsoft.sree.SreeEnv;
import inetsoft.util.ConfigurationContext;
import inetsoft.util.DataSpace;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The site's own style sheets, which the portal, composer and viewer pages link: the
 * {@code portal.customCss} property, the {@code portal.additional.styles} property and the
 * {@code .css} files in the {@code web-assets} folder of the data space. The page links what
 * {@link #getContent} returns and the shell's dark mode asks {@link #isPresent}, so what is detected
 * is what is linked. What the style sheets change is not inspected.
 */
@Service
@Lazy
public class PortalCustomCss {
   public static PortalCustomCss getInstance() {
      return ConfigurationContext.getContext().getSpringBean(PortalCustomCss.class);
   }

   public PortalCustomCss(DataSpace dataSpace) {
      this.dataSpace = dataSpace;
   }

   /**
    * Records whether the {@code web-assets} folder exists. Called when the page controller is
    * created: a folder that is created later is not linked, so not detected either, until a restart.
    * Before the first call the folder is looked up each time.
    */
   public void recordWebAssets() {
      webAssetsExist = dataSpace.isDirectory(WEB_ASSETS);
   }

   /**
    * Gets what the page links for the organization of the thread's principal, or for the site if
    * there is none.
    */
   public Content getContent() {
      return new Content(getCustomCss(SreeEnv::getProperty), getStyles(SreeEnv::getProperty),
                         getWebAssets());
   }

   /**
    * Determines whether there is a custom style sheet for the organization of the thread's
    * principal, or for the site if there is none.
    */
   public boolean isPresent() {
      return isPresent(SreeEnv::getProperty);
   }

   /**
    * As {@link #isPresent()} for an explicit organization, falling back to the site value. Used
    * where no principal is on the thread.
    *
    * @param orgId the organization ID, or {@code null} to use the site value.
    */
   public boolean isPresent(String orgId) {
      return isPresent(name -> getOrgProperty(orgId, name));
   }

   private boolean isPresent(Function<String, String> properties) {
      return isPresent(getCustomCss(properties), getStyles(properties), this::getWebAssets);
   }

   // the folder is only listed when the properties don't decide
   private static boolean isPresent(String customCss, List<String> styles,
                                    Supplier<List<String>> webAssets)
   {
      return customCss != null || !styles.isEmpty() ||
         webAssets.get().stream().anyMatch(PortalCustomCss::isStyleSheet);
   }

   /**
    * Splits a comma-separated list of links.
    *
    * @param property the property value, or {@code null}.
    *
    * @return the trimmed entries that are not blank.
    */
   public static List<String> getEntries(String property) {
      return property == null ? List.of() : Arrays.stream(property.split(","))
         .map(String::trim)
         .filter(entry -> !entry.isEmpty())
         .toList();
   }

   /**
    * Determines whether a file in the {@code web-assets} folder is linked as a style sheet.
    */
   public static boolean isStyleSheet(String path) {
      return path.toLowerCase().endsWith(".css");
   }

   private static String getCustomCss(Function<String, String> properties) {
      String value = properties.apply("portal.customCss");
      return value == null || value.isBlank() ? null : value;
   }

   private static List<String> getStyles(Function<String, String> properties) {
      return getEntries(properties.apply("portal.additional.styles"));
   }

   private static String getOrgProperty(String orgId, String name) {
      String value = orgId == null ? null : SreeEnv.getProperty(
         PropertiesEngine.getOrgPropertyPrefix(orgId) + name, false, false);
      // a blank value of the organization hides the site's, as in the organization scoped lookup
      return value != null ? value : SreeEnv.getProperty(name, false, false);
   }

   private List<String> getWebAssets() {
      Boolean recorded = webAssetsExist;
      List<String> files = new ArrayList<>();

      if(recorded != null ? recorded : dataSpace.isDirectory(WEB_ASSETS)) {
         addWebAssets(WEB_ASSETS, files);
      }

      return files;
   }

   private void addWebAssets(String dir, List<String> files) {
      for(String file : dataSpace.list(dir)) {
         String path = dir + "/" + file; // NOSONAR

         if(dataSpace.isDirectory(path)) {
            addWebAssets(path, files);
         }
         else {
            files.add(path.substring(WEB_ASSETS.length() + 1));
         }
      }
   }

   private final DataSpace dataSpace;
   private volatile Boolean webAssetsExist;
   private static final String WEB_ASSETS = "web-assets";

   /**
    * What the page links.
    *
    * @param customCss the {@code portal.customCss} property, {@code null} if it is blank.
    * @param styles    the entries of the {@code portal.additional.styles} property.
    * @param webAssets all files in the {@code web-assets} folder, at any depth and of any type, with
    *                  their path in the folder.
    */
   public record Content(String customCss, List<String> styles, List<String> webAssets) {
      /**
       * @return {@code true} if there is a custom style sheet.
       */
      public boolean isPresent() {
         return PortalCustomCss.isPresent(customCss, styles, () -> webAssets);
      }
   }
}
