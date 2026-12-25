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

import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.hc.core5.net.InetAddressUtils;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Whether the portal shows the floating button that opens the standalone Wiz portal in a new
 * browser tab, and where that tab points.
 */
public final class WizPortalEntry {
   public static final String WIZ_PORTAL_VISIBLE = "wiz.portal.visible";
   /**
    * The Wiz gateway address: the Wiz portal is served at its root, the portal's Wiz link
    * opens it and the SSO token endpoint accepts Wiz callbacks only under it.
    */
   public static final String WIZ_SERVICE_URL = "wiz.service.url";

   private static final String ORG_LOCATION = "security.login.orgLocation";
   private static final Pattern DNS_LABEL =
      Pattern.compile("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?");

   private WizPortalEntry() {
   }

   public static boolean isVisible() {
      return "true".equalsIgnoreCase(SreeEnv.getProperty(WIZ_PORTAL_VISIBLE, "false")) &&
         getUrl() != null;
   }

   /**
    * The Wiz gateway address ({@code wiz.service.url}, where the Wiz portal is served at the
    * root), trimmed, or null when it is missing or not a safe absolute http(s) URL. This keeps a
    * mis-configured value such as {@code javascript:...}, a protocol-relative {@code //host} or a
    * header-splitting control character out of an href.
    */
   public static String getUrl() {
      return normalizeUrl(SreeEnv.getProperty(WIZ_SERVICE_URL));
   }

   /**
    * The Wiz gateway address for a portal request. When organizations are told apart by subdomain
    * and the request names one, the same subdomain is put in front of the gateway host, so the
    * Wiz portal and its SSO sign-in stay in that organization instead of falling back to the host
    * organization. Otherwise this is {@link #getUrl()}.
    */
   public static String getUrl(HttpServletRequest request) {
      String url = getUrl();

      if(url == null || request == null || !isOrganizationInDomain()) {
         return url;
      }

      return withOrganizationSubdomain(url, SUtil.getLoginOrganization(request));
   }

   /**
    * True when the server is multi-tenant and a login names its organization by the lowest-level
    * subdomain of the host ({@code security.login.orgLocation=domain}, the default), which is how
    * {@link SUtil#getLoginOrganization(HttpServletRequest)} reads it.
    */
   public static boolean isOrganizationInDomain() {
      return SUtil.isMultiTenant() &&
         "domain".equals(SreeEnv.getProperty(ORG_LOCATION, "domain"));
   }

   /**
    * {@code url} with {@code orgId} as an extra lowest-level subdomain of its host, the form
    * {@link SUtil#getLoginOrganization(HttpServletRequest)} reads the organization from. The url
    * is returned unchanged when there is no organization, when the organization is not a single
    * DNS label, when the host is an IP address (which carries no subdomain), or when the host
    * already starts with that organization.
    */
   public static String withOrganizationSubdomain(String url, String orgId) {
      if(url == null || orgId == null || !DNS_LABEL.matcher(orgId).matches()) {
         return url;
      }

      int authority = url.indexOf("://");
      String host;

      try {
         host = new URI(url).getHost();
      }
      catch(URISyntaxException ex) {
         return url;
      }

      if(authority < 0 || host == null || host.startsWith("[") ||
         InetAddressUtils.isIPv4Address(host))
      {
         return url;
      }

      String label = orgId.toLowerCase(Locale.ROOT);

      if(host.toLowerCase(Locale.ROOT).startsWith(label + ".")) {
         return url;
      }

      authority += 3;
      return url.substring(0, authority) + label + "." + url.substring(authority);
   }

   /**
    * The trimmed {@code raw} URL when it is a safe absolute http(s) URL with a host and no query
    * or fragment, otherwise null. The same value is the SSO callback allow-list prefix (a callback
    * path is appended to it), so it needs a full origin and must end in a path.
    */
   public static String normalizeUrl(String raw) {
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
