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
package inetsoft.uql.rest.datasource.zendesk;

import inetsoft.uql.rest.HttpResponse;
import inetsoft.uql.rest.auth.AuthType;
import inetsoft.uql.rest.auth.ClientAuthMethod;
import inetsoft.uql.rest.json.EndpointJsonDataSource;
import inetsoft.uql.rest.json.JsonTransformer;
import inetsoft.uql.tabular.*;
import inetsoft.util.Tool;
import org.w3c.dom.Element;

import java.io.InputStream;
import java.io.PrintWriter;
import java.util.Objects;
import java.util.regex.Pattern;

@View(vertical = true, value = {
   @View1("domain"),
   @View1("URL"),
   @View1("authType"),
   @View1(value = "useCredentialId", visibleMethod = "supportToggleCredential"),
   @View1(value = "credentialId", visibleMethod = "isUseCredentialId"),
   @View1(value = "user", visibleMethod = "useCredentialForBasicAuth"),
   @View1(value = "password", visibleMethod = "useCredentialForBasicAuth"),
   @View1(value = "clientId", visibleMethod = "useCredentialForOauthClient"),
   @View1(value = "clientSecret", visibleMethod = "useCredentialForOauthClient"),
   @View1(value = "tokenUri", visibleMethod = "useCredentialForOauthClient"),
   @View1(value = "scope", visibleMethod = "useCredentialForOauthClient")
})
public class ZendeskDataSource extends EndpointJsonDataSource<ZendeskDataSource> {
   static final String TYPE = "Rest.Zendesk";
   
   public ZendeskDataSource() {
      super(TYPE, ZendeskDataSource.class);
      setAuthType(AuthType.BASIC);
   }

   /**
    * API token authentication (the default) or the OAuth client credentials grant. Zendesk
    * is retiring API tokens; an OAuth client created in the Admin Center replaces them.
    */
   @Property(label = "Authentication")
   @PropertyEditor(tags = {"BASIC", "OAUTH_CLIENT_CREDENTIALS"},
                   labels = {"API Token", "OAuth2 Client Credentials"})
   @Override
   public AuthType getAuthType() {
      return super.getAuthType();
   }

   @Property(label = "Domain", required = true)
   public String getDomain() {
      return domain;
   }

   public void setDomain(String domain) {
      if(domain != null && !domain.isEmpty()) {
         checkDomain(domain);
      }

      this.domain = domain;
   }

   /**
    * The domain is placed in the host of the URL that the API token or the OAuth client
    * secret is sent to, so it must be a single sub-domain name and nothing that changes the host.
    */
   private static void checkDomain(String domain) {
      if(!DOMAIN_PATTERN.matcher(domain).matches()) {
         throw new IllegalArgumentException(
            "Invalid Zendesk domain \"" + domain + "\": the domain must be the sub-domain " +
            "name only (letters, digits and hyphens), e.g. \"acme\" for acme.zendesk.com");
      }
   }

   private String hostName() {
      checkDomain(domain);
      return domain + ".zendesk.com";
   }

   @Property(label = "URL")
   @PropertyEditor(enabled = false, dependsOn = "domain")
   @Override
   public String getURL() {
      return domain == null ? "https://[Domain].zendesk.com" : "https://" + hostName();
   }

   @Override
   public void setURL(String url) {
      // no-op
   }

   @Property(label = "Token URI", required = true)
   @PropertyEditor(enabled = false, dependsOn = "domain")
   @Override
   public String getTokenUri() {
      return domain == null ? null : "https://" + hostName() + "/oauth/tokens";
   }

   @Override
   public void setTokenUri(String tokenUri) {
      // no-op, derived from the domain
   }

   /**
    * Zendesk requires a scope in the token request, and the endpoints only read data.
    */
   @Property(label = "Scope", required = true)
   @Override
   public String getScope() {
      String scope = super.getScope();
      return scope == null || scope.isEmpty() ? "read" : scope;
   }

   /**
    * Zendesk documents the client ID and secret as parameters of the token request body.
    */
   @Override
   public ClientAuthMethod getClientAuthMethod() {
      return ClientAuthMethod.POST;
   }

   @Property(label = "User", required = true)
   @Override
   public String getUser() {
      String userEmail = super.getUser();

      if(userEmail != null && getAuthType() == AuthType.BASIC && !userEmail.contains("/token")) {
         userEmail = userEmail + "/token";
      }

      return userEmail;
   }

   @Property(label = "Password", required = true, password = true)
   @Override
   public String getPassword() {
      return super.getPassword();
   }

   @Override
   public void writeContents(PrintWriter writer) {
      super.writeContents(writer);

      if(domain != null) {
         writer.format("<domain><![CDATA[%s]]></domain>%n", domain);
      }
   }

   @Override
   public void parseContents(Element root) throws Exception {
      super.parseContents(root);
      domain = Tool.getChildValueByTagName(root, "domain");
   }

   @Override
   protected String getTestSuffix() {
      return "/api/v2/users/me.json";
   }

   @Override
   protected void validateTestResponse(HttpResponse response) throws Exception {
      super.validateTestResponse(response);

      try(InputStream input = response.getResponseBodyAsStream()) {
         Boolean verified = (Boolean)
            new JsonTransformer().transform(input, "$.user.verified");

         if(verified == null) {
            throw new IllegalStateException("Invalid JSON response");
         }
         else if(!verified) {
            throw new IllegalStateException("Unverified user, check your domain and credentials.");
         }
      }
   }

   @Override
   public boolean equals(Object o) {
      if(this == o) {
         return true;
      }

      if(!(o instanceof ZendeskDataSource)) {
         return false;
      }

      if(!super.equals(o)) {
         return false;
      }

      ZendeskDataSource that = (ZendeskDataSource) o;
      return Objects.equals(domain, that.domain);
   }

   @Override
   public int hashCode() {
      return Objects.hash(super.hashCode(), domain);
   }

   private static final Pattern DOMAIN_PATTERN =
      Pattern.compile("[A-Za-z0-9]([A-Za-z0-9-]{0,61}[A-Za-z0-9])?");
   private String domain;
}
