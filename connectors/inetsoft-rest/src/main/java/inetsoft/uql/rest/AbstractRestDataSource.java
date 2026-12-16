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
package inetsoft.uql.rest;

import inetsoft.report.internal.license.LicenseManager;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.uql.ListedDataSource;
import inetsoft.uql.XRepository;
import inetsoft.uql.rest.auth.*;
import inetsoft.uql.rest.datasource.zohocrm.ZohoCRMDataSource;
import inetsoft.uql.tabular.*;
import inetsoft.uql.tabular.oauth.*;
import inetsoft.util.CoreTool;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import inetsoft.util.credential.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static inetsoft.util.AbstractPasswordEncryption.MASTER_PREFIX;

@View(vertical=true, value={
   @View1("URL"),
   @View1("authType"),
   @View1(value = "useCredentialId", visibleMethod = "supportToggleCredential"),
   @View1(value = "credentialId", visibleMethod = "isUseCredentialId"),
   @View1(
      type = ViewType.PANEL,
      vertical = true,
      colspan = 2,
      elements = {
         @View2(value = "clientId", visibleMethod = "useCredentialForOauthClient"),
         @View2(value = "clientSecret", visibleMethod = "useCredentialForOauthClient"),
         @View2(value = "authorizationUri", visibleMethod = "useCredentialForOauth"),
         @View2(value = "tokenUri", visibleMethod = "useCredentialForOauthClient"),
         @View2(value = "scope", visibleMethod = "useCredentialForOauthClient"),
         @View2(value = "oauthFlags", visibleMethod = "useCredentialForOauth"),
         @View2(value = "clientAuthMethod", visibleMethod = "isOauthClientCredentials"),
         @View2(value = "audience", visibleMethod = "isOauthClientCredentials"),
         @View2(
            type = ViewType.BUTTON,
            text = "Authorize",
            visibleMethod = "isOauth",
            col = 1,
            button = @Button(
               type = ButtonType.OAUTH,
               method = "updateTokens",
               oauth = @Button.OAuth)
         ),
         @View2(type = ViewType.LABEL, text = "em.license.communityAPIKeyRequired", align = ViewAlign.FILL,
            wrap = true, colspan = 2, visibleMethod ="displayAPIKeyTip"),
         @View2(value = "accessToken", visibleMethod = "isOauth"),
         @View2(value = "refreshToken", visibleMethod = "isOauth")
      }
   ),
   @View1(value="user", visibleMethod="useCredentialForBasicAuth"),
   @View1(value="password", visibleMethod="useCredentialForBasicAuth"),
   @View1(value="authURL", visibleMethod="useCredentialForTwoStepAuth"),
   @View1(value="authenticationHttpParameters", visibleMethod="isTwoStepAuth",
          verticalAlign= ViewAlign.TOP),
   @View1(value="authMethod", visibleMethod="isTwoStepAuth"),
   //Kerberos properties
   @View1(value =  "servicePrincipalName", visibleMethod = "isImpersonateValue"),
   @View1(value =  "constrainedDelegation", visibleMethod = "isImpersonateValue"),
   @View1(value = "configurationServiceName", visibleMethod = "isConstrainedDelegation"),
   @View1(value = "impersonationType", visibleMethod = "isConstrainedDelegation"),
   @View1(value = "impersonatePrincipal", visibleMethod = "isImpersonateValue"),
   @View1(value="contentType", visibleMethod="isBodyVisible"),
   @View1(value="body", visibleMethod="isBodyVisible"),
   @View1(type = ViewType.LABEL, text = "auth.token.example", col = 1, visibleMethod="isTwoStepAuth"),
   @View1(value="tokenPattern", visibleMethod="isTwoStepAuth"),
   @View1(type = ViewType.LABEL, text = "auth.token.help", col = 1, visibleMethod="isTwoStepAuth"),
   @View1(value="queryHttpParameters"),
})
public abstract class AbstractRestDataSource<SELF extends AbstractRestDataSource<SELF>>
   extends TabularDataSource<SELF> implements ListedDataSource, OAuthDataSource
{
   public AbstractRestDataSource(String type, Class<SELF> selfClass) {
      super(type, selfClass);
   }

   @Override
   protected CredentialType getCredentialType() {
      return CredentialType.PASSWORD_OAUTH2_WITH_FLAGS;
   }

   @Property(label="Credential", required=true)
   @PropertyEditor(dependsOn = "useCredentialId")
   public String getCredentialId() {
      Credential credential = getCredential();
      return credential != null ? Objects.requireNonNullElse(credential.getId(), "") : "";
   }

   @Property(label="Use Secret ID")
   @PropertyEditor(dependsOn = "authType")
   public boolean isUseCredentialId() {
      return super.isUseCredentialId();
   }

   @Override
   protected boolean supportCredentialId() {
      if(getCredentialType() != CredentialType.PASSWORD_OAUTH2_WITH_FLAGS) {
         return true;
      }

      AuthType type = getAuthType();
      return type == AuthType.BASIC || type == AuthType.OAUTH ||
         type == AuthType.OAUTH_CLIENT_CREDENTIALS;
   }

   @Override
   public String getBaseType() {
      return "Rest";
   }

   @Property(label="URL", required = true)
   public String getURL() {
      return url;
   }

   public void setURL(String url) {
      this.url = url;
   }

   @Property(label="Authentication")
   @PropertyEditor(tags={"NONE", "BASIC", "OAUTH", "OAUTH_CLIENT_CREDENTIALS", "TWO_STEP", "KERBEROS"},
                   labels={"None", "Basic", "OAuth2/OpenID Connect", "OAuth2 Client Credentials",
                           "Two-Step Token", "Kerberos"})
   public AuthType getAuthType() {
      return authType;
   }

   public void setAuthType(AuthType authType) {
      this.authType = authType;

      if(!supportToggleCredential() && getCredential() instanceof CloudCredential) {
         setCredential(createCredential(true));
      }
   }

   @Property(label = "Service Principal Name")
   public String getServicePrincipalName() {
      return servicePrincipalName;
   }

   public void setServicePrincipalName(String servicePrincipalName) {
      this.servicePrincipalName = servicePrincipalName;
   }

   @Property(label = "Use Constrained Delegation", required = true)
   public boolean isConstrainedDelegation() {
      return constrainedDelegation && isKerberos();
   }

   public void setConstrainedDelegation(boolean constrainedDelegation) {
      this.constrainedDelegation = constrainedDelegation;
   }

   /**
    * Name of the configuration from the JAAS login configuration file
    */
   @Property(label = "Configuration Service Name")
   @PropertyEditor(dependsOn = "constrainedDelegation")
   public String getConfigurationServiceName() {
      return configurationServiceName;
   }

   public void setConfigurationServiceName(String configurationServiceName) {
      this.configurationServiceName = configurationServiceName;
   }

   @Property(label = "Impersonation Type", required = true)
   @PropertyEditor(
      tags = {"STATIC", "PRINCIPAL", "PROPERTY"},
      labels = {"Static Value", "Principal Name", "Principal Property"}
   )
   public KerberosImpersonationType getImpersonationType() {
      return impersonationType;
   }

   public void setImpersonationType(KerberosImpersonationType impersonationType) {
      this.impersonationType = impersonationType;
   }

   @Property(label = "Principal to Impersonate", required = true)
   @PropertyEditor(dependsOn = "impersonationType")
   public String getImpersonatePrincipal() {
      return impersonatePrincipal;
   }

   public void setImpersonatePrincipal(String impersonatePrincipal) {
      this.impersonatePrincipal = impersonatePrincipal;
   }

   public boolean isKerberos() {
      return authType == AuthType.KERBEROS;
   }

   /**
    * @return true if we need to set a value for the impersonation
    */
   public boolean isImpersonateValue() {
      return impersonationType != KerberosImpersonationType.PRINCIPAL  && isKerberos();
   }

   /**
    * Get the identity that is impersonated when authenticating to the endpoint with
    * kerberos constrained delegation. For the PRINCIPAL and PROPERTY impersonation types
    * this is derived from the principal of the calling thread, so the result of a query is
    * user dependent.
    *
    * @return the identity to impersonate, or null if it cannot be resolved.
    */
   public String getImpersonatedIdentity() {
      final KerberosImpersonationType type = getImpersonationType();

      if(type != null) {
         switch(type) {
         case STATIC:
            return getImpersonatePrincipal();
         case PRINCIPAL: {
            final Principal principal = ThreadContext.getContextPrincipal();
            return principal == null ? null : principal.getName();
         }
         case PROPERTY: {
            final Principal principal = ThreadContext.getContextPrincipal();
            return principal instanceof SRPrincipal ?
               ((SRPrincipal) principal).getProperty(getImpersonatePrincipal()) : null;
         }
         }
      }

      LOG.warn("Invalid kerberos impersonation type: {}", type);
      return null;
   }

   /**
    * The query result is user dependent only when constrained delegation impersonates an
    * identity derived from the calling user. A STATIC identity is the same for every user,
    * as is every other authentication type, so those results stay shared (Bug #76658).
    *
    * The identity is read from the thread context rather than from the user the cache key is
    * being built for, because the thread context principal is what is actually impersonated:
    * AbstractRestRuntime.runQuery captures it when it submits the request, on the thread that
    * computed this key. The two are the same for the read and write of a cache entry. Should
    * they differ on a cache eviction (where the calling thread's principal need not be the
    * user the entry was stored for), the entry is not removed early and expires on its own,
    * which is preferable to a key that does not match the result stored under it.
    */
   @Override
   public String getCacheDiscriminator() {
      if(!isConstrainedDelegation()) {
         return null;
      }

      final KerberosImpersonationType type = getImpersonationType();

      if(type != KerberosImpersonationType.PRINCIPAL &&
         type != KerberosImpersonationType.PROPERTY)
      {
         return null;
      }

      final Principal principal = ThreadContext.getContextPrincipal();
      final String name = principal == null ? null : principal.getName();

      // the calling principal is included in addition to the resolved identity because the
      // identity can be null (e.g. the principal does not have the property) and because,
      // for the PROPERTY type, the property name is read here before the data source
      // variables have been substituted, so a "$(var)" property name would not resolve.
      // Including the principal keeps the key user distinct in both cases.
      return encodeDiscriminator(type.name()) + encodeDiscriminator(name) +
         encodeDiscriminator(getImpersonatedIdentity());
   }

   /**
    * Length prefix a part of the cache discriminator so that the concatenated parts cannot
    * be ambiguous, i.e. so that null, the empty string, and a value that happens to contain
    * the separator all produce distinct discriminators.
    */
   private static String encodeDiscriminator(String value) {
      return value == null ? "-1|" : value.length() + "|" + value;
   }

   /**
    * Get the identity of the credentials that the authenticator of this data source applies
    * to a request. It is part of the key of the cached responses, so that a response fetched
    * with one set of credentials is not returned for a request made with another (Bug #81931).
    *
    * The identity is a hash of the authentication configuration, never a raw secret. It does
    * not include a token that is fetched when the request is sent (two step) or cached
    * separately (client credentials), because it is not known when the key is created. The
    * OAuth tokens only change when they are refreshed, which costs a single cache miss.
    *
    * The key is created outside of the error handling of the request, so this only reads the
    * properties of the data source and does not throw.
    *
    * @return the hex encoded SHA-256 hash of the authentication configuration.
    */
   public String getResponseCacheIdentity() {
      try {
         final AuthType type = getAuthType() == null ? AuthType.NONE : getAuthType();

         // no default, so that an authentication type that is added fails to compile until
         // its credentials are part of the identity
         final String[] parts = switch(type) {
            case NONE -> new String[0];
            case BASIC -> new String[] { getUser(), getPassword() };
            case TWO_STEP -> new String[] {
               getAuthURL(), Objects.toString(getAuthMethod(), null), getContentType(),
               getBody(), getTokenPattern(),
               encodeHttpParameters(getAuthenticationHttpParameters()) };
            case OAUTH -> new String[] {
               getClientId(), getTokenUri(), getAccessToken(), getRefreshToken() };
            case OAUTH_CLIENT_CREDENTIALS -> new String[] {
               getTokenUri(), getClientId(), getClientSecret(), getScope(), getAudience(),
               Objects.toString(getClientAuthMethod(), null) };
            case KERBEROS -> new String[] {
               getServicePrincipalName(), getConfigurationServiceName(),
               Boolean.toString(isConstrainedDelegation()),
               Objects.toString(getImpersonationType(), null),
               isConstrainedDelegation() ? getImpersonatedIdentity() : null };
         };

         final String[] identity = new String[parts.length + 1];
         identity[0] = type.name();
         System.arraycopy(parts, 0, identity, 1, parts.length);
         return hashCacheKeyParts(identity);
      }
      catch(RuntimeException e) {
         // a key that matches no other request, the response is not shared
         LOG.warn("Failed to get the credential identity of data source: {}", getFullName(), e);
         return UUID.randomUUID().toString();
      }
   }

   /**
    * Encode the type, name and value of HTTP parameters for a cache key, see
    * {@link #hashCacheKeyParts(String...)}.
    */
   static String encodeHttpParameters(HttpParameter[] parameters) {
      if(parameters == null) {
         return null;
      }

      final StringBuilder encoded = new StringBuilder().append(parameters.length).append('|');

      for(HttpParameter parameter : parameters) {
         if(parameter == null) {
            encoded.append("-1|");
         }
         else {
            encoded.append("p")
               .append(encodeDiscriminator(Objects.toString(parameter.getType(), null)))
               .append(encodeDiscriminator(parameter.getName()))
               .append(encodeDiscriminator(parameter.getValue()));
         }
      }

      return encoded.toString();
   }

   /**
    * Hash the parts of a cache key that may hold secrets, so that the key, which is also the
    * name of the cache file, never contains them in clear.
    *
    * @return the hex encoded SHA-256 hash of the length prefixed parts.
    */
   static String hashCacheKeyParts(String... parts) {
      final StringBuilder value = new StringBuilder();

      for(String part : parts) {
         value.append(encodeDiscriminator(part));
      }

      try {
         final byte[] digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toString().getBytes(StandardCharsets.UTF_8));
         return HexFormat.of().formatHex(digest);
      }
      catch(NoSuchAlgorithmException e) {
         throw new IllegalStateException("SHA-256 is not available", e);
      }
   }

   @Property(label="User", required = true)
   @PropertyEditor(dependsOn="authType")
   public String getUser() {
      if(getCredential() instanceof PasswordCredential) {
         return ((PasswordCredential) getCredential()).getUser();
      }
      else if(getCredential() instanceof ApiKeyCredential) {
         return ((ApiKeyCredential) getCredential()).getApiKey();
      }

      return null;
   }

   public void setUser(String user) {
      if(getCredential() instanceof PasswordCredential) {
         ((PasswordCredential) getCredential()).setUser(user);
      }
      else if(getCredential() instanceof ApiKeyCredential) {
         ((ApiKeyCredential) getCredential()).setApiKey(user);
      }
   }

   @Property(label="Password", password=true)
   @PropertyEditor(dependsOn = "authType")
   public String getPassword() {
      if(getCredential() instanceof PasswordCredential) {
         return ((PasswordCredential) getCredential()).getPassword();
      }

      return null;
   }

   public void setPassword(String password) {
      if(getCredential() instanceof PasswordCredential) {
         ((PasswordCredential) getCredential()).setPassword(password);
      }
   }

   @Property(label="Authentication URI")
   @PropertyEditor(dependsOn="authType")
   public String getAuthURL() {
      if(getCredential() instanceof OAuth2CredentialsGrant) {
         return ((OAuth2CredentialsGrant) getCredential()).getAuthorizationUri();
      }

      return null;
   }

   public void setAuthURL(String authURL) {
      if(getCredential() instanceof OAuth2CredentialsGrant) {
         ((OAuth2CredentialsGrant) getCredential()).setAuthorizationUri(authURL);
      }
   }

   @Property(label="Authentication HTTP Parameters")
   @PropertyEditor(dependsOn="authType")
   public HttpParameter[] getAuthenticationHttpParameters() {
      return authenticationHttpParameters;
   }

   public void setAuthenticationHttpParameters(HttpParameter[] parameters) {
      this.authenticationHttpParameters = parameters;
   }

   @Property(label="Auth HTTP Method")
   @PropertyEditor(tags={"GET", "POST"},
                   labels={"GET", "POST"},
                   dependsOn="authType")
   public AuthMethod getAuthMethod() {
      return authMethod;
   }

   public void setAuthMethod(AuthMethod authMethod) {
      this.authMethod = authMethod;
   }

   @Property(label="Content Type")
   @PropertyEditor(tags={"application/json", "application/xml", "application/x-www-form-urlencoded", "text/plain", "text/xml"},
                   labels={"application/json", "application/xml", "application/x-www-form-urlencoded", "text/plain", "text/xml"},
                   dependsOn={"authType, authMethod"})
   public String getContentType() {
      return contentType;
   }

   public void setContentType(String contentType) {
      this.contentType = contentType;
   }

   @Property(label="Request Body")
   @PropertyEditor(columns = 40,
                   rows = 16,
                   dependsOn={"authType", "authMethod"})
   public String getBody() {
      return body;
   }

   public void setBody(String body) {
      this.body = body;
   }

   @Property(label="Token Regex Pattern")
   @PropertyEditor(dependsOn="authType")
   public String getTokenPattern() {
      return tokenPattern;
   }

   public void setTokenPattern(String tokenPattern) {
      this.tokenPattern = tokenPattern;
   }

   /**
    * Creates the function that extracts the token from the response body of the authentication
    * request of a two-step authentication. A data source that needs more than the token regex
    * pattern to find its token overrides this method.
    *
    * @return the token extractor, or {@code null} to match the response body against the token
    *         pattern.
    */
   public Function<String, String> createTwoStepTokenExtractor() {
      return null;
   }

   @Property(label="Query HTTP Parameters")
   @PropertyEditor(dependsOn="authType")
   public HttpParameter[] getQueryHttpParameters() {
      return queryHttpParameters;
   }

   public void setQueryHttpParameters(HttpParameter[] parameters) {
      this.queryHttpParameters = parameters;
   }

   @SuppressWarnings("unused")
   public boolean isAuthEnabled() {
      return authType != AuthType.NONE;
   }

   @SuppressWarnings("unused")
   public boolean isBasicAuth() {
      return authType == AuthType.BASIC;
   }

   @SuppressWarnings("unused")
   public boolean isTwoStepAuth() {
      return authType == AuthType.TWO_STEP;
   }

   public boolean isOauth() {
      return getAuthType() == AuthType.OAUTH;
   }

   public boolean useCredentialForOauth() {
      return super.useCredential() && isOauth();
   }

   public boolean isOauthClientCredentials() {
      return getAuthType() == AuthType.OAUTH_CLIENT_CREDENTIALS;
   }

   /**
    * @return true if the client ID, secret, token URI and scope are entered in the data source
    *         for either of the OAuth authentication types.
    */
   public boolean useCredentialForOauthClient() {
      return super.useCredential() && (isOauth() || isOauthClientCredentials());
   }

   public boolean useCredentialForBasicAuth() {
      return super.useCredential() && isBasicAuth();
   }

   public boolean useCredentialForTwoStepAuth() {
      return super.useCredential() && isTwoStepAuth();
   }

   @SuppressWarnings("unused")
   public boolean isBodyVisible() {
      return isTwoStepAuth() && authMethod == AuthMethod.POST;
   }

   @Override
   public boolean isTypeConversionSupported() {
      return true;
   }

   protected HttpParameter getHttpParameter(String name, HttpParameter.ParameterType type) {
      return Arrays.stream(queryHttpParameters)
         .filter((param) -> param.getName().equals(name) && param.getType() == type)
         .findFirst()
         .orElse(null);
   }

   protected void setHttpParameter(String name, String value, HttpParameter.ParameterType type) {
      HttpParameter httpParameter = new HttpParameter();
      httpParameter.setName(name);
      httpParameter.setValue(value);
      httpParameter.setType(type);

      for(int i = 0; i < queryHttpParameters.length; i++) {
         if(queryHttpParameters[i].getName().equals(name)) {
            queryHttpParameters[i] = httpParameter;
            return;
         }
      }

      HttpParameter[] httpParameters = Arrays.copyOf(
         queryHttpParameters, queryHttpParameters.length + 1);
      httpParameters[httpParameters.length - 1] = httpParameter;
      queryHttpParameters = httpParameters;
   }

   @Property(label = "Client ID", required = true)
   @PropertyEditor(dependsOn = "useCredentialId")
   public String getClientId() {
      if(getCredential() instanceof ClientCredentials) {
         return ((ClientCredentials) getCredential()).getClientId();
      }
      else if(getCredential() instanceof ClientTokenCredential) {
         return ((ClientTokenCredential) getCredential()).getClientId();
      }

      return null;
   }

   public void setClientId(String clientId) {
      if(getCredential() instanceof ClientCredentials) {
         ((ClientCredentials) getCredential()).setClientId(clientId);
      }
      else if(getCredential() instanceof ClientTokenCredential) {
         ((ClientTokenCredential) getCredential()).setClientId(clientId);
      }
   }

   @Property(label = "Client Secret", required = true, password = true)
   @PropertyEditor(dependsOn = "useCredentialId")
   public String getClientSecret() {
      if(getCredential() instanceof ClientCredentials) {
         return ((ClientCredentials) getCredential()).getClientSecret();
      }

      return null;
   }

   public void setClientSecret(String clientSecret) {
     if(getCredential() instanceof ClientCredentials) {
         ((ClientCredentials) getCredential()).setClientSecret(clientSecret);
     }
   }

   @PropertyEditor(enabled = false, dependsOn = "useCredentialId")
   @Property(label = "Authorization URI", required = true)
   public String getAuthorizationUri() {
      return authorizationUri;
   }

   public void setAuthorizationUri(String authorizationUri) {
      this.authorizationUri = authorizationUri;
   }

   @PropertyEditor(enabled = false, dependsOn = "useCredentialId")
   @Property(label = "Token URI", required = true)
   public String getTokenUri() {
      if(getCredential() instanceof OAuth2CredentialsGrant) {
         return ((OAuth2CredentialsGrant) getCredential()).getTokenUri();
      }

      return null;
   }

   public void setTokenUri(String tokenUri) {
      if(getCredential() instanceof OAuth2CredentialsGrant) {
         ((OAuth2CredentialsGrant) getCredential()).setTokenUri(tokenUri);
      }
   }

   @PropertyEditor(enabled = false, dependsOn = "useCredentialId")
   @Property(label = "Scope", required = true)
   public String getScope() {
      if(getCredential() instanceof OAuth2CredentialsGrant) {
         return ((OAuth2CredentialsGrant) getCredential()).getScope();
      }

      return null;
   }

   public void setScope(String scope) {
      if(getCredential() instanceof OAuth2CredentialsGrant) {
         ((OAuth2CredentialsGrant) getCredential()).setScope(scope);
      }
   }

   @PropertyEditor(enabled = false, dependsOn = "useCredentialId")
   @Property(label = "OAuth Flags")
   public String getOauthFlags() {
      if(getCredential() instanceof PasswordAndOAuth2WithFlagCredentialsGrant) {
         return ((PasswordAndOAuth2WithFlagCredentialsGrant) getCredential()).getOauthFlags();
      }

      return null;
   }

   public void setOauthFlags(String oauthFlags) {
      if(getCredential() instanceof PasswordAndOAuth2WithFlagCredentialsGrant) {
         ((PasswordAndOAuth2WithFlagCredentialsGrant) getCredential()).setOauthFlags(oauthFlags);
      }
   }

   @PropertyEditor(enabled = false)
   @Property(label = "Access Token", required = true, password = true)
   public String getAccessToken() {
      if(getCredential() instanceof AccessTokenCredential) {
         return ((AccessTokenCredential) getCredential()).getAccessToken();
      }
      else if(getCredential() instanceof ClientTokenCredential) {
         return ((ClientTokenCredential) getCredential()).getAccessToken();
      }

      return accessToken;
   }

   public void setAccessToken(String accessToken) {
      if(getCredential() instanceof AccessTokenCredential) {
         ((AccessTokenCredential) getCredential()).setAccessToken(accessToken);
      }
      else if(getCredential() instanceof ClientTokenCredential) {
         ((ClientTokenCredential) getCredential()).setAccessToken(accessToken);
      }

      this.accessToken = accessToken;
   }

   @PropertyEditor(enabled = false)
   @Property(label = "Refresh Token", required = true, password = true)
   public String getRefreshToken() {
      if(getCredential() instanceof RefreshTokenCredential) {
         return ((RefreshTokenCredential) getCredential()).getRefreshToken();
      }

      return refreshToken;
   }

   public void setRefreshToken(String refreshToken) {
      if(getCredential() instanceof RefreshTokenCredential) {
         ((RefreshTokenCredential) getCredential()).setRefreshToken(refreshToken);
      }
      else {
         this.refreshToken = refreshToken;
      }
   }

   @PropertyEditor(enabled = false)
   @Property(label = "Token Expiration", required = true)
   public long getTokenExpiration() {
      return tokenExpiration;
   }

   public void setTokenExpiration(long tokenExpiration) {
      this.tokenExpiration = tokenExpiration;
   }

   /**
    * How the client ID and secret are sent to the token endpoint for the client credentials grant.
    */
   @Property(label = "Client Authentication")
   @PropertyEditor(tags = {"BASIC", "POST"},
                   labels = {"HTTP Basic Header", "Request Body"},
                   dependsOn = "authType")
   public ClientAuthMethod getClientAuthMethod() {
      return clientAuthMethod;
   }

   public void setClientAuthMethod(ClientAuthMethod clientAuthMethod) {
      this.clientAuthMethod = clientAuthMethod;
   }

   /**
    * The optional audience parameter of the client credentials token request, required by some
    * authorization servers to identify the API that the token is for.
    */
   @Property(label = "Audience")
   @PropertyEditor(dependsOn = "authType")
   public String getAudience() {
      return audience;
   }

   public void setAudience(String audience) {
      this.audience = audience;
   }

   public void updateTokens(Tokens tokens) {
      setAccessToken(tokens.accessToken());
      applyRefreshToken(tokens.refreshToken());
      setTokenExpiration(tokens.expiration());
   }

   /**
    * Sets the refresh token from a token result. A refresh result may leave the refresh token
    * out (the provider keeps the old one), so a null or empty value keeps the existing token,
    * whether it is stored in this data source or in its credential.
    */
   protected void applyRefreshToken(String refreshToken) {
      if(refreshToken != null && !refreshToken.isEmpty()) {
         setRefreshToken(refreshToken);
      }
   }

   /**
    * Gets the expiration of a token of a service that does not return one and expires its
    * tokens 24 hours after they are issued. If the issue time is not known, the token is
    * counted from now and not from 1970.
    */
   protected static long expirationFromIssued(Tokens tokens) {
      long issued = tokens.issued() > 0 ? tokens.issued() : System.currentTimeMillis();
      return issued + TimeUnit.HOURS.toMillis(24L);
   }

   @Override
   public void writeContents(PrintWriter writer) {
      super.writeContents(writer);

      if(url != null) {
         writer.format("<url><![CDATA[%s]]></url>%n", url);
      }

      writer.format("<authType><![CDATA[%s]]></authType>%n", authType);
      writer.format("<authMethod><![CDATA[%s]]></authMethod>%n", authMethod);

      if(authURL != null) {
         writer.format("<authURL><![CDATA[%s]]></authURL>%n", authURL);
      }

      if(authenticationHttpParameters != null) {
         writer.println("<authenticationHttpParameters>");

         for(final HttpParameter parameter : authenticationHttpParameters) {
            if(parameter != null) {
               parameter.writeXML(writer);
            }
         }

         writer.println("</authenticationHttpParameters>");
      }

      if(contentType != null && authMethod != AuthMethod.GET) {
         writer.format("<contentType><![CDATA[%s]]></contentType>%n", contentType);
      }

      if(body != null) {
         writer.format("<body><![CDATA[%s]]></body>%n", body);
      }

      if(tokenPattern != null) {
         writer.format("<tokenPattern><![CDATA[%s]]></tokenPattern>%n", tokenPattern);
      }

      if(queryHttpParameters != null) {
         writer.println("<queryHttpParameters>");

         for(final HttpParameter parameter : queryHttpParameters) {
            if(parameter != null) {
               parameter.writeXML(writer);
            }
         }

         writer.println("</queryHttpParameters>");
      }

      if(servicePrincipalName != null) {
         writer.format("<servicePrincipalName><![CDATA[%s]]></servicePrincipalName>%n",
                       Tool.cdataText(servicePrincipalName));
      }

      writer.format("<constrainedDelegation>%s</constrainedDelegation>%n", constrainedDelegation);

      if(impersonatePrincipal != null) {
         writer.format("<impersonatePrincipal><![CDATA[%s]]></impersonatePrincipal>%n",
                       Tool.cdataText(impersonatePrincipal));
      }

      if(impersonationType != null) {
         writer.format("<impersonationType>%s</impersonationType>%n", impersonationType);
      }

      if(configurationServiceName != null) {
         writer.format("<configurationServiceName><![CDATA[%s]]></configurationServiceName>%n",
                       Tool.cdataText(configurationServiceName));
      }

      if(authorizationUri != null) {
         writer.format(
            "<authorizationUri><![CDATA[%s]]></authorizationUri>%n", authorizationUri);
      }

      if(tokenUri != null) {
         writer.format("<tokenUri><![CDATA[%s]]></tokenUri>%n", tokenUri);
      }

      if(scope != null) {
         writer.format("<scope><![CDATA[%s]]></scope>%n", scope);
      }

      if(accessToken != null) {
         writer.format(
            "<accessToken><![CDATA[%s]]></accessToken>%n", Tool.encryptPassword(accessToken));
      }

      if(refreshToken != null) {
         writer.format(
            "<refreshToken><![CDATA[%s]]></refreshToken>%n", Tool.encryptPassword(refreshToken));
      }

      if(oauthFlags != null) {
         writer.format("<oauthFlags><![CDATA[%s]]></oauthFlags>%n", oauthFlags);
      }

      if(clientAuthMethod != null) {
         writer.format("<clientAuthMethod>%s</clientAuthMethod>%n", clientAuthMethod);
      }

      if(audience != null) {
         writer.format("<audience><![CDATA[%s]]></audience>%n", audience);
      }

      //zoho datasource writes tokenExpiration directly
      if(!(this instanceof ZohoCRMDataSource)) {
         writer.format("<tokenExpiration>%d</tokenExpiration>%n", tokenExpiration);
      }

   }

   @Override
   public void parseContents(Element root) throws Exception {
      super.parseContents(root);
      url = Tool.getChildValueByTagName(root, "url");
      Element credentialNode = Tool.getChildNodeByTagName(root, "PasswordCredential");

      if(credentialNode != null) {
         getCredential().parseXML(credentialNode);
      }

      final String authTypeString = Tool.getChildValueByTagName(root, "authType");

      if(authTypeString != null && !"null".equals(authTypeString)) {
         this.authType = AuthType.valueOf(authTypeString);
      }

      final String authMethodString = Tool.getChildValueByTagName(root, "authMethod");

      if(authMethodString != null && !"null".equals(authMethodString)) {
         this.authMethod = AuthMethod.valueOf(authMethodString);
      }

      authURL = Tool.getChildValueByTagName(root, "authURL");

      final Element authParameters =
         Tool.getChildNodeByTagName(root, "authenticationHttpParameters");

      if(authParameters != null) {
         final NodeList parameters = Tool.getChildNodesByTagName(authParameters, "httpParameter");
         authenticationHttpParameters = new HttpParameter[parameters.getLength()];

         for(int i = 0; i < parameters.getLength(); i++) {
            final HttpParameter parameter = new HttpParameter();
            parameter.parseXML((Element) parameters.item(i));
            authenticationHttpParameters[i] = parameter;
         }
      }

      contentType = Tool.getChildValueByTagName(root, "contentType");
      body = Tool.getChildValueByTagName(root, "body");
      tokenPattern = Tool.getChildValueByTagName(root, "tokenPattern");

      final Element queryParameters = Tool.getChildNodeByTagName(root, "queryHttpParameters");

      if(queryParameters != null) {
         final NodeList parameters = Tool.getChildNodesByTagName(queryParameters, "httpParameter");
         queryHttpParameters = new HttpParameter[parameters.getLength()];

         for(int i = 0; i < parameters.getLength(); i++) {
            final HttpParameter parameter = new HttpParameter();
            parameter.parseXML((Element) parameters.item(i));
            queryHttpParameters[i] = parameter;
         }
      }

      servicePrincipalName = CoreTool.getChildValueByTagName(root, "servicePrincipalName");
      constrainedDelegation = "true".equals(CoreTool.getChildValueByTagName(root, "constrainedDelegation"));
      impersonatePrincipal = CoreTool.getChildValueByTagName(root, "impersonatePrincipal");
      final String impersonationType = CoreTool.getChildValueByTagName(root, "impersonationType");

      if(impersonationType != null) {
         this.impersonationType = KerberosImpersonationType.valueOf(impersonationType);
      }

      configurationServiceName = CoreTool.getChildValueByTagName(root, "configurationServiceName");
      authorizationUri = Tool.getChildValueByTagName(root, "authorizationUri");
      tokenUri = Tool.getChildValueByTagName(root, "tokenUri");
      scope = Tool.getChildValueByTagName(root, "scope");
      oauthFlags = Tool.getChildValueByTagName(root, "oauthFlags");
      clientAuthMethod = parseClientAuthMethod(
         Tool.getChildValueByTagName(root, "clientAuthMethod"));
      audience = Tool.getChildValueByTagName(root, "audience");
      String val = Tool.getChildValueByTagName(root, "accessToken");

      if(val != null) {
         accessToken = Tool.decryptPassword(val);
      }

      val = Tool.getChildValueByTagName(root, "refreshToken");

      if(val != null) {
         val = Tool.decryptPassword(val, true);

         if(val.startsWith(MASTER_PREFIX)) {
            LOG.warn("Password decryption failed to decrypt refreshToken for data source: {}, Master Key has likely been changed", getFullName());
         }

         refreshToken = val;
      }

      String value = Tool.getChildValueByTagName(root, "tokenExpiration");

      if(value != null) {
         try {
            tokenExpiration = Long.parseLong(value);
         }
         catch(NumberFormatException e) {
            LOG.warn("Invalid token expiration: {}", value, e);
         }
      }
   }

   /**
    * Parses the saved client authentication method, defaulting to BASIC for data sources saved
    * before it existed and for a value this version doesn't know, so that the data source still
    * loads.
    */
   private ClientAuthMethod parseClientAuthMethod(String value) {
      if(value == null || value.isEmpty() || "null".equals(value)) {
         return ClientAuthMethod.BASIC;
      }

      try {
         return ClientAuthMethod.valueOf(value);
      }
      catch(IllegalArgumentException e) {
         LOG.warn("Unknown client authentication method {} for data source {}, using BASIC",
                  value, getFullName());
         return ClientAuthMethod.BASIC;
      }
   }

   protected void refreshTokens() {
      refreshTokens(false);
   }

   protected void refreshTokens(boolean useBasicAuth) {
      if(isTokenValid()) {
         return;
      }

      Tokens tokens;

      try {
         String flags = getOauthFlags();
         Set<String> flagsSet = new HashSet<>();

         if(flags != null && !flags.isEmpty()) {
            flagsSet.addAll(Arrays.asList(getOauthFlags().split(" ")));
         }

         tokens = AuthorizationClient.refresh(getServiceName(),
                                              getRefreshToken(), getClientId(), getClientSecret(), getTokenUri(), flagsSet,
                                              useBasicAuth, null);
         updateTokens(tokens);
      }
      catch(Exception e) {
         LOG.error("Failed to refresh access token", e);
         // Bug #82260, do not go on with the stale access token
         throw new TokenRefreshException(getName(), e);
      }

      if(this.getFullName() != null) {
         try {
            // Bug #77692, save the tokens onto the stored definition, not this runtime instance
            // whose variables may have been replaced with the values of the query
            XRepository.getRepository().updateDataSourceTokens(this, tokens);
         }
         catch(Exception e) {
            LOG.warn("Failed to save data source after refreshing token", e);
         }
      }
   }

   @Override
   public boolean equals(Object o) {
      if(this == o) {
         return true;
      }

      if(o == null || getClass() != o.getClass()) {
         return false;
      }

      if(!super.equals(o)) {
         return false;
      }

      final AbstractRestDataSource that = (AbstractRestDataSource) o;

      if(!(getCredential() instanceof AccessTokenCredential) &&
         (!Objects.equals(getAccessToken(), that.getAccessToken()) ||
         !Objects.equals(getRefreshToken(), that.getRefreshToken())))
      {
         return false;
      }

      return Objects.equals(url, that.url) &&
         authType == that.authType &&
         authMethod == that.authMethod &&
         Objects.equals(authURL, that.authURL) &&
         Arrays.equals(authenticationHttpParameters, that.authenticationHttpParameters) &&
         Objects.equals(contentType, that.contentType) &&
         Objects.equals(body, that.body) &&
         Objects.equals(tokenPattern, that.tokenPattern) &&
         Arrays.equals(queryHttpParameters, that.queryHttpParameters) &&
         Objects.equals(servicePrincipalName, that.servicePrincipalName) &&
         Objects.equals(constrainedDelegation, that.constrainedDelegation) &&
         Objects.equals(impersonatePrincipal, that.impersonatePrincipal) &&
         Objects.equals(impersonationType, that.impersonationType) &&
         Objects.equals(configurationServiceName, that.configurationServiceName) &&
         tokenExpiration == that.tokenExpiration &&
         Objects.equals(authorizationUri, that.authorizationUri) &&
         Objects.equals(tokenUri, that.tokenUri) &&
         Objects.equals(scope, that.scope) &&
         Objects.equals(oauthFlags, that.oauthFlags) &&
         clientAuthMethod == that.clientAuthMethod &&
         Objects.equals(audience, that.audience);
   }

   @Override
   public AbstractRestDataSource clone() {
      final AbstractRestDataSource ds = (AbstractRestDataSource) super.clone();

      if(authenticationHttpParameters != null) {
         ds.authenticationHttpParameters = Arrays.stream(authenticationHttpParameters)
            .map(HttpParameter::clone)
            .toArray(HttpParameter[]::new);
      }

      if(queryHttpParameters != null) {
         ds.queryHttpParameters = Arrays.stream(queryHttpParameters)
            .map(HttpParameter::clone)
            .toArray(HttpParameter[]::new);
      }

      if(getCredential() != null) {
         ds.setCredential((Credential) Tool.clone(getCredential()));
      }

      return ds;
   }

   /**
    * @return true if the refresh token is valid and the token expiration is passed
    */
   protected boolean isTokenValid() {
      return tokenExpiration == 0L || getRefreshToken() == null || getRefreshToken().isEmpty() ||
         Instant.now().plusMillis(AuthorizationClient.TOKEN_EXPIRY_MARGIN_MS)
            .isBefore(Instant.ofEpochMilli(tokenExpiration));
   }

   /**
    * Called when the service rejected the access token with a 401 although the stored expiration
    * has not passed (the clocks differ, or the token was revoked). Marks the access token as
    * expired so the next request refreshes it.
    *
    * @return true if the data source has a refresh token and so a refresh can be attempted.
    */
   public boolean expireRejectedAccessToken() {
      if(getRefreshToken() == null || getRefreshToken().isEmpty()) {
         return false;
      }

      // 0 means that the token never expires
      tokenExpiration = 1L;
      return true;
   }

   private String url = "";
   private AuthType authType = AuthType.NONE;
   private AuthMethod authMethod = AuthMethod.GET;
   private String authURL;
   private HttpParameter[] authenticationHttpParameters = new HttpParameter[0];
   private String contentType = "application/json";
   private String body;
   private String tokenPattern;
   private HttpParameter[] queryHttpParameters = new HttpParameter[0];
   private String servicePrincipalName;
   private boolean constrainedDelegation;
   private String impersonatePrincipal;
   private String configurationServiceName;
   private KerberosImpersonationType impersonationType;
   private String authorizationUri;
   private String tokenUri;
   private String scope;
   private String oauthFlags;
   private String accessToken;
   private String refreshToken;
   private long tokenExpiration;
   private ClientAuthMethod clientAuthMethod = ClientAuthMethod.BASIC;
   private String audience;
   private static final Logger LOG = LoggerFactory.getLogger(AbstractRestDataSource.class);
}
