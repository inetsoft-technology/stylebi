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
package inetsoft.uql.asset;

import inetsoft.sree.SreeEnv;
import inetsoft.util.Catalog;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.util.log.LogLevel;

import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * Thrown by {@link AbstractAssetEngine#setSheet} when the stored sheet was saved by someone else
 * after the composer tab that is saving it opened (or last saved) the sheet, see
 * {@link SheetBaseline}. Nothing has been written when it is thrown.
 */
public class SheetModifiedException extends MessageException {
   public SheetModifiedException(String modifiedBy, Date modified) {
      super(createMessage(modifiedBy, modified), LogLevel.INFO, false);
   }

   private static String createMessage(String modifiedBy, Date modified) {
      SimpleDateFormat format =
         Tool.createGregorianDateFormat(SreeEnv.getProperty("format.date.time"));

      // the message is shown as HTML by the client
      return Catalog.getCatalog().getString(
         "composer.sheetModified", Tool.escape(modifiedBy), format.format(modified));
   }
}
