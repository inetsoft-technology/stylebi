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
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.portal.CustomTheme;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.security.*;
import inetsoft.sree.UserEnv;
import inetsoft.uql.XPrincipal;
import inetsoft.util.Tool;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

import java.security.Principal;
import java.util.Arrays;
import java.util.List;

/**
 * Resolves whether the portal and composer shell (navigation, panels, dialogs, lists, forms) is
 * drawn dark. See docs/superpowers/specs/lookfeel/dark-mode.md, "Shell dark".
 *
 * <p>The resolved value is written by the server as the {@link #CSS_CLASS} class on the page's
 * {@code <html>} element, so dark styles apply before the first paint. Dashboard content is not
 * affected: each assembly keeps following its own {@code VizMark}.</p>
 *
 * <p>Resolution order:</p>
 * <ol>
 *    <li>A custom theme is applied: never dark. A custom theme is a full shell palette, and mixing it
 *        with the dark tokens gives unpredictable contrast.</li>
 *    <li>The user's preference ({@link #USER_PREFERENCE}, {@code light} or {@code dark}).</li>
 *    <li>The {@link #PROPERTY} property, organization scoped with a fallback to the site value.</li>
 * </ol>
 *
 * <p>The server pages outside the portal (signup, restricted, error) follow the same order for a
 * known user and the login page otherwise, and are light inside an embed or a frame. See
 * {@link #isServerPageDark}.</p>
 *
 * <p>The property defaults to {@code false} and is not exposed in any UI until the portal and the
 * composer are both converted. With it off and no user preference stored, the class is never
 * written.</p>
 *
 * <p>The {@link #COOKIE} cookie keeps the user's own choice only, for the pages shown before the
 * user is known. It is written when the preference decided the mode, never when a custom theme or
 * the property did, so those pages read the property at the time of the request. Without a stored
 * preference no page writes it.</p>
 */
public final class ShellDarkMode {
   /**
    * Organization-scoped property with site fallback. The default for users who have not chosen.
    */
   public static final String PROPERTY = "portal.shellDark";

   /**
    * {@link UserEnv} key holding the user's choice, {@link #LIGHT} or {@link #DARK}. Absent means
    * "use the organization default".
    */
   public static final String USER_PREFERENCE = "shellAppearance";

   public static final String LIGHT = "light";
   public static final String DARK = "dark";

   /**
    * Class written on the {@code <html>} element when the shell is dark.
    */
   public static final String CSS_CLASS = "shell-dark";

   /**
    * Remembers the user's own choice, {@link #LIGHT} or {@link #DARK}, so the login page, which
    * cannot read the user's preference, can match it. It never holds the organization default. Any
    * other value, such as the {@code 1} of earlier versions, is ignored and expired by the next
    * portal page. A display hint only: it grants nothing and identifies no one.
    */
   public static final String COOKIE = "inetsoft.shellDark";

   private static final int COOKIE_MAX_AGE = 60 * 60 * 24 * 365;

   /**
    * Script editor theme for a dark shell. A dark shell never has a custom theme, so it replaces
    * the default light editor theme only.
    */
   public static final String SCRIPT_THEME_CSS_PATH = "../" + CustomTheme.ScriptTheme.DARCULA.getFileName();

   // embed pages, which always render light (see isEmbedUrl)
   private static final String EMBED_PATH = "/app/embed/";

   private static final String FETCH_DESTINATION_HEADER = "Sec-Fetch-Dest";

   // Sec-Fetch-Dest values of a page that loads inside another page
   private static final List<String> FRAME_FETCH_DESTINATIONS =
      List.of("iframe", "frame", "embed", "object", "fencedframe");

   private ShellDarkMode() {
   }

   /**
    * The mode of a portal, viewer or composer page, with what decided it.
    */
   public enum Resolution {
      /** A custom theme is applied, which is never dark. */
      THEME(false, false),
      /** The user chose dark. */
      USER_DARK(true, true),
      /** The user chose light. */
      USER_LIGHT(false, true),
      /** The user has no choice and the default is dark. */
      DEFAULT_DARK(true, false),
      /** The user has no choice and the default is light. */
      DEFAULT_LIGHT(false, false);

      Resolution(boolean dark, boolean byUser) {
         this.dark = dark;
         this.byUser = byUser;
      }

      /**
       * @return {@code true} if the shell is drawn dark.
       */
      public boolean dark() {
         return dark;
      }

      /**
       * @return {@code true} if the user's preference decided the mode.
       */
      public boolean byUser() {
         return byUser;
      }

      private final boolean dark;
      private final boolean byUser;
   }

   /**
    * Resolves the shell mode for a portal, viewer or composer page.
    *
    * @param principal          the current user, or {@code null}.
    * @param customThemeApplied {@code true} when the page links a custom theme style sheet.
    *
    * @return {@code true} if the shell is drawn dark.
    */
   public static boolean isDark(Principal principal, boolean customThemeApplied) {
      return resolve(principal, customThemeApplied).dark();
   }

   /**
    * Resolves the shell mode for a portal, viewer or composer page, with what decided it.
    *
    * @param principal          the current user, or {@code null}.
    * @param customThemeApplied {@code true} when the page links a custom theme style sheet.
    *
    * @return the resolution.
    */
   public static Resolution resolve(Principal principal, boolean customThemeApplied) {
      if(customThemeApplied) {
         return Resolution.THEME;
      }

      String preference = getUserPreference(principal);

      if(DARK.equals(preference)) {
         return Resolution.USER_DARK;
      }

      if(LIGHT.equals(preference)) {
         return Resolution.USER_LIGHT;
      }

      // read and trimmed the same way as isDefaultDark, so the portal and the login page agree
      String value = SreeEnv.getProperty(PROPERTY, false, true);
      return value != null && "true".equals(value.trim()) ?
         Resolution.DEFAULT_DARK : Resolution.DEFAULT_LIGHT;
   }

   /**
    * Resolves the shell mode for the login page. The user is not known yet, so the choice
    * remembered in {@link #COOKIE} is used, otherwise the organization default.
    *
    * @param request            the login request.
    * @param orgId              the organization the login page is served for, or {@code null} to
    *                           use the site value.
    * @param customThemeApplied {@code true} when the page links a custom theme style sheet.
    *
    * @return {@code true} if the login page is drawn dark.
    */
   public static boolean isLoginDark(HttpServletRequest request, String orgId,
                                     boolean customThemeApplied)
   {
      if(customThemeApplied) {
         return false;
      }

      Boolean remembered = readCookie(request);
      return remembered != null ? remembered : isDefaultDark(orgId);
   }

   /**
    * Resolves the shell mode for a server page outside the portal: signup, signup detail, restricted
    * and error. A page known to be inside another page is always light. A known user gets the mode the
    * portal would use; an unknown user, or the anonymous (guest) user, gets the mode of the login
    * page, but only on a top-level navigation the browser declares. Without that header the page
    * may be framed, so it is light: browsers send it only to secure origins, and old ones never.
    * Nothing is written; in particular these pages never set the {@link #COOKIE} cookie.
    *
    * @param request            the page request.
    * @param principal          the current user, or {@code null}.
    * @param principalOrgId     the organization of {@code principal}, or {@code null} to use the
    *                           site value. The thread's principal is never read.
    * @param loginOrgId         the organization the login page would be served for, or
    *                           {@code null} to use the site value (see {@link #getLoginPageOrgId}).
    * @param customThemeApplied {@code true} when the page links a custom theme style sheet.
    *
    * @return {@code true} if the page is drawn dark.
    */
   public static boolean isServerPageDark(HttpServletRequest request, Principal principal,
                                          String principalOrgId, String loginOrgId,
                                          boolean customThemeApplied)
   {
      if(customThemeApplied || isEmbedOrFramed(request)) {
         return false;
      }

      if(principal != null && !XPrincipal.isAnonymous(principal)) {
         String preference = getUserPreference(principal);

         if(DARK.equals(preference)) {
            return true;
         }

         if(LIGHT.equals(preference)) {
            return false;
         }

         return isDefaultDark(principalOrgId);
      }

      return isTopLevelNavigation(request) && isLoginDark(request, loginOrgId, false);
   }

   /**
    * Determines whether a page is known to be shown inside another page: the request, or the
    * request it was forwarded from, is an embed page, or the browser says it loads into a frame.
    *
    * @param request the page request.
    *
    * @return {@code true} if the page is embedded or framed. {@code false} is not proof that it is
    *         not, because the browser may not send the header (see {@link #isTopLevelNavigation}).
    */
   public static boolean isEmbedOrFramed(HttpServletRequest request) {
      String contextPath = request.getContextPath();
      String forwardUri = (String) request.getAttribute(RequestDispatcher.FORWARD_REQUEST_URI);
      String errorUri = (String) request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);

      if(isEmbedUrl(request.getRequestURI(), contextPath) ||
         isEmbedUrl(forwardUri, contextPath) || isEmbedUrl(errorUri, contextPath))
      {
         return true;
      }

      String destination = request.getHeader(FETCH_DESTINATION_HEADER);
      return destination != null &&
         FRAME_FETCH_DESTINATIONS.stream().anyMatch(destination::equalsIgnoreCase);
   }

   /**
    * Determines whether the browser declares the request a top-level navigation.
    *
    * @param request the page request.
    *
    * @return {@code true} if it does, {@code false} if it declares something else or nothing.
    */
   public static boolean isTopLevelNavigation(HttpServletRequest request) {
      return "document".equalsIgnoreCase(request.getHeader(FETCH_DESTINATION_HEADER));
   }

   /**
    * Gets the organization the login page is served for, with the same lookup as the login page.
    *
    * @param request the page request.
    *
    * @return the organization ID, or {@code null} if the server is multi-tenant and the request
    *         URL names no organization.
    */
   public static String getLoginPageOrgId(HttpServletRequest request) {
      return SUtil.isMultiTenant() ? SUtil.getLoginOrganization(request) :
         Organization.getDefaultOrganizationID();
   }

   /**
    * Gets the current organization of a user, without reading the thread's principal. A
    * {@code null} user or an empty organization falls back to the organization of the
    * {@link OrganizationContextHolder}, then to the default one.
    *
    * @param principal the user, which must be an {@link XPrincipal}, or {@code null}.
    *
    * @return the organization ID as {@link OrganizationManager#getCurrentOrgID(Principal)}
    *         gives it, not lower-cased: the ID the enterprise portal's theme check uses
    *         (community's no-argument getCurrentOrgID lower-cases it; its default organization
    *         ID is already lower case).
    */
   public static String getPrincipalOrgId(Principal principal) {
      return OrganizationManager.getInstance().getCurrentOrgID(principal);
   }

   /**
    * Determines whether the portal shows a custom theme to the users of an organization: one is
    * applied, or the organization has a theme of its own that it can see.
    *
    * @param themes   the custom themes manager.
    * @param provider the security provider that has the organization.
    * @param orgId    the organization ID, or {@code null} to check the applied theme only.
    *
    * @return {@code true} if the portal has a custom theme.
    */
   public static boolean isPortalThemed(CustomThemesManager themes, SecurityProvider provider,
                                        String orgId)
   {
      boolean hasOrgTheme = false;

      if(orgId != null) {
         if(provider.getOrganization(orgId) != null &&
            !Tool.isEmptyString(provider.getOrganization(orgId).getTheme()) &&
            !(Tool.equals("default", provider.getOrganization(orgId).getTheme())) &&
            // same rule as GlobalStyleController, which does not serve the theme then
            !CustomTheme.isHiddenFromOrganization(themes.getCustomThemes(),
                                                  provider.getOrganization(orgId).getTheme(), orgId))
         {
            hasOrgTheme = true;
         }
      }

      return themes.isCustomThemeApplied() || hasOrgTheme;
   }

   /**
    * Gets the default for an explicit organization, falling back to the site value. Used where no
    * principal is on the thread, so the organization-scoped lookup cannot find the organization.
    */
   static boolean isDefaultDark(String orgId) {
      if(orgId != null) {
         String orgValue = SreeEnv.getProperty(
            PropertiesEngine.getOrgPropertyPrefix(orgId) + PROPERTY, false, false);

         if(orgValue != null) {
            return "true".equals(orgValue.trim());
         }
      }

      String siteValue = SreeEnv.getProperty(PROPERTY, false, false);
      return siteValue != null && "true".equals(siteValue.trim());
   }

   static String getUserPreference(Principal principal) {
      if(principal == null) {
         return null;
      }

      Object value = UserEnv.getProperty(principal, USER_PREFERENCE);
      return value == null ? null : value.toString();
   }

   /**
    * Reads the remembered choice of the user.
    *
    * @return {@code true} for dark or {@code false} for light, or {@code null} if there is no
    *         usable cookie.
    */
   static Boolean readCookie(HttpServletRequest request) {
      Cookie[] cookies = request.getCookies();

      if(cookies == null) {
         return null;
      }

      for(Cookie cookie : cookies) {
         if(COOKIE.equals(cookie.getName())) {
            if(DARK.equals(cookie.getValue())) {
               return true;
            }

            if(LIGHT.equals(cookie.getValue())) {
               return false;
            }
         }
      }

      return null;
   }

   /**
    * Determines whether a URL is an embed page ({@code /app/embed/**}). Embed pages are shown
    * inside a customer's own page, which the shell's dark mode must not restyle, so they and the
    * login page shown for them always render light.
    *
    * @param url         a request URI, an app-relative path (with or without the leading slash) or
    *                    an absolute URL of this server; a query or fragment is ignored.
    * @param contextPath the servlet context path, or {@code null} / empty for the root.
    *
    * @return {@code true} if the URL's path, after the context path, is under {@code /app/embed/}.
    *         The raw path is compared, so a percent-encoded or matrix-parameter spelling of the
    *         prefix is not recognized; generated embed URLs never use one.
    */
   public static boolean isEmbedUrl(String url, String contextPath) {
      if(url == null || url.isEmpty()) {
         return false;
      }

      String path = url;
      int scheme = path.indexOf("://");

      if(scheme >= 0) {
         int slash = path.indexOf('/', scheme + 3);
         path = slash < 0 ? "/" : path.substring(slash);
      }

      for(char end : new char[] { '?', '#' }) {
         int index = path.indexOf(end);

         if(index >= 0) {
            path = path.substring(0, index);
         }
      }

      if(!path.startsWith("/")) {
         path = "/" + path;
      }

      if(contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath + "/")) {
         path = path.substring(contextPath.length());
      }

      return path.startsWith(EMBED_PATH);
   }

   /**
    * Gets the cookie to send with a page response so the login page can follow the user's choice.
    * Only a mode the user's preference decided is remembered. Under a custom theme or the default
    * nothing is written, and any cookie the browser holds, whatever its value, is expired. So
    * without a stored preference no server ever writes one.
    *
    * @param request    the page request.
    * @param resolution the resolved mode for this page.
    *
    * @return the cookie to add to the response, or {@code null} if none is needed.
    */
   public static Cookie getCookieUpdate(HttpServletRequest request, Resolution resolution) {
      if(resolution.byUser()) {
         Boolean remembered = readCookie(request);
         return remembered != null && remembered == resolution.dark() ? null :
            createCookie(request, resolution.dark() ? DARK : LIGHT, COOKIE_MAX_AGE);
      }

      return hasCookie(request) ? createCookie(request, "", 0) : null;
   }

   private static boolean hasCookie(HttpServletRequest request) {
      Cookie[] cookies = request.getCookies();
      return cookies != null &&
         Arrays.stream(cookies).anyMatch(cookie -> COOKIE.equals(cookie.getName()));
   }

   /**
    * Creates the cookie to write or, with a max-age of 0, to expire. A browser removes a cookie
    * only if the path matches, and accepts {@code SameSite=None} only with {@code Secure}, so both
    * have the same attributes.
    */
   private static Cookie createCookie(HttpServletRequest request, String value, int maxAge) {
      Cookie cookie = new Cookie(COOKIE, value);
      String contextPath = request.getContextPath();
      cookie.setPath(contextPath == null || contextPath.isEmpty() ? "/" : contextPath);
      cookie.setHttpOnly(true);
      cookie.setMaxAge(maxAge);

      String sameSite = SreeEnv.getProperty("same.site", "Lax");
      cookie.setAttribute("SameSite", sameSite);

      if("none".equalsIgnoreCase(sameSite) || request.isSecure() ||
         SreeEnv.getBooleanProperty("secure.cookie"))
      {
         cookie.setSecure(true);
      }

      return cookie;
   }
}
