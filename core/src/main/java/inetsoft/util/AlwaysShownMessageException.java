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
package inetsoft.util;

import inetsoft.util.log.LogLevel;

/**
 * A message exception whose message is shown to the user every time it is thrown. A plain
 * {@link MessageException} thrown from a composer message handler is suppressed when the same
 * message was shown for the same sheet in the last 10 seconds, which hides the reason a
 * refused edit was refused.
 */
public class AlwaysShownMessageException extends MessageException {
   public AlwaysShownMessageException(String message) {
      super(message, LogLevel.INFO, false);
   }
}
