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

import inetsoft.sree.ClientInfo;
import inetsoft.sree.PropertiesEngine;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.portal.CustomTheme;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.portal.PortalCustomCss;
import inetsoft.sree.security.*;
import inetsoft.sree.UserEnv;
import inetsoft.uql.XPrincipal;
import inetsoft.util.Tool;
import inetsoft.web.session.IgniteSessionRepository;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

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
 *    <li>The site has Custom CSS ({@link PortalCustomCss}): never dark, because a site with its own
 *        style sheets owns its whole look. It isn't a custom theme, so the light look is unchanged.
 *        It is looked up last, only when the steps below give dark, so a light result still names
 *        the step that decided it. If the lookup fails the shell is light.</li>
 *    <li>The admin lock ({@link #LOCK_PROPERTY}): when it is on, the {@link #PROPERTY} default
 *        applies to everyone and the user's preference is ignored, but kept.</li>
 *    <li>The user's choice, {@code light} or {@code dark}. A named user's is stored
 *        ({@link #USER_PREFERENCE}). With security off all visitors who don't sign in are the same
 *        guest user, so the guest's is kept in the browser, in the {@link #COOKIE} cookie (see
 *        {@link #isBrowserChoice}). With security on the guest has none.</li>
 *    <li>The {@link #PROPERTY} property, organization scoped with a fallback to the site value.</li>
 * </ol>
 *
 * <p>The server pages outside the portal (signup, restricted, error) follow the same order for a
 * known user and the login page otherwise, and are light inside an embed or a frame. See
 * {@link #isServerPageDark}.</p>
 *
 * <p>The property and the lock default to {@code false} and are set in Enterprise Manager, Look and
 * Feel. With the property off and no user preference stored, the class is never written.</p>
 *
 * <p>With security on, the {@link #COOKIE} cookie keeps the user's own choice only, for the pages
 * shown before the user is known. It is written when the preference decided the mode, never when a
 * custom theme, Custom CSS, the lock or the property did, so those pages read the lock and the
 * property at the time of the request. Without a stored preference no page writes it.</p>
 *
 * <p>With security off the cookie is the guest's choice itself: only the guest saving the
 * Preferences dialog writes it, and no page expires a valid one, also when a named user such as the
 * built-in administrator is signed in. The login page then follows the guest's choice. Code that
 * has the user but no request, such as a dashboard opened over the WebSocket, reads a copy kept in
 * the browser's own HTTP session, written at the WebSocket handshake
 * ({@link #rememberBrowserChoice}) and when the dialog is saved.</p>
 */
public final class ShellDarkMode {
   /**
    * Organization-scoped property with site fallback. The default for users who have not chosen.
    */
   public static final String PROPERTY = "portal.shellDark";

   /**
    * Organization-scoped property with site fallback, default {@code false}. When it is
    * {@code true}, everyone gets the {@link #PROPERTY} default: a stored preference and the
    * {@link #COOKIE} cookie are ignored, but the preference is kept for when the lock is lifted.
    */
   public static final String LOCK_PROPERTY = "portal.shellDark.locked";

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
    * With security on, remembers the user's own choice, {@link #LIGHT} or {@link #DARK}, so the
    * login page, which cannot read the user's preference, can match it. It never holds the
    * organization default, and a locked mode is never remembered: under the lock the next portal
    * page expires it, and the login page reads the lock before it. Any other value, such as the
    * {@code 1} of earlier versions, is ignored and expired by the next portal page. A display hint
    * only: it grants nothing and identifies no one.
    *
    * <p>With security off it is the only store of the guest's choice, so a valid value is kept by
    * every page and for every user, also under the lock, a custom theme or Custom CSS, which win
    * over it.</p>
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
      /** The mode would be dark, but the site has Custom CSS, which is never dark. */
      CUSTOM_CSS(false, false),
      /** The user chose dark. */
      USER_DARK(true, true),
      /** The user chose light. */
      USER_LIGHT(false, true),
      /** The user has no choice and the default is dark. */
      DEFAULT_DARK(true, false),
      /** The user has no choice and the default is light. */
      DEFAULT_LIGHT(false, false),
      /** The admin locked the mode and the default is dark. */
      LOCKED_DARK(true, false),
      /** The admin locked the mode and the default is light. */
      LOCKED_LIGHT(false, false);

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

      /**
       * @return {@code true} if the admin lock decided the mode.
       */
      public boolean locked() {
         return this == LOCKED_DARK || this == LOCKED_LIGHT;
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
    * Resolves the shell mode where there is no page request, with what decided it. A choice kept
    * in the browser is read from the copy in the user's HTTP session.
    *
    * @param principal          the current user, or {@code null}.
    * @param customThemeApplied {@code true} when the page links a custom theme style sheet.
    *
    * @return the resolution.
    */
   public static Resolution resolve(Principal principal, boolean customThemeApplied) {
      return resolveChoice(isBrowserChoice(principal) ?
         getSessionChoice(principal) : getUserPreference(principal), customThemeApplied);
   }

   /**
    * Resolves the shell mode for a portal, viewer or composer page, with what decided it. A choice
    * kept in the browser is read from the request's cookie.
    *
    * @param request            the page request.
    * @param principal          the current user, or {@code null}.
    * @param customThemeApplied {@code true} when the page links a custom theme style sheet.
    *
    * @return the resolution.
    */
   public static Resolution resolve(HttpServletRequest request, Principal principal,
                                    boolean customThemeApplied)
   {
      return resolveChoice(getUserChoice(request, principal), customThemeApplied);
   }

   /**
    * As above for a page that knows whether it links Custom CSS.
    *
    * @param customCss {@code true} when the page links Custom CSS.
    */
   public static Resolution resolve(HttpServletRequest request, Principal principal,
                                    boolean customThemeApplied, boolean customCss)
   {
      return resolveChoice(getUserChoice(request, principal), customThemeApplied, () -> customCss);
   }

   /**
    * Resolves the shell mode for a known choice, with what decided it.
    *
    * @param choice             {@link #LIGHT} or {@link #DARK}, anything else is no choice.
    * @param customThemeApplied {@code true} when the page links a custom theme style sheet.
    *
    * @return the resolution.
    */
   public static Resolution resolveChoice(String choice, boolean customThemeApplied) {
      return resolveChoice(choice, customThemeApplied, ShellDarkMode::hasCustomCss);
   }

   // Custom CSS is looked up last, so that a light shell doesn't pay for listing its files
   private static Resolution resolveChoice(String choice, boolean customThemeApplied,
                                           BooleanSupplier customCss)
   {
      Resolution resolution = resolveMode(choice, customThemeApplied);
      return resolution.dark() && customCss.getAsBoolean() ? Resolution.CUSTOM_CSS : resolution;
   }

   private static Resolution resolveMode(String choice, boolean customThemeApplied) {
      if(customThemeApplied) {
         return Resolution.THEME;
      }

      if(isScopedTrue(LOCK_PROPERTY)) {
         return isScopedTrue(PROPERTY) ? Resolution.LOCKED_DARK : Resolution.LOCKED_LIGHT;
      }

      if(DARK.equals(choice)) {
         return Resolution.USER_DARK;
      }

      if(LIGHT.equals(choice)) {
         return Resolution.USER_LIGHT;
      }

      return isScopedTrue(PROPERTY) ? Resolution.DEFAULT_DARK : Resolution.DEFAULT_LIGHT;
   }

   /**
    * Determines whether the site has Custom CSS for the current organization. If that can't be
    * found out the answer is yes, because light is always readable.
    */
   private static boolean hasCustomCss() {
      return hasCustomCss(() -> PortalCustomCss.getInstance().isPresent());
   }

   /**
    * As above for an explicit organization, or the site value if it is {@code null}.
    */
   private static boolean hasCustomCss(String orgId) {
      return hasCustomCss(() -> PortalCustomCss.getInstance().isPresent(orgId));
   }

   private static boolean hasCustomCss(BooleanSupplier check) {
      try {
         return check.getAsBoolean();
      }
      catch(RuntimeException e) {
         LOG.warn("Could not check the site for custom CSS, using the light appearance", e);
         return true;
      }
   }

   /**
    * Reads a property of the current organization, with a fallback to the site value. The value
    * is trimmed and compared the same way as {@link #isOrgTrue}, so the portal and the login page
    * agree.
    */
   private static boolean isScopedTrue(String property) {
      String value = SreeEnv.getProperty(property, false, true);
      return value != null && "true".equals(value.trim());
   }

   /**
    * Resolves the shell mode for the login page. The user is not known yet, so the choice
    * remembered in {@link #COOKIE} is used, otherwise the organization default. Under the admin
    * lock the organization default is used and the cookie is not read. With Custom CSS the page is
    * light, like the portal, although it doesn't link it.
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

      Boolean remembered = isLocked(orgId) ? null : readCookie(request);
      boolean dark = remembered != null ? remembered : isDefaultDark(orgId);
      return dark && !hasCustomCss(orgId);
   }

   /**
    * Resolves the shell mode for a server page outside the portal: signup, signup detail, restricted
    * and error. A page known to be inside another page is always light. A known user gets the mode the
    * portal would use; an unknown user, or the anonymous (guest) user, gets the mode of the login
    * page, but only on a top-level navigation the browser declares. Without that header the page
    * may be framed, so it is light: browsers send it only to secure origins, and old ones never.
    * Custom CSS keeps the page light; for the guest, that of the login page's organization or of the
    * guest's own.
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
         String choice = isLocked(principalOrgId) ? null : getUserChoice(principal);
         boolean dark = choice != null ? DARK.equals(choice) : isDefaultDark(principalOrgId);
         return dark && !hasCustomCss(principalOrgId);
      }

      return isTopLevelNavigation(request) && isLoginDark(request, loginOrgId, false) &&
         (principal == null || Tool.equals(principalOrgId, loginOrgId) ||
          !hasCustomCss(principalOrgId));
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
    *
    * @param orgId the organization ID, or {@code null} to use the site value.
    *
    * @return {@code true} if the default is dark.
    */
   public static boolean isDefaultDark(String orgId) {
      return isOrgTrue(orgId, PROPERTY);
   }

   /**
    * Determines whether the admin lock ({@link #LOCK_PROPERTY}) is on for an explicit organization,
    * falling back to the site value, read the same way as {@link #isDefaultDark}.
    *
    * @param orgId the organization ID, or {@code null} to use the site value.
    *
    * @return {@code true} if everyone in the organization gets its default.
    */
   public static boolean isLocked(String orgId) {
      return isOrgTrue(orgId, LOCK_PROPERTY);
   }

   /**
    * Determines whether a user's choice is kept in the browser instead of {@link UserEnv}: the
    * guest with security off, who is every visitor who doesn't sign in, so a stored choice would be
    * shared by all of them.
    *
    * @param principal the current user, or {@code null}.
    *
    * @return {@code true} if the choice is in the {@link #COOKIE} cookie.
    */
   public static boolean isBrowserChoice(Principal principal) {
      return (principal == null || XPrincipal.isAnonymous(principal)) &&
         !SUtil.isSecuredGuest(principal);
   }

   /**
    * Determines whether the Preferences dialog offers the user the Appearance choice: a named
    * user, or the guest with security off, on a portal with no custom theme and no Custom CSS
    * (where the shell is never dark). The organization default, light or dark, does not decide it.
    *
    * @param principal the current user, or {@code null}.
    * @param orgId     the organization whose Custom CSS is checked, or {@code null} to use the site
    *                  value.
    * @param themed    {@code true} when the portal has a custom theme (see
    *                  {@link #isPortalThemed}).
    *
    * @return {@code true} if the choice is offered.
    */
   public static boolean isAppearanceOffered(Principal principal, String orgId, boolean themed) {
      return !themed && !SUtil.isSecuredGuest(principal) && !hasCustomCss(orgId);
   }

   /**
    * Gets the user's stored choice. Any other stored value is no choice.
    *
    * @param principal the user, or {@code null}.
    *
    * @return {@link #LIGHT} or {@link #DARK} when exactly that is stored, otherwise {@code null}.
    */
   public static String getUserChoice(Principal principal) {
      String preference = getUserPreference(principal);
      return DARK.equals(preference) || LIGHT.equals(preference) ? preference : null;
   }

   /**
    * Gets the user's choice for a request: the {@link #COOKIE} cookie's when it is kept in the
    * browser, otherwise the stored one.
    *
    * @param request   the current request.
    * @param principal the user, or {@code null}.
    *
    * @return {@link #LIGHT} or {@link #DARK}, or {@code null} if there is no choice.
    */
   public static String getUserChoice(HttpServletRequest request, Principal principal) {
      return isBrowserChoice(principal) ? getCookieChoice(request) : getUserChoice(principal);
   }

   private static String getCookieChoice(HttpServletRequest request) {
      Boolean remembered = readCookie(request);
      return remembered == null ? null : remembered ? DARK : LIGHT;
   }

   /**
    * Reads the copy of the browser's choice from the user's HTTP session. The session is found by
    * the ID in the client information, which a principal restored from a saved sheet still has.
    */
   private static String getSessionChoice(Principal principal) {
      ClientInfo client = principal instanceof SRPrincipal srp ? srp.getUser() : null;
      Object choice = client == null ? null :
         IgniteSessionRepository.getSessionAttribute(client.getSession(), COOKIE);
      return DARK.equals(choice) ? DARK : LIGHT.equals(choice) ? LIGHT : null;
   }

   /**
    * Copies the choice kept in the browser from the request's cookie to the HTTP session, where
    * code without a request finds it. Does nothing for a user whose choice is stored.
    *
    * @param request the WebSocket handshake request.
    */
   public static void rememberBrowserChoice(HttpServletRequest request) {
      if(isBrowserChoice(request.getUserPrincipal())) {
         setSessionChoice(request, getCookieChoice(request));
      }
   }

   /**
    * Saves the choice of a user whose choice is kept in the browser (see {@link #isBrowserChoice}).
    *
    * @param request the current request.
    * @param choice  {@link #LIGHT} or {@link #DARK}, or {@code null} for the organization default.
    *
    * @return the cookie to add to the response, or {@code null} if none is needed. A choice is
    *         always written, so that saving it again renews the cookie.
    */
   public static Cookie saveBrowserChoice(HttpServletRequest request, String choice) {
      setSessionChoice(request, choice);

      if(choice != null) {
         return createCookie(request, choice, COOKIE_MAX_AGE);
      }

      return hasCookie(request) ? createCookie(request, "", 0) : null;
   }

   private static void setSessionChoice(HttpServletRequest request, String choice) {
      try {
         HttpSession session = request.getSession(false);

         // the attributes are replicated to every node, so write only a change
         if(session != null && !Tool.equals(choice, session.getAttribute(COOKIE))) {
            session.setAttribute(COOKIE, choice);
         }
      }
      catch(RuntimeException e) {
         // the session has ended or the cluster refused the write: the cookie still has the choice,
         // and the next handshake copies it again
         LOG.debug("Could not keep the shell appearance in the session", e);
      }
   }

   private static boolean isOrgTrue(String orgId, String property) {
      if(orgId != null) {
         String orgValue = SreeEnv.getProperty(
            PropertiesEngine.getOrgPropertyPrefix(orgId) + property, false, false);

         if(orgValue != null) {
            return "true".equals(orgValue.trim());
         }
      }

      String siteValue = SreeEnv.getProperty(property, false, false);
      return siteValue != null && "true".equals(siteValue.trim());
   }

   static String getUserPreference(Principal principal) {
      // the guest's file is shared by every visitor, so a value in it is nobody's choice
      if(principal == null || XPrincipal.isAnonymous(principal)) {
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
    * Only a mode the user's preference decided is remembered. Under a custom theme, Custom CSS, the
    * lock or the default nothing is written, and any cookie the browser holds, whatever its value,
    * is expired. So without a stored preference no server ever writes one.
    *
    * <p>With security off the cookie is the guest's choice, stored nowhere else, so whoever is
    * signed in a valid one is neither written nor expired, only an unknown value is expired.</p>
    *
    * @param request    the page request.
    * @param resolution the resolved mode for this page.
    *
    * @return the cookie to add to the response, or {@code null} if none is needed.
    */
   public static Cookie getCookieUpdate(HttpServletRequest request, Resolution resolution) {
      Boolean remembered = readCookie(request);

      if(!SecurityEngine.getSecurity().isSecurityEnabled()) {
         return remembered == null && hasCookie(request) ? createCookie(request, "", 0) : null;
      }

      if(resolution.byUser()) {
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

   private static final Logger LOG = LoggerFactory.getLogger(ShellDarkMode.class);
}
