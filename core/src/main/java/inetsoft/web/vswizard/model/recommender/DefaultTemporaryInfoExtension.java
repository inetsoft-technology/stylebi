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

import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

import java.io.PrintWriter;

/**
 * The default temporary info extension: no extension attributes are written or read.
 */
@Component
public class DefaultTemporaryInfoExtension implements TemporaryInfoExtension {
   @Override
   public void writeAttributes(VSTemporaryInfo info, PrintWriter writer) {
      // no extension attributes
   }

   @Override
   public void readAttributes(VSTemporaryInfo info, Element elem) {
      // attributes of an extension are ignored
   }
}
