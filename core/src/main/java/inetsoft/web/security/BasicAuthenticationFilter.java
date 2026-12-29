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

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.internal.license.LicenseManager;
import inetsoft.sree.RepletRepository;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.sree.web.ActiveSessionInfo;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import inetsoft.uql.XPrincipal;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.admin.model.ImmutableNameLabelTuple;
import inetsoft.web.admin.model.NameLabelTuple;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.apache.commons.codec.binary.Base64;
import org.owasp.encoder.Encode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.PrintWriter;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Filter that handles HTTP basic authentication.
 */
public class BasicAuthenticationFilter extends AbstractSecurityFilter {
   public BasicAuthenticationFilter(SessionLicenseServiceProvider sessionLicenseServiceProvider,
                                    AuthenticationService authenticationService)
   {
      super(sessionLicenseServiceProvider, authenticationService);
   }

   private static boolean userCountExceed(Principal user) {
      int max = getOrganizationMaxUser();

      if(max == 0 || !(user instanceof SRPrincipal)) {
         return false;
      }

      String orgId = ((SRPrincipal) user).getOrgId();
      boolean defaultOrg = Organization.getDefaultOrganizationID().equals(orgId);
      List<SRPrincipal> users = SecurityEngine.getSecurity().getActivePrincipalList();
      OrganizationManager instance = OrganizationManager.getInstance();
      List<IdentityID> orgUsers = new ArrayList<>();
      Set<IdentityID> userNames = new HashSet<>();

      for(SRPrincipal principal : users) {
         if(!Tool.equals(orgId, principal.getOrgId())) {
            continue;
         }

         IdentityID identityID = IdentityID.getIdentityIDFromKey(principal.getName());
         userNames.add(identityID);

         if(!orgUsers.contains(identityID) && (instance.isOrgAdmin(identityID) ||
            defaultOrg && instance.isSiteAdmin(identityID)))
         {
            orgUsers.add(identityID);
         }
      }

      max = orgUsers.isEmpty() ? max - 1 : max;
      return userNames.size() > max;
   }

   private static int getOrganizationMaxUser() {
      int maxUser = 0;
      String userCount = SreeEnv.getProperty("max.user.count", false, true);

      if(userCount != null) {
         maxUser = Integer.parseInt(userCount);
      }

      return maxUser;
   }

   @Override
   public void doFilter(ServletRequest request, ServletResponse response,
                        FilterChain chain) throws IOException, ServletException
   {
      HttpServletRequest httpRequest = (HttpServletRequest) request;
      String header = httpRequest.getHeader("Authorization");
      boolean authorized = true;
      String message = null;
      int status = HttpServletResponse.SC_UNAUTHORIZED;
      List<NameLabelTuple> loginAsUsers = null;
      List<ActiveSessionInfo> activeSessions = null;
      boolean sessionsExceeded = false;
      boolean authenticationFailure = false;
      IdentityID loginUser = null;
      boolean login = false;
      // set when this request verified a password through a full authentication, so that the
      // session it ends up with can remember (as a fingerprint only) what was verified
      String verifiedPassword = null;
      String verifiedPrincipalName = null;

      if(header != null && header.toLowerCase().startsWith("basic ") &&
         !isPublicApi(httpRequest))
      {
         login = true;
         Catalog catalog = Catalog.getCatalog();
         authorized = false;
         header = new String(Base64.decodeBase64(header.substring(6)), StandardCharsets.US_ASCII);
         int index = header.indexOf(':');

         if(index >= 0) {
            String userKey = header.substring(0, index);
            String password = header.substring(index + 1);

            try {
               userKey = URLDecoder.decode(userKey, StandardCharsets.UTF_8);
               password = URLDecoder.decode(header.substring(index + 1), StandardCharsets.UTF_8);
            }
            catch(Exception ignore) {
            }

            String loginAsUserKey = httpRequest.getHeader("LoginAsUser");

            try {
               loginAsUserKey = URLDecoder.decode(loginAsUserKey, StandardCharsets.UTF_8);
            }
            catch(Exception ignore) {
            }

            String sessionToReplace = httpRequest.getHeader("SessionToReplace");
            boolean firstLogin = "true".equals(httpRequest.getHeader("FirstLogin"));

            HttpSession session = httpRequest.getSession(false);
            String headerOrgID = httpRequest.getHeader("X-Inetsoft-Organization-ID");

            if(session != null) {
               Principal principal = SUtil.getPrincipal(httpRequest);

               IdentityID pId = principal == null ? null : IdentityID.getIdentityIDFromKey(principal.getName());
               loginUser = pId;

               // a live session is reused only for the password that was verified when it was
               // created; any other password (or a session with no record of one) goes through
               // the authentication below, like another user's login does (Bug #84134)
               if(pId != null && isVerifiedSessionPassword(session, principal, password) &&
                  (isSessionUser(pId, new IdentityID(userKey, pId.orgID)) &&
                  (loginAsUserKey == null || loginAsUserKey.isEmpty() ||
                     loginAsUserKey.equals(pId.convertToKey()) || loginAsUserKey.equals(pId.name) ||
                     isSessionUser(pId, getLoginAsUserID(loginAsUserKey, pId.orgID)))) &&
                  (headerOrgID == null || headerOrgID.isEmpty() || headerOrgID.equalsIgnoreCase(pId.orgID)))
               {
                  authorized = true;
               }
               else if(principal != null) {
                  logout(request);
               }
            }

            if(!authorized) {
               try {
                  SecurityProvider provider = getSecurityProvider();
                  String locale = httpRequest.getHeader("Inetsoft-Locale");
                  boolean loginAs = "on".equals(SreeEnv.getProperty("login.loginAs"))
                     && !provider.isVirtual();
                  Cookie[] cookies = ((HttpServletRequest) request).getCookies();
                  Cookie orgCookie = cookies == null ? null :
                     Arrays.stream(cookies).filter(c -> c.getName().equals(ORG_COOKIE))
                        .findFirst().orElse(null);

                  if(headerOrgID != null &&
                     (orgCookie == null || !orgCookie.getValue().equals(headerOrgID)))
                  {
                     orgCookie = new Cookie(ORG_COOKIE, headerOrgID);
                     final String sameSite = SreeEnv.getProperty("same.site", "Lax");

                     if(isSecurityAllowIframe() || "none".equalsIgnoreCase(sameSite)) {
                        orgCookie.setAttribute("SameSite", "None");
                        orgCookie.setSecure(true);
                     }

                     ((HttpServletResponse) response).addCookie(orgCookie);
                  }

                  String recordedOrgID = orgCookie == null ?
                     Organization.getDefaultOrganizationID() : orgCookie.getValue();

                  if(!SUtil.isMultiTenant()) {
                     recordedOrgID = Organization.getDefaultOrganizationID();
                  }

                  //check all equalsIgnoreCase to ensure found organization is correct
                  IdentityID properUserID = new IdentityID(userKey, recordedOrgID);
                  AuthenticationChain authc = SecurityEngine.getSecurity().getAuthenticationChain().orElse(null);
                  String providerName = "";

                  if(authc != null && SecurityEngine.getSecurity().isSecurityEnabled()) {
                     for(AuthenticationProvider p : authc.getProviders()) {
                        try {
                           User providerUser = p.getUser(properUserID);

                           if(providerUser != null) {
                              // a provider may match the org ignoring case (e.g. the database
                              // provider with security.user.caseSensitive=false); record the
                              // provider's stored org id so the session never carries a
                              // non-canonical one (Bug #77081). Prefer the id on the returned
                              // user; scan the provider's orgs only for providers that echo it.
                              String storedOrgID = AuthenticationService.getStoredOrganizationID(
                                 providerUser, properUserID.orgID);

                              if(storedOrgID == null) {
                                 storedOrgID = getStoredOrganizationID(p, properUserID.orgID);
                              }

                              if(storedOrgID != null && !storedOrgID.equals(properUserID.orgID)) {
                                 properUserID = new IdentityID(properUserID.name, storedOrgID);
                                 recordedOrgID = storedOrgID;
                              }

                              providerName = p.getProviderName();
                              break;
                           }

                           String originalOrg = properUserID.orgID;

                           for(String sameOrg : p.getOrganizationIDs()) {
                              if(sameOrg.equalsIgnoreCase(originalOrg)) {
                                 IdentityID userID = new IdentityID(properUserID.name, sameOrg);

                                 boolean found;

                                 try {
                                    // goes through the chain, so a failure is not
                                    // necessarily from p
                                    found = provider.getUser(userID) != null;
                                 }
                                 catch(RuntimeException e) {
                                    if(e instanceof inetsoft.util.ShutdownException) {
                                       throw e;
                                    }

                                    LOG.warn("Failed to look up user {} through the " +
                                             "authentication chain: {}", userID, e.toString());
                                    LOG.debug("Chain user lookup failure", e);
                                    found = false;
                                 }

                                 if(found) {
                                    properUserID = userID;
                                    recordedOrgID = sameOrg;
                                    providerName = p.getProviderName();
                                    break;
                                 }
                              }
                           }

                           if(!providerName.isEmpty()) {
                              break;
                           }
                        }
                        catch(RuntimeException e) {
                           // only decides the provider name/org id to record; a provider that
                           // cannot answer is treated as not owning the user (Bug #79268)
                           if(e instanceof inetsoft.util.ShutdownException) {
                              throw e;
                           }

                           AuthenticationChain.warnSkippedProvider(p, properUserID, e);
                        }
                     }
                  }

                  XPrincipal principal = null;

                  if(sessionToReplace != null && !sessionToReplace.isEmpty()) {
                     // Site admin is replacing an existing session: authenticate without
                     // creating a session, then create the session with the replacement.
                     //check if user belongs to self org if not provided an organization via redirect
                     if(SUtil.isMultiTenant() &&
                        recordedOrgID.equalsIgnoreCase(Organization.getDefaultOrganizationID()))
                     {
                        IdentityID selfUser = new IdentityID(userKey, Organization.getSelfOrganizationID());
                        loginUser = selfUser;
                        principal = authenticate(request, selfUser, password, null, locale, false);
                     }

                     if(principal == null) {
                        principal = authenticate(request, properUserID, password, null, locale, false);
                        loginUser = properUserID;
                     }

                     if(principal != null) {
                        if(!OrganizationManager.getInstance().isSiteAdmin(principal)) {
                           // Only site administrators are allowed to terminate existing sessions.
                           // Reject the request to prevent unauthorized session termination.
                           message = catalog.getString("viewer.securityexception");
                        }
                        else {
                           String token = principal.getProperty(SUtil.TICKET);
                           principal.setProperty(SUtil.TICKET, null);
                           principal.setProperty(SUtil.LONGON_TIME, System.currentTimeMillis() + "");
                           request.setAttribute(SUtil.TICKET, DefaultTicket.parse(token));
                           principal.setProperty("showGettingStated", "true");
                           principal.setProperty("curr_provider_name", providerName);
                           createSession(request, (SRPrincipal) principal, sessionToReplace);
                           authorized = true;
                           verifiedPassword = password;
                           verifiedPrincipalName = principal.getName();
                        }
                     }
                     else {
                        message = catalog.getString("Invalid user name / password pair");
                     }
                  }
                  else {
                     //check if user belongs to self org if not provided an organization via redirect
                     if(SUtil.isMultiTenant() &&
                        recordedOrgID.equalsIgnoreCase(Organization.getDefaultOrganizationID()))
                     {
                        IdentityID selfUser = new IdentityID(userKey, Organization.getSelfOrganizationID());
                        loginUser = selfUser;

                        principal =
                           authenticate(request, selfUser, password, null, locale, true);
                     }

                     if(principal == null) {
                        principal =
                           authenticate(request, properUserID, password, null, locale, true);
                        loginUser = properUserID;
                     }

                     IdentityID loginAsUser = IdentityID.getIdentityIDFromKey(loginAsUserKey);

                     if(principal != null) {
                        authorized = true;
                        verifiedPassword = password;
                        verifiedPrincipalName = principal.getName();
                        principal.setProperty("curr_provider_name", providerName);


                        if(provider.checkPermission(
                           principal, ResourceType.LOGIN_AS, "*", ResourceAction.ACCESS) &&
                           loginAs)
                        {
                           if(firstLogin) {
                              message = "showLoginAs";
                              status = HttpServletResponse.SC_OK;
                              authorized = false;
                              loginAsUsers = getLoginAsUsers(principal, provider, recordedOrgID);

                           }
                           else if(loginAsUserKey != null && !loginAsUserKey.trim().isEmpty() &&
                              provider.getUser(loginAsUser) == null)
                           {
                              message = catalog.getString("Invalid login name");
                              authorized = false;
                           }
                           else {
                              if(checkLoginAs(principal, provider, loginAsUser)) {
                                 authenticate(
                                    request, new IdentityID(userKey, recordedOrgID), password,
                                    loginAsUser, locale, true);
                              }
                              else {
                                 message = catalog.getString("viewer.securityexception");
                                 authorized = false;
                              }
                           }
                        }

                        if(userCountExceed(principal)) {
                           logout(request);
                           authorized = false;
                           message = catalog.getString("common.limited.user",
                              getOrganizationMaxUser());
                        }
                     }
                     else {
                        message = catalog.getString("Invalid user name / password pair");
                     }
                  }
               }
               catch(AuthenticationFailureException e) {
                  if(e.getReason() == AuthenticationFailureReason.SESSION_EXCEEDED_ADMIN) {
                     sessionsExceeded = true;
                     activeSessions = e.getActiveSessions();
                  }
                  else {
                     message = Encode.forHtml(e.getMessage());
                     authenticationFailure = true;
                  }
                  // don't log, audited
               }
            }
         }
      }

      if(authorized) {
         if(login) {
            LOG.debug("user {} authorized", loginUser == null ? "" : loginUser.getLabel());
         }

         if(verifiedPassword != null) {
            rememberVerifiedPassword(httpRequest, verifiedPrincipalName, verifiedPassword);
         }

         chain.doFilter(request, response);
      }
      else {
         HttpServletResponse httpResponse = (HttpServletResponse) response;
         LOG.debug("user {} Authentication failed: message\"{}\", code: {}", loginUser == null ? "" : loginUser.getLabel(), message, status);
         if(sessionsExceeded) {
            httpResponse.setStatus(HttpServletResponse.SC_OK);
            httpResponse.setContentType("application/json");
            httpResponse.setCharacterEncoding("utf-8");

            try(PrintWriter writer = httpResponse.getWriter()) {
               AuthenticationResponse body = AuthenticationResponse.builder()
                  .sessionsExceeded(true)
                  .activeSessions(activeSessions)
                  .build();
               new ObjectMapper().writeValue(writer, body);
            }
         }
         else if(loginAsUsers != null) {
            httpResponse.setStatus(HttpServletResponse.SC_OK);
            httpResponse.setContentType("application/json");

            try(PrintWriter writer = httpResponse.getWriter()) {
               AuthenticationResponse body = AuthenticationResponse.builder()
                  .message(message)
                  .logInAs(true)
                  .users(loginAsUsers)
                  .build();
               new ObjectMapper().writeValue(writer, body);
            }
         }
         else if(!"XMLHttpRequest".equalsIgnoreCase(httpRequest.getHeader("X-Requested-With")))
         {
            httpResponse.setStatus(status);
            httpResponse.setCharacterEncoding("UTF-8");

            if(authenticationFailure) {
               httpResponse.setHeader("WWW-Authenticate", "Basic realm=\"InetSoft\"");
            }

            try(PrintWriter writer = httpResponse.getWriter()) {
               writer.print(Encode.forHtml(message));
            }
         }
         else {
            httpResponse.setStatus(status);
            httpResponse.setContentType("application/json");
            httpResponse.setCharacterEncoding("utf-8");

            try(PrintWriter writer = httpResponse.getWriter()) {
               AuthenticationResponse body = AuthenticationResponse.builder()
                  .message(message)
                  .build();
               new ObjectMapper().writeValue(writer, body);
            }
         }
      }
   }

   /**
    * Determines if the password of a Basic request is the one that was verified when the
    * principal of the session logged in through this filter. A session that has no record of a
    * verified password (created by another mechanism, or by another node), or whose record is
    * for another principal, never matches, so its Basic request is authenticated in full.
    */
   private boolean isVerifiedSessionPassword(HttpSession session, Principal principal,
                                             String password)
   {
      if(principal == null) {
         return false;
      }

      try {
         Object fingerprint = session.getAttribute(SessionCredentialFingerprint.ATTRIBUTE);
         return fingerprint instanceof SessionCredentialFingerprint &&
            ((SessionCredentialFingerprint) fingerprint).matches(principal.getName(), password);
      }
      catch(IllegalStateException e) {
         // invalidated session
         return false;
      }
   }

   /**
    * Records a fingerprint (never the password) of the password this request verified on the
    * session it created, so that a client re-sending the same Basic credentials on that session
    * keeps it (Bug #77081).
    */
   private void rememberVerifiedPassword(HttpServletRequest request, String principalName,
                                         String password)
   {
      HttpSession session = request.getSession(false);

      if(session == null) {
         return;
      }

      SessionCredentialFingerprint fingerprint =
         SessionCredentialFingerprint.create(principalName, password);

      if(fingerprint != null) {
         session.setAttribute(SessionCredentialFingerprint.ATTRIBUTE, fingerprint);
      }
   }

   /**
    * Determines if a requested user id refers to the user of the existing session. An exact
    * match does. A match that differs only by case does only when the security provider
    * resolves the requested id to the session's stored id (e.g. the database provider with
    * security.user.caseSensitive=false), so a case-insensitive provider keeps reusing the
    * session while a case-sensitive one never lets a case variant take it over (Bug #77081).
    */
   private boolean isSessionUser(IdentityID sessionUser, IdentityID requested) {
      if(sessionUser.equals(requested)) {
         return true;
      }

      if(!sessionUser.equalsIgnoreCase(requested)) {
         return false;
      }

      try {
         SecurityProvider provider = getSecurityProvider();
         User user = provider == null ? null : provider.getUser(requested);
         return user != null && sessionUser.equals(user.getIdentityID());
      }
      catch(Exception e) {
         LOG.debug("Failed to get the stored id of user: {}", requested, e);
         return false;
      }
   }

   private static IdentityID getLoginAsUserID(String loginAsUserKey, String orgID) {
      return loginAsUserKey.contains(IdentityID.KEY_DELIMITER) ?
         IdentityID.getIdentityIDFromKey(loginAsUserKey) : new IdentityID(loginAsUserKey, orgID);
   }

   /**
    * Gets the provider's stored id of the given organization: the exact id if the provider
    * lists it, otherwise the one that matches ignoring case, or <tt>null</tt> if none matches.
    */
   private static String getStoredOrganizationID(AuthenticationProvider provider, String orgID) {
      String[] orgIDs = orgID == null ? null : provider.getOrganizationIDs();

      if(orgIDs == null) {
         return null;
      }

      String match = null;

      for(String id : orgIDs) {
         if(orgID.equals(id)) {
            return id;
         }

         if(match == null && orgID.equalsIgnoreCase(id)) {
            match = id;
         }
      }

      return match;
   }

   private List<NameLabelTuple> getLoginAsUsers(Principal principal, SecurityProvider provider,
                                                String orgId)
   {
      boolean siteAdmin = OrganizationManager.getInstance().isSiteAdmin(principal);

      return Arrays.stream(provider.getUsers())
         .filter(u -> !u.equals(IdentityID.getIdentityIDFromKey(principal.getName())))
         // a user that can't be checked is not offered
         .filter(u -> Boolean.TRUE.equals(AuthenticationChain.lookupListedUser(
            provider, u, () -> checkLoginAs(principal, provider, u))))
         .map(u -> new NameLabelTuple.Builder()
            .label(siteAdmin && LicenseManager.isEnterprise() ? (provider.getOrgNameFromID(u.getOrgID()) + ":" + u.getName()) : u.getName())
            .name(u.convertToKey())
            .build()
         )
         .sorted(Comparator.comparing(ImmutableNameLabelTuple::label))
         .collect(Collectors.toList());
   }

   private boolean checkLoginAs(Principal principal, SecurityProvider provider, IdentityID user) {
      boolean siteAdmin = OrganizationManager.getInstance().isSiteAdmin(principal);
      String userOrgId = OrganizationManager.getInstance().getUserOrgId(principal);

      if(!siteAdmin && !Tool.equals(userOrgId, user.getOrgID())) {
         return false;
      }

      if(!siteAdmin && OrganizationManager.getInstance().isSiteAdmin(user)) {
         return false;
      }

      return provider.checkPermission(
         principal, ResourceType.SECURITY_USER, user.convertToKey(), ResourceAction.ADMIN);
   }

   private SecurityProvider provider;
   private static final Logger LOG = LoggerFactory.getLogger(BasicAuthenticationFilter.class);
}
