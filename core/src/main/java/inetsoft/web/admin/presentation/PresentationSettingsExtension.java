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
package inetsoft.web.admin.presentation;

import inetsoft.util.ConfigurationContext;

import java.util.Map;

/**
 * Adds settings to the AI Integration section of the Enterprise Manager Presentation page. The
 * section model carries the extension's settings as extra top-level properties next to its own.
 */
public interface PresentationSettingsExtension {
   /**
    * Reads the extension's settings.
    *
    * @return the settings by property name, never null. A value may be null.
    */
   Map<String, Object> read();

   /**
    * Validates and stores the extension's settings. It is called before the section's own
    * settings are written; when a value is rejected it throws before anything is written.
    *
    * @param properties the extra properties of the submitted model, never null.
    *
    * @throws Exception if a value is rejected or cannot be stored.
    */
   void apply(Map<String, Object> properties) throws Exception;

   /**
    * Resets the extension's settings when the section is reset.
    *
    * @throws Exception if the settings cannot be reset.
    */
   void reset() throws Exception;

   /**
    * The default used when no bean is available.
    */
   PresentationSettingsExtension DEFAULT = new DefaultPresentationSettingsExtension();

   /**
    * Gets the extension bean, or the default extension when no bean is available.
    */
   static PresentationSettingsExtension get() {
      PresentationSettingsExtension bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(PresentationSettingsExtension.class);
      return bean != null ? bean : DEFAULT;
   }
}
