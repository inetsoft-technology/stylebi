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
package inetsoft.web.vswizard.model.recommender;

import inetsoft.util.ConfigurationContext;
import org.w3c.dom.Element;

import java.io.PrintWriter;

/**
 * Extension point for the attributes that an extension keeps on a {@link VSTemporaryInfo}, see
 * {@link VSTemporaryInfo#setExtensionAttribute}. Only the extension knows the attribute names
 * and how they are written to the XML.
 *
 * <p>The default implementation writes and reads no attributes.
 */
public interface TemporaryInfoExtension {
   /**
    * Writes the extension attributes to the XML element of a temporary info.
    *
    * @param info   the temporary info.
    * @param writer the writer, positioned inside the start tag.
    */
   void writeAttributes(VSTemporaryInfo info, PrintWriter writer);

   /**
    * Reads the extension attributes from the XML element of a temporary info.
    *
    * @param info the temporary info.
    * @param elem the XML element.
    */
   void readAttributes(VSTemporaryInfo info, Element elem);

   TemporaryInfoExtension DEFAULT = new DefaultTemporaryInfoExtension();

   /**
    * Gets the temporary info extension.
    *
    * @return the registered implementation, or the default one.
    */
   static TemporaryInfoExtension get() {
      TemporaryInfoExtension bean = ConfigurationContext.getContext()
         .getOptionalSpringBean(TemporaryInfoExtension.class);
      return bean != null ? bean : DEFAULT;
   }
}
