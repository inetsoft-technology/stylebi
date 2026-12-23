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
package inetsoft.web.admin.schedule;

import java.util.regex.Pattern;

/**
 * Turns the stored error of a failed schedule task, a full Java stack trace, into the text a
 * portal user may see (Bug #85247). The stack trace, class names and network details (mail host,
 * client address) stay in the server log and in the Enterprise Manager.
 */
public final class PortalTaskErrorMessage {
   private PortalTaskErrorMessage() {
   }

   /**
    * @param error    the stored error, normally a stack trace.
    * @param fallback the text to show when the first line is not safe to show.
    *
    * @return the first line of the error without its exception class name, or the fallback when
    *         that line is empty or holds an address or a host name.
    */
   public static String of(String error, String fallback) {
      if(error == null || error.trim().isEmpty()) {
         return error;
      }

      String line = error.trim().split("\\R", 2)[0];
      int nested = line.indexOf(NESTED);

      if(nested >= 0) {
         line = line.substring(0, nested);
      }

      // drop the exception class name: "org.quartz.JobExecutionException: message"
      line = CLASS_PREFIX.matcher(line).replaceFirst("").trim();

      if(line.isEmpty() || NETWORK_DETAIL.matcher(line).find()) {
         return fallback;
      }

      return line;
   }

   private static final String NESTED = "[See nested exception";
   private static final Pattern CLASS_PREFIX =
      Pattern.compile("^(?:[A-Za-z_$][\\w$]*\\.)+[A-Za-z_$][\\w$]*(?:Exception|Error)(?::\\s*|$)");
   // an IPv4 address, an IPv6 address, or a dotted host name such as smtp.example.com
   private static final Pattern NETWORK_DETAIL = Pattern.compile(
      "\\b\\d{1,3}(?:\\.\\d{1,3}){3}\\b|\\b[0-9a-fA-F]{0,4}(?::[0-9a-fA-F]{0,4}){3,7}\\b|" +
      "\\b[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+\\b");
}
