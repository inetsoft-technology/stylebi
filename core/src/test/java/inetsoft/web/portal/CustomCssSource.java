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
package inetsoft.web.portal;

import inetsoft.sree.PropertiesEngine;
import inetsoft.sree.SreeEnv;
import inetsoft.util.DataSpace;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/**
 * The three places a site puts its Custom CSS (see
 * {@link inetsoft.sree.portal.PortalCustomCss}), for the tests of the pages and dashboards that must
 * be light with any one of them.
 */
public enum CustomCssSource {
   CUSTOM_CSS {
      @Override
      public void add() {
         SreeEnv.setProperty(CUSTOM_CSS_PROPERTY, "custom/site.css");
      }
   },
   ADDITIONAL_STYLES {
      @Override
      public void add() {
         SreeEnv.setProperty(STYLES_PROPERTY, "one.css,two.css");
      }
   },
   WEB_ASSETS {
      @Override
      public void add() {
         addFile("web-assets", "site.css");
      }
   };

   public static final String CUSTOM_CSS_PROPERTY = "portal.customCss";
   public static final String STYLES_PROPERTY = "portal.additional.styles";

   /** Adds this source only, for the whole site. */
   public abstract void add();

   /** Adds a file to the context's data space. */
   public static void addFile(String dir, String file) {
      try {
         DataSpace.getDataSpace().withOutputStream(
            dir, file, out -> out.write("/* test */".getBytes(StandardCharsets.UTF_8)));
      }
      catch(IOException e) {
         throw new UncheckedIOException(e);
      }
   }

   /** The name of an organization's own value of a property. */
   public static String orgProperty(String org, String property) {
      return PropertiesEngine.getOrgPropertyPrefix(org) + property;
   }

   /** Removes every source, with the values of the given organizations. */
   public static void removeAll(String... orgs) {
      for(String property : new String[] { CUSTOM_CSS_PROPERTY, STYLES_PROPERTY }) {
         SreeEnv.setProperty(property, null);

         for(String org : orgs) {
            SreeEnv.setProperty(orgProperty(org, property), null);
         }
      }

      DataSpace.getDataSpace().delete(null, "web-assets");
   }
}
