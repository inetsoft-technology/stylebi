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
package inetsoft.web.security;

import com.google.common.util.concurrent.Striped;
import inetsoft.report.internal.LicenseException;
import inetsoft.report.internal.UnlicensedUserNameException;
import inetsoft.sree.*;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.sree.web.*;
import inetsoft.uql.XPrincipal;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.util.audit.SessionRecord;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.locks.Lock;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Base class for filters that handle authenticating the remote user against the security
 * provider.
 */
public abstract class AbstractSecurityFilter
   implements Filter, SessionAccessDispatcher.SessionAccessListener
{
   public AbstractSecurityFilter(SessionLicenseServiceProvider sessionLicenseServiceProvider,
                                 AuthenticationService authenticationService)
   {
      this.sessionLicenseServiceProvider = sessionLicenseServiceProvider;
      this.authenticationService = authenticationService;
   }

   @Override
   public void init(FilterConfig config) throws ServletException {
      try {
         Method method = getClass().getDeclaredMethod(
            "sessionAccessed", SessionAccessDispatcher.SessionAccessEvent.class);

         if(method != null) { // overridden, add listener
            SessionAccessDispatcher.addListener(this);
            sessionAccessRegistered = true;
         }
      }
      catch(NoSuchMethodException ignore) { // NOSONAR not overridden, valid state
      }
   }

   @Override
   public void destroy() {
      if(sessionAccessRegistered) {
         SessionAccessDispatcher.removeListener(this);
      }
   }

   /**
    * Authenticates a user.
    *
    * @param request      the HTTP request object.
    * @param userName     the login of the user.
    * @param password     the password of the user.
    * @param loginAsUser  user being logged in as
    * @param locale       the locale for the user.
    *
    * @return a principal identifying the authenticated user.
    *
    * @throws AuthenticationFailureException if the user could not be authenticated.
    */
   protected SRPrincipal authenticate(ServletRequest request, IdentityID userName, String password,
                                      IdentityID loginAsUser, String locale)
      throws AuthenticationFailureException
   {
      return authenticate(request, userName, password, loginAsUser, locale, true);
   }

   protected SRPrincipal authenticate(ServletRequest request, IdentityID userID, String password,
                                      IdentityID loginAsUser, String locale, boolean createSession)
      throws AuthenticationFailureException
   {
      SRPrincipal principal;
      logout(request, false);

      HttpServletRequest httpRequest = (HttpServletRequest) request;
      RequestUriInfo uriInfo = new RequestUriInfo(httpRequest);

      try {
         principal = (SRPrincipal) authenticationService.authenticate(
            userID, loginAsUser, password, request.getRemoteHost(), uriInfo.getRemoteIp(),
            httpRequest.getServerName(), locale, request.getLocale(), false, true, httpRequest.getSession(true).getId(),
            uriInfo.getRequestedUri());
      }
      catch(Exception e) {
         LOG.error("Failed to authenticate user", e);
         throw new AuthenticationFailureException(
            AuthenticationFailureReason.GENERIC_ERROR,
            "Failed to authenticate user", e);
      }

      if(principal != null && createSession) {
         String token = principal.getProperty(SUtil.TICKET);
         principal.setProperty(SUtil.TICKET, null);
         principal.setProperty(SUtil.LONGON_TIME, System.currentTimeMillis() + "");
         request.setAttribute(SUtil.TICKET, DefaultTicket.parse(token));
         principal.setProperty("showGettingStated", "true");
         createSession(request, principal);
      }

      return principal;
   }

   /**
    * Authenticates the remote user as an anonymous user.
    *
    * @param request the HTTP request object.
    *
    * @return a principal that identifies the anonymous user.
    *
    * @throws AuthenticationFailureException if the anonymous user session could not be
    *                                        created.
    */
   @SuppressWarnings({ "RedundantThrows", "WeakerAccess" })
   protected SRPrincipal authenticateAnonymous(ServletRequest request)
      throws AuthenticationFailureException
   {

      IdentityID anonID = new IdentityID(ClientInfo.ANONYMOUS,
         getCookieRecordedOrgID((HttpServletRequest) request));
      ClientInfo info = createClientInfo(anonID, request);
      return (SRPrincipal) authenticationService.authenticate(info, null);
   }

   protected String getCookieRecordedOrgID(HttpServletRequest request) {
      Cookie[] cookies = request.getCookies();

      return cookies == null ? Organization.getDefaultOrganizationID() :
         Arrays.stream(cookies).filter(c -> c.getName().equals(ORG_COOKIE))
            .map(Cookie::getValue).findFirst().orElse(Organization.getDefaultOrganizationID());
   }

   protected String[] getSSODefaultRole() {
      return SUtil.isMultiTenant() ? new String[0] :
         Tool.split(SreeEnv.getProperty("sso.default.roles"), ',');
   }

   /**
    * Resolves a role name from an SSO default-role property into a role identity.
    *
    * <p>On a single tenant install every role lives in the default organization, except the
    * built-in Administrator, which is the global (org-less) system administrator role.
    *
    * <p>On a multi tenant install the role is scoped to the organization the user is signing in
    * to; stamping it with the default organization would grant a role owned by another tenant.
    * Names that would confer administrator rights beyond that organization are ignored -- see
    * {@link #isAssignableSSODefaultRole}.
    *
    * @param role      the role name from the property.
    * @param principal the principal being logged in.
    *
    * @return the role identity, or {@code null} if the name must not be granted.
    */
   protected IdentityID getSSODefaultRoleID(String role, SRPrincipal principal) {
      if(!SUtil.isMultiTenant()) {
         return "Administrator".equals(role) ? new IdentityID(role, null) :
            new IdentityID(role, Organization.getDefaultOrganizationID());
      }

      String orgID = principal.getOrgId();

      if(orgID == null) {
         // neither guess is safe: a null org is the global scope, and the default organization is
         // the most privileged tenant. Drop the name rather than grant either.
         LOG.warn("Ignoring role \"{}\" in the SSO default roles: the organization being signed " +
                     "in to is unknown.", role);
         return null;
      }

      IdentityID roleID = new IdentityID(role, orgID);
      SecurityProvider provider = getSecurityProvider();

      if(provider != null && !isAssignableSSODefaultRole(provider, roleID)) {
         LOG.warn("Ignoring administrator role \"{}\" in the SSO default roles: administrator " +
                     "roles cannot be granted to organization {}.", role, orgID);
         return null;
      }

      return roleID;
   }

   /**
    * Determines whether a role may be granted through an SSO default-role property.
    *
    * @param provider the security provider.
    * @param roleID   the org-scoped role identity.
    *
    * @return {@code false} if granting the role would confer administrator rights.
    */
   private boolean isAssignableSSODefaultRole(SecurityProvider provider, IdentityID roleID) {
      // the built-in Administrator and Organization Administrator roles are seeded org-less, so an
      // org-scoped key never resolves to them (AuthenticationChain only consults a provider that
      // returns non-null from getRole(), which is an exact name+org lookup). Test the global form
      // by name so those two names are refused whatever organization is signing in.
      IdentityID globalID = new IdentityID(roleID.name, null);

      if(provider.isSystemAdministratorRole(globalID) ||
         provider.isOrgAdministratorRole(globalID))
      {
         return false;
      }

      // an org-scoped role flagged as system administrator bypasses permission checks in EVERY
      // organization, because DefaultCheckPermissionStrategy short-circuits on any resolved
      // sysadmin role, so it is not assignable either.
      //
      // An org-scoped ORGANIZATION administrator role is deliberately still allowed: it confers
      // admin rights only inside the user's own organization, which is what a self-service signup
      // flow wants for the first user of a new organization.
      return !provider.isSystemAdministratorRole(roleID);
   }

   /**
    * Create a session and add an audit login record when logging in with SSO
    */
   protected SRPrincipal createSSOSession(HttpServletRequest request,
                                   SRPrincipal principal) throws AuthenticationFailureException
   {
      final IdentityID pId = principal == null ? null : IdentityID.getIdentityIDFromKey(principal.getName());

      // the identity provider may still admit a user that the directory reports as disabled
      if(isDirectoryDisabled(pId)) {
         LOG.warn("Sign in refused, the account of user {} is disabled in the directory", pId);
         throw new AuthenticationFailureException(AuthenticationFailureReason.INVALID_CREDENTIALS);
      }

      final IdentityID[] currentRoles = principal.getRoles();
      final String[] roles = getSSODefaultRole();
      final SRPrincipal ssoPrincipal = principal;
      IdentityID[] defRoles = Arrays.stream(roles)
         .map(role -> getSSODefaultRoleID(role, ssoPrincipal))
         .filter(Objects::nonNull)
         .toArray(IdentityID[]::new);
      final IdentityID[] newRoles =
         Stream.concat(Arrays.stream(defRoles), Arrays.stream(currentRoles)).toArray(IdentityID[]::new);
      principal.setRoles(newRoles);
      final ClientInfo info = createClientInfo(principal.getIdentityID(), request);
      // Wrap in DestinationUserNameProviderPrincipal (as SSOPrincipalFilter already does for its
      // own SSO flow) so that mutable per-session state like isProfiling()/setProfiling() is
      // backed by the live, distributed session attribute map instead of a plain in-memory field
      // that would otherwise silently diverge from the version other requests/connections see.
      principal = new DestinationUserNameProviderPrincipal(principal, info);
      createSession(request, principal);
      authenticationService.authenticate(info, principal);
      SUtil.loginRecord(request, pId, true, null);
      return principal;
   }

   /**
    * Creates a session for the specified user and request.
    *
    * @param request   the HTTP request object.
    * @param principal a principal that identifies the remote user.
    *
    * @throws AuthenticationFailureException if a session could not be created.
    */
   protected void createSession(ServletRequest request, SRPrincipal principal)
      throws AuthenticationFailureException
   {
      createSession(request, principal, null);
   }

   /**
    * Creates a session for the specified user and request, optionally terminating an existing
    * session first if the session limit is reached.
    *
    * @param request            the HTTP request object.
    * @param principal          a principal that identifies the remote user.
    * @param sessionIdToReplace the session ID (as returned by
    *                           {@link inetsoft.uql.XPrincipal#getSessionID()}) of an existing
    *                           session to terminate when the limit is reached, or {@code null}
    *                           for standard behaviour.
    *
    * @throws AuthenticationFailureException if a session could not be created.
    */
   protected void createSession(ServletRequest request, SRPrincipal principal,
                                String sessionIdToReplace)
      throws AuthenticationFailureException
   {
      HttpServletRequest httpRequest = (HttpServletRequest) request;
      HttpSession session = httpRequest.getSession(true);
      SessionLicenseManager sessionLicenseManager =
         sessionLicenseServiceProvider.getSessionLicenseManager();
      DestinationUserNameProviderPrincipal bound = null;
      Lock bindLock = null;
      boolean created = false;

      try {
         if(sessionLicenseManager != null) {
            int userSessionTimeout = SUtil.getUserSessionTimeout();

            // @by stephenwebster, For Bug #27464
            // log out timed out sessions prior to adding a new session to prevent old
            // user sessions from being orphaned inside the license manager.
            // The RequestPrincipalFilter keeps the current sessions principal access time updated
            if(userSessionTimeout > 0) {
               Set<SRPrincipal> activeSessions = sessionLicenseManager.getActiveSessions();

               for(SRPrincipal userSession : activeSessions) {
                  long userLastAccess = userSession.getLastAccess();

                  if(System.currentTimeMillis() - userLastAccess > userSessionTimeout) {
                     authenticationService.logout(userSession, request.getRemoteHost(), "", true);
                  }
               }
            }
         }

         // For anonymous localhost clients, evict all prior sessions from the same client
         // before creating a new one. Each pre-cookie request (e.g. in Docker at localhost)
         // creates a new HTTP session and consumes a license slot; evicting here prevents
         // accumulation. Non-localhost clients are handled by the per-client session cap
         // below, which respects the configurable maxSessions limit and avoids evicting
         // sessions from other users behind the same corporate NAT/proxy.
         if(isAnonymousPrincipal(principal) && !isNonlocalClient(principal)) {
            SecurityEngine.getSecurity().getActivePrincipalList().stream()
               .filter(p -> p != principal && isSameClient(principal, p))
               .forEach(p -> authenticationService.logout(p, p.getUser().getIPAddress(), ""));
         }

         // Bind the principal to its HTTP session before the license manager takes its copy.
         // In a cluster the license map serializes the principal on put, and only a copy that
         // carries the session id reads the distributed lastAccess kept current by
         // RequestPrincipalFilter. An unbound copy stays frozen at the login time and the sweep
         // above logs out active users (Bug #77029). setAttribute() below repeats this as a no-op.
         // Binding copies the principal's properties into the session attribute map, so it is
         // undone below if the session is not created, e.g. the license rejects the user. A
         // later login in the same HTTP session would read them otherwise (Bug #77219). Logins
         // in the same HTTP session are serialized so that one does not take the entries of
         // another login in progress as the values to put back.
         if(principal instanceof DestinationUserNameProviderPrincipal dunpp) {
            if(session.getId() != null) {
               bindLock = SESSION_BIND_LOCKS.get(session.getId());
               bindLock.lock();
            }

            if(dunpp.bindHttpSession(session.getId())) {
               bound = dunpp;
            }
         }

         if(sessionIdToReplace != null) {
            authenticationService.addSession(principal, sessionIdToReplace);
         }
         else {
            authenticationService.addSession(principal);
         }

         session.setAttribute(RepletRepository.PRINCIPAL_COOKIE, principal);
         created = true;

         if(bound != null) {
            bound.commitHttpSession();
         }

         // Mark anonymous sessions as fresh so they can be invalidated on error responses
         if(isAnonymousPrincipal(principal)) {
            session.setAttribute(FRESH_ANONYMOUS_SESSION_ATTR, Boolean.TRUE);
         }
      }
      catch(SessionsExceededException e) {
         throw new AuthenticationFailureException(
            AuthenticationFailureReason.SESSION_EXCEEDED_ADMIN,
            "Session limit reached",
            e.getActiveSessions());
      }
      catch(UnlicensedUserNameException e) {
         throw new AuthenticationFailureException(
            AuthenticationFailureReason.NOT_NAMED_USER,
            // message is already localized in SessionLicenseService
            e.getMessage());
      }
      catch(LicenseException e) {
         // swallow license exception to avoid leaking details to SSO filters
         throw new AuthenticationFailureException(
            AuthenticationFailureReason.SESSION_EXCEEDED,
            Catalog.getCatalog(principal).getString("login.error.sessions.exceeded"));
      }
      catch(Exception thrown) {
         throw new AuthenticationFailureException(
            AuthenticationFailureReason.GENERIC_ERROR,
            Catalog.getCatalog(principal).getString("login.error.sessions.failed"), thrown);
      }
      finally {
         try {
            if(!created && bound != null) {
               bound.unbindHttpSession();
            }
         }
         catch(Exception e) {
            // keep the reason the session was not created
            LOG.error("Failed to unbind the principal from HTTP session {}", session.getId(), e);
         }
         finally {
            if(bindLock != null) {
               bindLock.unlock();
            }
         }
      }

      if(isNonlocalClient(principal)) {
         int maxSessions = 5;

         String property = SreeEnv.getProperty("http.session.maxPerClient");

         if(property != null) {
            try {
               maxSessions = Integer.parseInt(property);
            }
            catch(NumberFormatException e) {
               LOG.error("Invalid value for http.session.maxPerClient: {}", property, e);
            }
         }

         // The list holds copies deserialized from the cluster map, so the new login must be
         // recognised by its identity (name and secure id), not by reference, or it counts itself
         // and the limit trips one login early (Bug #81146). The copies were stored before their
         // HTTP session existed, so their own last access is the login time; rank them by the
         // session's live last access instead, or the oldest login is evicted rather than the
         // least recently used one.
         Map<SRPrincipal, Long> lastAccess = new HashMap<>();
         List<SRPrincipal> sameClientPrincipals = SecurityEngine.getSecurity().getActivePrincipalList().stream()
            .filter(p -> !isSameLogin(principal, p))
            .filter(p -> isSameClient(principal, p))
            .peek(p -> lastAccess.put(p, getLiveLastAccess(p)))
            .sorted(Comparator.comparing(lastAccess::get)) // Least recently accessed first
            .collect(Collectors.toList());

         if(sameClientPrincipals.size() >= maxSessions) {
            sameClientPrincipals.subList(0, sameClientPrincipals.size() - (maxSessions - 1))
               .forEach(p -> {
                  // a failing eviction of an old session must not fail the new user's login
                  try {
                     authenticationService.logout(
                        p, p.getUser().getIPAddress(), SessionRecord.LOGOFF_SESSION_LIMIT, true,
                        SessionLoggedOutEvent.REASON_LIMIT);
                  }
                  catch(Exception e) {
                     LOG.warn("Failed to log out session of {} over the per-client limit",
                              p.getName(), e);
                  }
               });
         }
      }
   }

   /**
    * Determines if a principal from the active list is the login that is being created, which
    * may be a different copy of the same principal.
    *
    * <p>A service throwaway principal carries the browser login's secure id, so it is intentionally
    * treated as the same login as that browser login.
    */
   private boolean isSameLogin(SRPrincipal principal, SRPrincipal other) {
      return principal == other ||
         principal.getSecureID() == other.getSecureID() &&
         Objects.equals(principal.getName(), other.getName());
   }

   /**
    * Gets the last access of a login. For a principal that is bound to an HTTP session, this is
    * the value kept current by the access listeners; for a copy that is not bound it is read from
    * the session of its client info. A plain principal keeps its own value.
    */
   private long getLiveLastAccess(SRPrincipal principal) {
      if(principal instanceof DestinationUserNameProviderPrincipal dunpp &&
         principal.getUser() != null)
      {
         return dunpp.getSessionLastAccess(principal.getUser().getSession());
      }

      return principal.getLastAccess();
   }

   /**
    * Check if the SRPrincipal exists in the session attributes
    */
   protected boolean hasSession(HttpServletRequest request) {
      return getXPrincipal(request) != null;
   }

   /**
    * Gets the SRPrincipal from the session attributes.
    *
    * @param request the HTTP request object.
    * @return the SRPrincipal if it exists in the session attributes, or null if it does not.
    */
   protected XPrincipal getXPrincipal(HttpServletRequest request) {
      if(request == null) {
         return null;
      }

      final HttpSession session = request.getSession(false);

      if(session != null) {
         try {
            return (SRPrincipal) SUtil.getPrincipal(request);
         }
         catch(IllegalStateException | ClassCastException e) {
            LOG.info("SRPrincipal not found", e);
         }
      }

      return null;
   }

   /**
    * Logs out the user associated with the specified request.
    *
    * @param request the HTTP request object.
    */
   protected void logout(ServletRequest request) {
      logout(request, true);
   }

   /**
    * Logs out the user associated with the specified request.
    *
    * @param request    the HTTP request object.
    * @param invalidate <tt>true</tt> to invalidate the HTTP session.
    */
   private void logout(ServletRequest request, boolean invalidate) {
      HttpSession session = ((HttpServletRequest) request).getSession(false);
      RequestUriInfo uriInfo = new RequestUriInfo((HttpServletRequest) request);

      if(session != null) {
         Principal principal =
            (Principal) session.getAttribute(RepletRepository.PRINCIPAL_COOKIE);

         if(principal != null) {
            authenticationService.logout(principal, uriInfo.getRemoteIp(), "");
         }

         if(invalidate) {
            session.invalidate();
         }
      }
   }

   /**
    * Determines if the directory reports a user as disabled. A user that can't be checked is not
    * reported as disabled.
    */
   protected boolean isDirectoryDisabled(IdentityID user) {
      try {
         SecurityEngine engine = getSecurityEngine();
         SecurityProvider provider = engine == null ? null : engine.getSecurityProvider();
         return user != null && provider != null && provider.isDirectoryDisabled(user);
      }
      catch(Exception e) {
         LOG.warn("Failed to check if user {} is disabled", user, e);
         return false;
      }
   }

   /**
    * Determines if security is enabled.
    *
    * @return <tt>true</tt> if security is enabled; <tt>false</tt> otherwise.
    */
   protected boolean isSecurityEnabled() {
      boolean result = false;

      try {
         SecurityEngine engine = SecurityEngine.getSecurity();

         if(engine != null) {
            SecurityProvider provider = engine.getSecurityProvider();
            result = provider != null && !provider.getAuthenticationProvider().isVirtual();
         }
      }
      catch(Exception e) {
         LOG.error("Failed to get security provider", e);
      }

      return result;
   }

   /**
    * Gets the configured security provider.
    *
    * @return the security provider.
    */
   protected SecurityProvider getSecurityProvider() {
      SecurityProvider provider = null;

      SecurityEngine engine = getSecurityEngine();

      if(engine != null) {
         provider = engine.getSecurityProvider();
      }

      return provider;
   }

   protected SecurityEngine getSecurityEngine() {
      return SecurityEngine.getSecurity();
   }

   protected Map<String, String[]> getQueryParameters(HttpServletRequest request) {
      return Tool.parseQueryString(request.getQueryString());
   }

   /**
    * Gets the path of the requested page.
    *
    * @param request the HTTP request object.
    *
    * @return the path, relative to the server root, for the requested page.
    */
   @SuppressWarnings("WeakerAccess")
   protected String getRequestedPage(HttpServletRequest request) {
      String requested = request.getContextPath() + request.getServletPath();

      if(request.getPathInfo() != null) {
         requested += request.getPathInfo();
      }

      return requested;
   }

   /**
    * Gets the client info for a remote user.
    *
    * @param userID  the user name.
    * @param request the HTTP request object.
    *
    * @return the client info.
    */
   @SuppressWarnings("WeakerAccess")
   protected ClientInfo createClientInfo(IdentityID userID, ServletRequest request) {
      HttpServletRequest httpRequest = (HttpServletRequest) request;
      String remoteAddress = httpRequest.getHeader("X-Original-Forwarded-For");

      if(!StringUtils.hasText(remoteAddress)) {
         remoteAddress = httpRequest.getHeader("X-Forwarded-For");
      }

      if(!StringUtils.hasText(remoteAddress)) {
         remoteAddress = httpRequest.getRemoteAddr();
      }

      return new ClientInfo(userID, remoteAddress,
                            httpRequest.getSession(true).getId(), request.getLocale());
   }

   /**
    * Determines if an HTTP request is for the specified page.
    *
    * @param page    the context-relative path to the page.
    * @param request the HTTP request object.
    *
    * @return {@code true} if the page is being requested; {@code false} otherwise.
    */
   protected boolean isPageRequested(String page, HttpServletRequest request) {
      return pathMatcher.match(request.getContextPath() + page, getRequestedPage(request));
   }

   /**
    * Determines if an HTTP request is for the Enterprise Manager.
    *
    * @param request the HTTP request object.
    *
    * @return {@code true} if the Enterprise Manager is being requested; {@code false}
    *         otherwise.
    */
   protected boolean isEnterpriseManager(HttpServletRequest request) {
      return isPageRequested(emPath, request);
   }

   /**
    * Determines if an HTTP request is for the main application.
    *
    * @param request the HTTP request object.
    *
    * @return {@code true} if the Enterprise Manager is being requested; {@code false}
    *         otherwise.
    */
   protected boolean isApp(HttpServletRequest request) {
      return isPageRequested(appPath, request);
   }

   /**
    * Determines if an HTTP request is for a public resource that does not required authorization.
    *
    * @param request the HTTP request object.
    *
    * @return {@code true} if a public resource is being requested; {@code false} otherwise.
    */
   @SuppressWarnings("BooleanMethodIsAlwaysInverted")
   protected boolean isPublicResource(HttpServletRequest request) {
      return Arrays.stream(publicResources).anyMatch(path -> isPageRequested(path, request)) ||
         ServiceApiSecurityPolicy.get().getPublicPaths().stream()
            .anyMatch(path -> isPageRequested(path, request));
   }

   /**
    * Determines if an HTTP request is for a public web API endpoint.
    *
    * @param request the HTTP request object.
    *
    * @return {@code true} if a public web API is being requested; {@code false} otherwise.
    */
   protected boolean isPublicApi(HttpServletRequest request) {
      return isPageRequested(publicApiPath, request);
   }

   /**
    * Determines if an HTTP request is for the team websocket endpoint.
    *
    * @param request the HTTP request
    *
    * @return {@code true} if the team websocket endpoint is being requested;
    * {@code false} otherwise.
    */
   protected boolean isTeamWebsocketEndpoint(HttpServletRequest request) {
      return isPageRequested(teamWebsocketEndpointPath, request);
   }

   /**
    * Determines if an HTTP request is for a web API endpoint.
    *
    * @param request the HTTP request object.
    *
    * @return {@code true} if a web API is being requested; {@code false} otherwise.
    */
   @SuppressWarnings("WeakerAccess")
   protected boolean isApi(HttpServletRequest request) {
      return isPageRequested(apiPath, request);
   }

   protected boolean isApiImage(HttpServletRequest request) {
      return isPageRequested(apiImagePath, request);
   }

   protected boolean isApiTableExport(HttpServletRequest request) {
      return isPageRequested(apiTableExportPath, request);
   }

   /**
    * Determines if an HTTP request looks like a service request -- either by path
    * ({@link ServiceApiSecurityPolicy#getApiPaths}) or by the presence of the cookie set during
    * service login ({@link ServiceApiSecurityPolicy#getAuthCookieName}). The cookie value is not
    * inspected, so this is only a hint of which filter should look at the request (the service
    * token authentication filter verifies the token itself). It must not be used to skip an
    * authentication or active-session check.
    *
    * @param request the HTTP request object.
    * @return {@code true} if the request is a service request.
    */
   protected boolean isServiceRequest(HttpServletRequest request) {
      String authCookieName = ServiceApiSecurityPolicy.get().getAuthCookieName();
      Cookie[] cookies = request.getCookies();

      if(authCookieName != null && cookies != null) {
         for(Cookie cookie : cookies) {
            if(authCookieName.equals(cookie.getName())) {
               return true;
            }
         }
      }

      return isServiceApiPath(request);
   }

   /**
    * Determines if an HTTP request is for a path of the service API
    * ({@link ServiceApiSecurityPolicy#getApiPaths}).
    *
    * @param request the HTTP request object.
    * @return {@code true} if a service API path is being requested.
    */
   protected boolean isServiceApiPath(HttpServletRequest request) {
      return ServiceApiSecurityPolicy.get().getApiPaths().stream()
         .anyMatch(path -> isPageRequested(path, request));
   }

   @Override
   public void sessionAccessed(SessionAccessDispatcher.SessionAccessEvent event) {
      // NO-OP
   }

   /**
    * Gets all groups inherited by the specified groups.
    *
    * @param groups the list of group names.
    *
    * @return the list of all group names, including those specified in <i>groups</i>.
    */
   @SuppressWarnings("unused")
   protected String[] getAllGroups(String[] groups) {
      List<String> result = new ArrayList<>(Arrays.asList(groups));

      try {
         SecurityProvider security = SecurityEngine.getSecurity().getSecurityProvider();
         Set<String> visited = new HashSet<>(result);
         Deque<String> queue = new ArrayDeque<>(result);

         while(!queue.isEmpty()) {
            String groupName = queue.removeFirst();
            IdentityID groupID = new IdentityID(groupName, OrganizationManager.getInstance().getCurrentOrgID());

            for(String parentGroup : security.getGroupParentGroups(groupID)) {
               if(!visited.contains(groupName)) {
                  result.add(groupName);
                  visited.add(groupName);
                  queue.addLast(groupName);
               }
            }
         }
      }
      catch(Exception e) {
         LOG.error("Failed to get inherited groups", e);
      }

      return result.toArray(new String[0]);
   }

   /**
    * Gets all roles inherited by the specified groups and roles.
    *
    * @param groups the list of group names.
    * @param roles  the list of role names.
    *
    * @return the list of all role names, including those specified in <i>roles</i>.
    */
   @SuppressWarnings("unused")
   protected IdentityID[] getAllRoles(String[] groups, IdentityID[] roles) {
      List<IdentityID> result = new ArrayList<>(Arrays.asList(roles));

      try {
         SecurityProvider security = SecurityEngine.getSecurity().getSecurityProvider();
         Set<IdentityID> visited = new HashSet<>(result);

         for(String groupName : groups) {
            IdentityID groupID = new IdentityID(groupName, OrganizationManager.getInstance().getCurrentOrgID());
            Group group = security.getGroup(groupID);

            if(group != null && group.getRoles() != null) {
               for(IdentityID groupRole : group.getRoles()) {
                  if(!visited.contains(groupRole)) {
                     result.add(groupRole);
                     visited.add(groupRole);
                  }
               }
            }
         }

         Deque<IdentityID> queue = new ArrayDeque<>(result);

         while(!queue.isEmpty()) {
            IdentityID roleID = queue.removeFirst();
            Role role = security.getRole(roleID);

            if(role != null && role.getRoles() != null) {
               for(IdentityID roleRole : role.getRoles()) {
                  if(!visited.contains(roleRole)) {
                     result.add(roleRole);
                     visited.add(roleRole);
                     queue.addLast(roleRole);
                  }
               }
            }
         }
      }
      catch(Exception e) {
         LOG.error("Failed to get inherited roles", e);
      }

      return result.toArray(new IdentityID[0]);
   }

   /**
    * Determines if a authorization redirect should be sent for the specified request. If
    * {@code false} is returned, this method will send a 401 (unauthorized) response.
    *
    * @param request  the HTTP request object.
    * @param response the HTTP response object.
    *
    * @return {@code true} if the redirect response should be sent or {@code false} otherwise.
    *
    * @throws IOException if an I/O error occurs while sending the 401 response.
    */
   protected boolean shouldSendAuthenticationRedirect(HttpServletRequest request,
                                                      HttpServletResponse response)
      throws IOException
   {
      if("XMLHttpRequest".equalsIgnoreCase(request.getHeader("X-Requested-With")) ||
         "Upgrade".equalsIgnoreCase(request.getHeader("Connection")) &&
         "websocket".equalsIgnoreCase(request.getHeader("Upgrade")))
      {
         SUtil.sendError(response, HttpServletResponse.SC_UNAUTHORIZED);
         return false;
      }

      if(!isNavigationRequest(request)) {
         SUtil.sendError(response, HttpServletResponse.SC_UNAUTHORIZED);
         return false;
      }

      return true;
   }

   /**
    * Determines if an HTTP request is a navigation (document) request, i.e. one for which a
    * redirect to an HTML login page is meaningful. A subresource request (script, stylesheet,
    * image, font, ...) hands the response body to the script or style parser instead, so a login
    * page returned for one of those is executed as JavaScript or CSS rather than prompting the
    * user to log in.
    *
    * @param request the HTTP request object.
    *
    * @return {@code true} if the request is a navigation request or its type could not be
    *         determined; {@code false} if it is known to be a subresource request.
    */
   private boolean isNavigationRequest(HttpServletRequest request) {
      // Sec-Fetch-Dest is sent by all current browsers, but only to a trustworthy origin (HTTPS
      // or localhost). Requests without it (plain HTTP origins, older browsers, non-browser
      // clients) are treated as navigation requests, preserving the prior behavior. This is
      // therefore a second line of defense only; a resource that must load without a session has
      // to be listed in publicResources.
      String fetchDest = request.getHeader("Sec-Fetch-Dest");
      return fetchDest == null || Arrays.stream(navigationFetchDestinations)
         .anyMatch(dest -> dest.equalsIgnoreCase(fetchDest));
   }

   protected boolean isAnonymousPrincipal(SRPrincipal principal) {
      if(principal == null || principal.getName() == null) {
         return false;
      }

      return ClientInfo.ANONYMOUS.equals(IdentityID.getIdentityIDFromKey(principal.getName()).getName());
   }

   private boolean isNonlocalClient(SRPrincipal principal) {
      if(principal == null || principal.getUser() == null) {
         return false;
      }

      String ip = principal.getUser().getIPAddress();
      return StringUtils.hasText(ip) && !"localhost".equals(ip) && !"127.0.0.1".equals(ip) &&
         !"0:0:0:0:0:0:0:1".equals(ip) && !"0:0:0:0:0:0:0:0".equals(ip) && !"::1".equals(ip) &&
         !"::".equals(ip);
   }

   private boolean isSameClient(SRPrincipal principal1, SRPrincipal principal2) {
      if(principal1 == null || principal2 == null) {
         return false;
      }

      if(!Objects.equals(principal1.getName(), principal2.getName())) {
         return false;
      }

      if(principal1.getUser() == null || principal2.getUser() == null) {
         return false;
      }

      return Objects.equals(
         principal1.getUser().getIPAddress(), principal2.getUser().getIPAddress());
   }

   boolean isSecurityAllowIframe() {
      return "true".equals(securityAllowIframe.get());
   }

   protected AuthenticationService getAuthenticationService() {
      return authenticationService;
   }

   private final SessionLicenseServiceProvider sessionLicenseServiceProvider;
   private final AuthenticationService authenticationService;

   private final AntPathMatcher pathMatcher = new AntPathMatcher();
   private boolean sessionAccessRegistered = false;

   static final SreeEnv.Value securityAllowIframe =
      new SreeEnv.Value("security.allow.iframe", 10000);
   private static final String emPath = "/em/**"; // NOSONAR not applicable
   private static final String appPath = "/app/**"; // NOSONAR not applicable
   private static final String apiImagePath = "/api/image/**"; // NOSONAR not applicable
   private static final String apiTableExportPath = "/api/table-export/**"; // NOSONAR not applicable
   private static final String apiPath = "/api/**"; // NOSONAR not applicable
   private static final String publicApiPath = "/api/public/**"; // NOSONAR not applicable
   private static final String teamWebsocketEndpointPath = "/reports/**"; // NOSONAR not applicable
   private static final String[] publicResources = {
      "/", "/index.html", "/add-license.html",
      "/error/**",
      "/api/i18n/**",
      "/login.html",
      "/add-license.html",
      "/signup.html",
      "/signupDetail.html",
      "/signup/**",
      "/portal/logo",
      "/portal/favicon",
      "/app/*.js",
      "/app/*.css",
      "/app/*.cur",
      "/app/*.eot",
      "/app/*.ico",
      "/app/*.png",
      "/app/*.svg",
      "/app/*.ttf",
      "/app/*.woff",
      "/app/assets/**",
      // the Enterprise Manager static resources must be public for the same reason as the
      // /app resources above: they are fetched by the browser before a session exists (or after
      // one has been invalidated), and a login page returned in their place is executed by the
      // script or style parser instead of being displayed (Bug #75775)
      "/em/*.js",
      "/em/*.css",
      "/em/*.cur",
      "/em/*.eot",
      "/em/*.ico",
      "/em/*.png",
      "/em/*.svg",
      "/em/*.ttf",
      "/em/*.woff",
      "/em/assets/**",
      // the icon font and cursor images referenced by em/styles.css are emitted into a media
      // subdirectory, which the single-segment patterns above cannot match
      "/em/media/**",
      "/ping",
      "/css/**",
      "/images/**",
      "/js/**",
      "/webjars/**",
      "/sso/jwks",
      "/robots.txt",
   };
   /**
    * The Sec-Fetch-Dest values that identify a request whose response is displayed as a document
    * and for which a redirect to the login page is therefore meaningful.
    */
   private static final String[] navigationFetchDestinations = {
      "document", "iframe", "frame", "embed", "object"
   };
   protected static final String ORG_COOKIE = "X-INETSOFT-ORGID";
   /**
    * Session attribute to mark fresh anonymous sessions that can be invalidated on error responses.
    * Set by {@link AbstractSecurityFilter} during anonymous session creation, read and cleared by
    * {@link DefaultAuthorizationFilter} after processing the request.
    */
   protected static final String FRESH_ANONYMOUS_SESSION_ATTR = "inetsoft.fresh.anonymous.session";
   // serializes the logins of an HTTP session on this node, see createSession()
   private static final Striped<Lock> SESSION_BIND_LOCKS = Striped.lock(64);
   private static final Logger LOG = LoggerFactory.getLogger(AbstractSecurityFilter.class);
}
