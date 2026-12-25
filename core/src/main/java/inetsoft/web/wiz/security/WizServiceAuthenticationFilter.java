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
package inetsoft.web.wiz.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import inetsoft.sree.ClientInfo;
import inetsoft.sree.RepletRepository;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.sree.web.SessionLicenseServiceProvider;
import inetsoft.util.*;
import inetsoft.web.security.AbstractSecurityFilter;
import inetsoft.web.security.AuthenticatedRequest;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.*;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.security.KeyPair;
import java.security.Principal;
import java.security.interfaces.RSAPublicKey;
import java.text.ParseException;
import java.util.*;

/**
 * Filter that authenticates requests from WIZ Service using JWT tokens.
 * <p>
 * This filter intercepts requests wiz_auth cookie
 * and validates the JWT token provided in the Authorization header. The token must
 * be signed by StyleBI Server using the SSO RSA key pair.
 * <p>
 * Authentication flow:
 * 1. WIZ Service receives a request from StyleBI Server with a JWT token
 * 2. WIZ Service makes a callback to StyleBI Server with the same token
 * 3. This filter validates the token signature, expiration, and audience
 * 4. If valid, extracts user identity and sets up the security context
 */
@Component
public class WizServiceAuthenticationFilter extends AbstractSecurityFilter {
   public WizServiceAuthenticationFilter(SessionLicenseServiceProvider sessionLicenseServiceProvider,
                                         AuthenticationService authenticationService)
   {
      super(sessionLicenseServiceProvider, authenticationService);
   }

   @PostConstruct
   public void initializeKeyPair() {
      try {
         ssoKeyPair = PasswordEncryption.newInstance().getSSOKeyPair();
      }
      catch(Exception e) {
         LOG.error("Failed to load SSO key pair for WIZ service authentication", e);
      }
   }

   @Override
   public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
      throws IOException, ServletException
   {
      HttpServletRequest httpRequest = (HttpServletRequest) request;
      HttpServletResponse httpResponse = (HttpServletResponse) response;

      // Only process requests to WIZ endpoints
      if(!isWizRequest(httpRequest)) {
         chain.doFilter(request, response);
         return;
      }

      // Check if WIZ service authentication is enabled
      if(!isWizAuthEnabled()) {
         chain.doFilter(request, response);
         return;
      }

      // A session this filter earlier created for a token that has since been revoked must not
      // keep serving cookie-only requests (bug #82841).
      invalidateRevokedSession(httpRequest);

      // Extract and validate the JWT token
      String authHeader = httpRequest.getHeader(AUTHORIZATION_HEADER);

      if(authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
         // No token provided, let other filters handle authentication. A wiz principal still
         // stored in the session is about to be served without a verified token, so it is
         // re-verified first (bug #83509).
         invalidateStaleWizSession(httpRequest);
         chain.doFilter(request, response);
         return;
      }

      String token = authHeader.substring(BEARER_PREFIX.length()).trim();

      // Validate the token in its own try/catch. IMPORTANT: chain.doFilter() must run OUTSIDE this
      // block — otherwise any exception thrown by a downstream controller bubbles up here and gets
      // mislabeled as an "Authentication error" (HTTP 401), masking the real failure. Only true
      // authentication failures should produce a 401.
      SRPrincipal principal;

      try {
         principal = validateTokenAndCreatePrincipal(token, httpRequest);
      }
      catch(WizAuthenticationException e) {
         LOG.warn("WIZ service authentication failed: {}", e.getMessage());

         if(e.getReason() == Reason.REVOKED) {
            sendUnauthorized(httpResponse, "Unauthorized", e.getReason());
            return;
         }

         // The wiz_auth cookie's JWT is stale (expired, signature mismatch from a key
         // rotation, etc.), but this browser may separately hold a still-valid StyleBI
         // session (e.g. an ordinary interactive login) alongside the now-stale cookie.
         // Hard-401'ing unconditionally here turns that into a permanent, silent hang for
         // anything routed through this filter (bug #76489) even when a perfectly good
         // session already exists. Falling through to let that session handle the request
         // is only safe if its own principal is still a genuinely active user, so that check
         // runs here before falling through (InvalidateSessionFilter also checks every
         // non-wiz session principal; a wiz_auth cookie or /api/wiz path no longer exempts it).
         invalidateStaleWizSession(httpRequest);

         if(hasValidActiveSession(httpRequest)) {
            chain.doFilter(request, response);
            return;
         }

         sendUnauthorized(httpResponse, "Unauthorized", e.getReason());
         return;
      }
      catch(Exception e) {
         LOG.error("Error during WIZ service authentication", e);
         sendUnauthorized(httpResponse, "Authentication error");
         return;
      }

      if(principal == null) {
         sendUnauthorized(httpResponse, "Invalid token");
         return;
      }

      // The verified principal belongs to this request; SUtil.getPrincipal prefers it over the
      // session's (bug #83019).
      httpRequest.setAttribute(SUtil.VERIFIED_WIZ_PRINCIPAL_ATTR, principal);

      // Keep it in a session for the session-lifecycle code that reads PRINCIPAL_COOKIE, but only
      // in a session that is new or already wiz-owned. A session already holding a non-wiz
      // principal is a browser's own login: overwriting it would hand the permission bypass to
      // its later interactive requests, swap its user, and tie its life to this token's
      // revocation (bug #83019).
      HttpSession session = httpRequest.getSession(false);
      Object existing = session == null ? null :
         session.getAttribute(RepletRepository.PRINCIPAL_COOKIE);

      if(existing == null || SRPrincipal.isWizPrincipal((Principal) existing)) {
         session = httpRequest.getSession(true);
         session.setAttribute(RepletRepository.PRINCIPAL_COOKIE, principal);
         session.setAttribute(TOKEN_HASH_ATTR, httpRequest.getAttribute(VERIFIED_TOKEN_HASH_ATTR));
         Object expiration = httpRequest.getAttribute(VERIFIED_TOKEN_EXPIRATION_ATTR);
         session.setAttribute(TOKEN_EXPIRATION_ATTR,
                              expiration instanceof Date ? ((Date) expiration).getTime() : null);
      }

      // Set up the authenticated request and run the rest of the chain. Exceptions from downstream
      // controllers propagate normally (Spring maps them to their real status, e.g. 500/400).
      HttpServletRequest authenticatedRequest = new AuthenticatedRequest(httpRequest, principal);
      ThreadContext.setContextPrincipal(principal);

      if(principal.getLocale() != null) {
         ThreadContext.setLocale(principal.getLocale());
      }

      try {
         chain.doFilter(authenticatedRequest, response);
      }
      finally {
         ThreadContext.setContextPrincipal(null);
         ThreadContext.setLocale(null);
      }
   }

   private void invalidateRevokedSession(HttpServletRequest request) {
      HttpSession session = request.getSession(false);

      if(session == null) {
         return;
      }

      Object hash = session.getAttribute(TOKEN_HASH_ATTR);

      if(hash instanceof String && WizTokenDenylist.isRevoked((String) hash)) {
         session.invalidate();
      }
   }

   /**
    * Invalidates the session when the wiz principal it stores can no longer be trusted.
    * <p>
    * A wiz principal is stored in the session when its token is verified, and is served again
    * on later requests without any token. Those requests get none of the checks the Bearer path
    * makes, so the principal is re-verified here against the same rules: the token that created
    * the session has not expired, the user still exists and is active in an active organization,
    * and, for a session-bound token, the browser session it was issued to has not logged out. A
    * session without a recorded expiry (written before it was kept) is stale, failing closed.
    * A session holding a non-wiz (browser) principal is left alone.
    * <p>
    * Not run for a request whose own Bearer verifies: that request is served with its own
    * freshly verified principal, which also replaces the stored one.
    */
   private void invalidateStaleWizSession(HttpServletRequest request) {
      HttpSession session = request.getSession(false);

      if(session == null) {
         return;
      }

      Object stored = session.getAttribute(RepletRepository.PRINCIPAL_COOKIE);

      if(!(stored instanceof SRPrincipal principal) || !SRPrincipal.isWizPrincipal(principal)) {
         return;
      }

      boolean stale;

      try {
         stale = isStoredWizPrincipalStale(session, principal);
      }
      catch(RuntimeException e) {
         // fail closed, as the Bearer path's 401 does when its verification cannot complete
         LOG.warn("Could not re-verify the stored wiz principal of {}; treating it as stale",
                  principal.getName(), e);
         stale = true;
      }

      if(stale) {
         LOG.debug("Invalidating the session of wiz user {}: its principal is no longer valid",
                   principal.getName());
         session.invalidate();
      }
   }

   private boolean isStoredWizPrincipalStale(HttpSession session, SRPrincipal principal) {
      Object expiration = session.getAttribute(TOKEN_EXPIRATION_ATTR);

      if(!(expiration instanceof Long) || (Long) expiration < System.currentTimeMillis()) {
         return true;
      }

      if(!"false".equals(principal.getProperty(SESSION_BOUND_PROPERTY)) &&
         WizTokenDenylist.isSessionRevoked(principal.getUser().getSession()))
      {
         return true;
      }

      SecurityProvider provider = currentProvider();

      if(provider != null) {
         try {
            requireActiveUser(provider, principal.getUser().getUserIdentity());
         }
         catch(WizAuthenticationException e) {
            return true;
         }
      }

      return false;
   }

   /**
    * The user the provider currently has for {@code userID}, which must exist and be active in
    * an active organization. Shared by the Bearer path and the re-check of a stored principal so
    * the two cannot drift.
    */
   private User requireActiveUser(SecurityProvider provider, IdentityID userID)
      throws WizAuthenticationException
   {
      User user = provider.getUser(userID);

      if(user == null) {
         throw new WizAuthenticationException("User no longer exists", Reason.REVOKED);
      }

      if(!user.isActive()) {
         throw new WizAuthenticationException("User is not active", Reason.REVOKED);
      }

      Organization org = provider.getOrganization(user.getOrganizationID());

      if(org == null || !org.isActive()) {
         throw new WizAuthenticationException("Organization is not active", Reason.REVOKED);
      }

      return user;
   }

   /**
    * Checks if WIZ service authentication is enabled.
    */
   private boolean isWizAuthEnabled() {
      return "true".equalsIgnoreCase(SreeEnv.getProperty(WIZ_AUTH_ENABLED_PROPERTY, "true"));
   }

   /**
    * Mirrors {@link inetsoft.web.security.InvalidateSessionFilter}'s own active-user check.
    * When the JWT itself is invalid or expired, falling through to let an already-established
    * StyleBI session handle the request is only safe if that session's own principal is still
    * genuinely active -- otherwise a request from an already-deactivated or logged-out user
    * could slip through with no check having verified it.
    *
    * @return {@code true} if an existing session already carries a principal that is either a
    *         genuinely active user, or security is disabled entirely (mirroring
    *         InvalidateSessionFilter's own {@code isSecurityEnabled()} gate around its check).
    */
   private boolean hasValidActiveSession(HttpServletRequest request) {
      Principal existing = SUtil.getPrincipal(request, false);

      if(!(existing instanceof SRPrincipal)) {
         return false;
      }

      if(!isSecurityEnabled()) {
         return true;
      }

      SecurityEngine securityEngine = getSecurityEngine();
      return securityEngine != null && securityEngine.isActiveUser((SRPrincipal) existing);
   }

   /**
    * Validates the JWT token and creates an SRPrincipal from the claims.
    *
    * @param token   the JWT token string
    * @param request the HTTP request
    * @return the authenticated principal, or null if validation fails
    * @throws WizAuthenticationException if token validation fails
    */
   private SRPrincipal validateTokenAndCreatePrincipal(String token, HttpServletRequest request)
      throws WizAuthenticationException
   {
      if(ssoKeyPair == null) {
         // @PostConstruct may have run before SreeEnv was ready; retry loading lazily.
         try {
            ssoKeyPair = PasswordEncryption.newInstance().getSSOKeyPair();

            if(ssoKeyPair == null) {
               throw new WizAuthenticationException("SSO key pair not initialized");
            }
         }
         catch(IOException e) {
            LOG.error("Failed to lazily load SSO key pair for WIZ service authentication", e);
            throw new WizAuthenticationException("SSO key pair not initialized");
         }
      }

      SignedJWT jwt;

      try {
         jwt = SignedJWT.parse(token);
      }
      catch(ParseException e) {
         throw new WizAuthenticationException("Invalid JWT format", Reason.MALFORMED);
      }

      // Verify signature
      RSAPublicKey publicKey = (RSAPublicKey) ssoKeyPair.getPublic();
      JWSVerifier verifier = new RSASSAVerifier(publicKey);
      boolean valid;

      try {
         valid = jwt.verify(verifier);
      }
      catch(JOSEException e) {
         throw new WizAuthenticationException(
            "Signature verification failed: " + e.getMessage(), Reason.MALFORMED);
      }

      if(!valid) {
         throw new WizAuthenticationException("Invalid token signature", Reason.SIGNATURE_INVALID);
      }

      // Validate claims
      JWTClaimsSet claims;

      try {
         claims = jwt.getJWTClaimsSet();
      }
      catch(ParseException e) {
         throw new WizAuthenticationException("Failed to parse token claims", Reason.MALFORMED);
      }

      // Check expiration
      Date expirationTime = claims.getExpirationTime();

      if(expirationTime == null) {
         throw new WizAuthenticationException("Token missing expiration", Reason.MALFORMED);
      }

      if(expirationTime.before(new Date())) {
         throw new WizAuthenticationException("Token has expired", Reason.EXPIRED);
      }

      // Check audience
      List<String> audience = claims.getAudience();

      if(audience == null || !containsValidAudience(audience)) {
         throw new WizAuthenticationException("Invalid token audience", Reason.AUDIENCE_INVALID);
      }

      // Check revocation (bug #82841). The hash is canonical (decoded signature bytes), so a
      // re-encoded variant of a revoked token is rejected too.
      String tokenHash = WizTokenDenylist.hash(jwt);

      if(WizTokenDenylist.isRevoked(tokenHash)) {
         throw new WizAuthenticationException("Token has been revoked", Reason.REVOKED);
      }

      // Extract user identity
      String subject = claims.getSubject();

      if(subject == null || subject.isEmpty()) {
         throw new WizAuthenticationException("Token missing subject", Reason.MALFORMED);
      }

      // Get organization ID
      String orgId;

      try {
         orgId = claims.getStringClaim("organizationId");
      }
      catch(ParseException e) {
         orgId = Organization.getDefaultOrganizationID();
      }

      if(orgId == null) {
         orgId = Organization.getDefaultOrganizationID();
      }

      // Get roles
      IdentityID[] roles = extractRoles(claims);

      // Get groups
      String[] groups = extractGroups(claims);

      // Create the principal
      IdentityID userID = IdentityID.getIdentityIDFromKey(subject);

      if(userID == null) {
         userID = new IdentityID(subject, orgId);
      }

      // The roles and groups in the token are as of when it was issued. For a user the security
      // provider knows, they are replaced by what the provider says now, so a role that was
      // revoked, or a user that was deleted or deactivated, stops counting at once instead of
      // when the token expires.
      SecurityProvider provider = currentProvider();
      String alias = null;

      if(provider != null) {
        User user = requireActiveUser(provider, userID);
        IdentityID[] currentRoles = provider.getRoles(userID);
        String[] currentGroups = user.getGroups();
        alias = user.getAlias();
        roles = currentRoles == null ? new IdentityID[0] : currentRoles;
        groups = currentGroups == null ? new String[0] : currentGroups;
      }

      // Extract secureId from token (preserves the original session identity)
      long secureId;

      try {
         Long tokenSecureId = claims.getLongClaim("secureId");
         secureId = tokenSecureId != null ? tokenSecureId : Tool.getSecureRandom().nextLong();
      }
      catch(ParseException e) {
         secureId = Tool.getSecureRandom().nextLong();
      }

      // Extract ClientInfo fields from token
      String clientAddress = null;
      String clientSession = null;
      Locale clientLocale = null;
      IdentityID clientLoginUser = null;

      try {
         clientAddress = claims.getStringClaim("clientAddress");
         clientSession = claims.getStringClaim("clientSession");

         String localeStr = claims.getStringClaim("locale");

         if(localeStr != null && !localeStr.isEmpty()) {
            localeStr = localeStr.replace('-', '_');
            clientLocale = Catalog.parseLocale(localeStr);
         }

         String loginUserKey = claims.getStringClaim("clientLoginUser");

         if(loginUserKey != null && !loginUserKey.isEmpty()) {
            clientLoginUser = IdentityID.getIdentityIDFromKey(loginUserKey);
         }
      }
      catch(ParseException ignored) {
         // Use null defaults
      }

      // A plugin-login token is issued session-unbound (Bug #83567): ending the browser session
      // that clicked Authorize must not end the plugin's fixed-lifetime login. Only an explicit
      // JSON false counts; a missing, string or otherwise odd claim stays bound (fail closed).
      boolean sessionBound = !Boolean.FALSE.equals(
         claims.getClaim(SSOTokenService.SESSION_BOUND_CLAIM));

      // The browser session this token was issued to has logged out
      if(sessionBound && WizTokenDenylist.isSessionRevoked(clientSession)) {
         throw new WizAuthenticationException("Session has logged out", Reason.REVOKED);
      }

      ClientInfo clientInfo = new ClientInfo(userID, clientAddress, clientSession, clientLocale);

      if(clientLoginUser != null) {
         clientInfo.setLoginUserName(clientLoginUser);
      }

      SRPrincipal principal = new SRPrincipal(
         clientInfo,
         roles,
         groups,
         orgId,
         secureId,
         alias
      );

      // The "wiz" tag marks a principal whose token was verified here (SecurityEngine.isLogin
      // accepts it as authenticated). It grants no permission: every check evaluates the roles,
      // groups and organization this principal carries.
      principal.setProperty("wiz", "true");

      // Kept on the principal (which the session stores) so a reissue, such as an organization
      // switch, can issue an equally unbound token; set only for an unbound token.
      if(!sessionBound) {
         principal.setProperty(SESSION_BOUND_PROPERTY, "false");
      }

      if(clientLocale != null) {
         principal.setProperty("locale", clientLocale.toString());
      }

      // Only reached once the signature, expiration and audience have all been verified, so
      // this is the one trustworthy source of the presented token's expiration downstream. A
      // request that fell through to an existing session never gets it.
      request.setAttribute(VERIFIED_TOKEN_EXPIRATION_ATTR, expirationTime);
      request.setAttribute(VERIFIED_TOKEN_HASH_ATTR, tokenHash);

      return principal;
   }

   /**
    * The security provider whose users are authoritative for a token's identity, or {@code null}
    * when the token's own claims are all there is: security is off, or the provider has no stored
    * users (a virtual provider, as under SSO), in which case the roles are the token's and live no
    * longer than its expiration.
    */
   private SecurityProvider currentProvider() {
      if(!isSecurityEnabled()) {
         return null;
      }

      SecurityEngine engine = getSecurityEngine();
      SecurityProvider provider = engine == null ? null : engine.getSecurityProvider();

      if(provider == null || provider.getAuthenticationProvider() == null ||
         provider.getAuthenticationProvider().isVirtual())
      {
         return null;
      }

      return provider;
   }

   /**
    * Checks if the audience list contains a valid WIZ service audience.
    */
   private boolean containsValidAudience(List<String> audience) {
      for(String aud : VALID_AUDIENCES) {
         if(audience.contains(aud)) {
            return true;
         }
      }

      return false;
   }

   /**
    * Extracts roles from the JWT claims.
    */
   @SuppressWarnings("unchecked")
   private IdentityID[] extractRoles(JWTClaimsSet claims) {
      try {
         Object rolesObj = claims.getClaim("roles");

         if(rolesObj instanceof List) {
            List<String> rolesList = (List<String>) rolesObj;
            return rolesList.stream()
               .map(IdentityID::getIdentityIDFromKey)
               .filter(Objects::nonNull)
               .toArray(IdentityID[]::new);
         }
      }
      catch(Exception e) {
         LOG.debug("Failed to extract roles from token", e);
      }

      return new IdentityID[0];
   }

   /**
    * Extracts groups from the JWT claims.
    */
   @SuppressWarnings("unchecked")
   private String[] extractGroups(JWTClaimsSet claims) {
      try {
         Object groupsObj = claims.getClaim("groups");

         if(groupsObj instanceof List) {
            List<String> groupsList = (List<String>) groupsObj;
            return groupsList.toArray(new String[0]);
         }
      }
      catch(Exception e) {
         LOG.debug("Failed to extract groups from token", e);
      }

      return new String[0];
   }

   /**
    * Sends an unauthorized response.
    */
   private void sendUnauthorized(HttpServletResponse response, String message) throws IOException {
      sendUnauthorized(response, message, null);
   }

   /**
    * Sends an unauthorized response, optionally with a coarse, non-sensitive rejection reason so
    * clients can tell an expired login from a rejected one (bug #81086).
    */
   private void sendUnauthorized(HttpServletResponse response, String message, Reason reason)
      throws IOException
   {
      response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
      response.setContentType("application/json");
      response.setCharacterEncoding("UTF-8");
      // Escape special characters to prevent JSON injection
      String escaped = message.replace("\\", "\\\\").replace("\"", "\\\"");
      String reasonJson = reason == null ? "" : ",\"reason\":\"" + reason.code + "\"";
      response.getWriter().write("{\"error\":\"" + escaped + "\"" + reasonJson + "}");
   }

   /**
    * Request attribute holding the {@link Date} expiration of the bearer token this filter
    * verified for the current request. Absent when the request was not authenticated by a
    * verified token (including when an invalid token fell through to an existing session).
    */
   public static final String VERIFIED_TOKEN_EXPIRATION_ATTR =
      WizServiceAuthenticationFilter.class.getName() + ".verifiedTokenExpiration";

   /**
    * Request attribute holding the canonical {@link WizTokenDenylist#hash(SignedJWT) hash} of the
    * bearer token this filter verified for the current request. Set and absent together with
    * {@link #VERIFIED_TOKEN_EXPIRATION_ATTR}.
    */
   public static final String VERIFIED_TOKEN_HASH_ATTR =
      WizServiceAuthenticationFilter.class.getName() + ".verifiedTokenHash";

   /**
    * Principal property, set to "false" (and absent otherwise) when the principal came from a
    * session-unbound token, see {@link SSOTokenService#SESSION_BOUND_CLAIM}.
    */
   public static final String SESSION_BOUND_PROPERTY = "wizSessionBound";

   private static final String TOKEN_HASH_ATTR =
      WizServiceAuthenticationFilter.class.getName() + ".tokenHash";

   /** Session attribute: expiration (epoch millis) of the token that created the session. */
   private static final String TOKEN_EXPIRATION_ATTR =
      WizServiceAuthenticationFilter.class.getName() + ".tokenExpiration";

   private volatile KeyPair ssoKeyPair;

   private static final String AUTHORIZATION_HEADER = "Authorization";
   private static final String BEARER_PREFIX = "Bearer ";
   private static final String WIZ_AUTH_ENABLED_PROPERTY = "wiz.auth.enabled";

   // Valid audiences for WIZ service tokens
   private static final List<String> VALID_AUDIENCES = Arrays.asList(
      "wiz-service",
      "chat-app",
      "stylebi-server"
   );

   private static final Logger LOG = LoggerFactory.getLogger(WizServiceAuthenticationFilter.class);

   /**
    * Exception thrown when WIZ service authentication fails.
    */
   public static class WizAuthenticationException extends Exception {
      /**
       * @param reason the coarse rejection reason sent to the client, or null for a server-side
       *               fault that is not a token problem.
       */
      public WizAuthenticationException(String message, Reason reason) {
         super(message);
         this.reason = reason;
      }

      public WizAuthenticationException(String message) {
         this(message, null);
      }

      public Reason getReason() {
         return reason;
      }

      private final Reason reason;
   }

   /**
    * Coarse reason a bearer token was rejected, written to the 401 body as "reason".
    */
   public enum Reason {
      EXPIRED("token-expired"),
      SIGNATURE_INVALID("token-signature-invalid"),
      AUDIENCE_INVALID("token-audience-invalid"),
      MALFORMED("token-malformed"),
      REVOKED("token-revoked");

      Reason(String code) {
         this.code = code;
      }

      private final String code;
   }
}
