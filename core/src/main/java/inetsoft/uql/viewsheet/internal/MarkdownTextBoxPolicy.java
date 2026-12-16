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
package inetsoft.uql.viewsheet.internal;

import inetsoft.util.ConfigurationContext;

/**
 * Decides which text assemblies hold markdown that the report converter renders with a
 * markdown painter instead of a single-font text box.
 */
public interface MarkdownTextBoxPolicy {
   /**
    * Determines if a text assembly holds markdown.
    *
    * @param assemblyName the absolute name of the text assembly.
    *
    * @return {@code true} to render the text as markdown.
    */
   boolean isMarkdownTextBox(String assemblyName);

   /**
    * The default used when no bean is available.
    */
   MarkdownTextBoxPolicy DEFAULT = new DefaultMarkdownTextBoxPolicy();

   /**
    * Gets the policy bean, or the default policy when no bean is available.
    */
   static MarkdownTextBoxPolicy get() {
      MarkdownTextBoxPolicy bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(MarkdownTextBoxPolicy.class);
      return bean != null ? bean : DEFAULT;
   }
}
