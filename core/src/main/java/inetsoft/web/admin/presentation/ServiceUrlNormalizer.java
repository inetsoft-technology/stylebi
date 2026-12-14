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

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * Validates the configured service address that the portal entry link opens.
 */
public final class ServiceUrlNormalizer {
   private ServiceUrlNormalizer() {
   }

   /**
    * The trimmed {@code raw} URL when it is a safe absolute http(s) URL with a host and no query
    * or fragment, otherwise null. The same value is the SSO callback allow-list prefix (a callback
    * path is appended to it), so it needs a full origin and must end in a path.
    */
   public static String normalize(String raw) {
      String url = raw;

      if(url == null) {
         return null;
      }

      url = url.trim();

      if(url.isEmpty() || containsWhitespaceOrControl(url)) {
         return null;
      }

      return isHttpUrlWithHost(url) ? url : null;
   }

   private static boolean containsWhitespaceOrControl(String url) {
      for(int i = 0; i < url.length(); i++) {
         char c = url.charAt(i);

         if(c <= 0x1F || c == 0x7F || Character.isWhitespace(c) || Character.isSpaceChar(c)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Userinfo is rejected because it is never needed for a portal link and lets
    * {@code https://trusted.example@evil.example} pass for a different host.
    */
   private static boolean isHttpUrlWithHost(String url) {
      String lower = url.toLowerCase(Locale.ROOT);

      if(!lower.startsWith("http://") && !lower.startsWith("https://")) {
         return false;
      }

      try {
         URI uri = new URI(url);
         String host = uri.getHost();
         return host != null && !host.isEmpty() && uri.getRawUserInfo() == null &&
            uri.getRawQuery() == null && uri.getRawFragment() == null;
      }
      catch(URISyntaxException ex) {
         return false;
      }
   }
}
