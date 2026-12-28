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
package inetsoft.sree.security;

import inetsoft.sree.internal.SUtil;
import inetsoft.uql.XPrincipal;
import inetsoft.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Virtual authentication module used when security is disabled ({@link #isVirtual()}).
 * Supports only the built-in admin account (plus system/anonymous identities).
 *
 * <p>{@link #addUser(User)} intentionally updates only the admin user (for password
 * rotation via {@link SecurityEngine#changePassword}). Non-admin users are silently
 * ignored rather than throwing {@link UnsupportedOperationException} — a known
 * contract gap with {@link EditableAuthenticationProvider} that is deferred.
 *
 * @author InetSoft Technology
 * @since  8.5
 */
public class VirtualAuthenticationProvider
   extends AbstractEditableAuthenticationProvider
{
   /**
    * Creates a new instance of VirtualAuthenticationProvider.
    */
   public VirtualAuthenticationProvider() {
      load();
      system = new FSUser(new IdentityID(XPrincipal.SYSTEM, null));
      system.setRoles(new IdentityID[] { new IdentityID("Administrator", Organization.getDefaultOrganizationID())});
      anonymous = new FSUser(new IdentityID(XPrincipal.ANONYMOUS, Organization.getDefaultOrganizationID()));
   }

   /**
    * Get a list of all roles in the system.
    *
    * @return list of roles.
    */
   @Override
   public IdentityID[] getRoles() {
      return new IdentityID[] {new IdentityID("Everyone", Organization.getDefaultOrganizationID()),
                           new IdentityID("Administrator", Organization.getDefaultOrganizationID())};
   }

   /**
    * Get a role object from the role ID. Only the roles defined by this virtual
    * provider ({@link #getRoles()}) resolve to a non-null role; any other role
    * identity returns {@code null}. This overrides the fabricating default in
    * {@link AbstractAuthenticationProvider#getRole(IdentityID)} so that callers
    * (e.g. the security API) can detect a non-existent role, consistent with
    * {@link #getUser(IdentityID)}.
    *
    * @param roleIdentity the roleIdentity of the role.
    *
    * @return the named role object or {@code null} if no such role exists.
    */
   @Override
   public Role getRole(IdentityID roleIdentity) {
      if(roleIdentity == null) {
         return null;
      }

      for(IdentityID role : getRoles()) {
         if(role.equals(roleIdentity)) {
            return new Role(roleIdentity);
         }
      }

      return null;
   }

   /**
    * Check the authentication of specific entity.
    *
    * @param userIdentity the unique identification of the user.
    * @param ticket       a wrapper for some secure message, such as the user ID
    *                     and password.
    *
    * @return <code>true</code> if the authentication succeeded.
    */
   @Override
   public boolean authenticate(IdentityID userIdentity, Object ticket) {
      if(ticket == null) {
         LOG.error("Ticket is null: cannot authenticate.");
         return false;
      }

      if(!(ticket instanceof DefaultTicket)) {
         ticket = DefaultTicket.parse(ticket.toString());
      }

      IdentityID userid = ((DefaultTicket) ticket).getName();
      String passwd = ((DefaultTicket) ticket).getPassword();

      if(userid == null || userid.name.length() == 0 || passwd == null ||
         passwd.length() == 0)
      {
         return false;
      }

      if(userIdentity == null) {
         return false;
      }

      String algorithm =
         admin.getPasswordAlgorithm() == null ? "MD5" : admin.getPasswordAlgorithm();
      return Objects.equals(userIdentity.name, admin.getName()) &&
         Objects.equals(userid.name, admin.getName()) &&
         Tool.checkHashedPassword(
            admin.getPassword(), passwd, algorithm, admin.getPasswordSalt(),
            admin.isAppendPasswordSalt());
   }

   /**
    * Get a list of all users in the system.
    *
    * @return list of users.
    */
   @Override
   public IdentityID[] getUsers() {
      return new IdentityID[]{new IdentityID("admin", Organization.getDefaultOrganizationID()),
                              new IdentityID(XPrincipal.ANONYMOUS, Organization.getDefaultOrganizationID())};
   }

   /**
    * Get a list of all Organization ids in the system.
    *
    * @return list of Organizations.
    */
   @Override
   public String[] getOrganizationIDs() {
      return new String[]{Organization.getDefaultOrganizationID()};
   }

   /**
    * Get a list of all Organization names in the system.
    *
    * @return list of Organizations.
    */
   @Override
   public String[] getOrganizationNames() {
      return new String[]{Organization.getDefaultOrganizationName()};
   }

   /**
    * Get a user by name.
    *
    * @param userIdentity the unique identifier of the user.
    *
    * @return the User object that encapsulates the properties of the user.
    */
   @Override
   public User getUser(IdentityID userIdentity) {
      if(userIdentity == null) {
         return null;
      }

      if("admin".equals(userIdentity.name)) {
         return admin;
      }

      if(XPrincipal.SYSTEM.equals(userIdentity.name)) {
         return system;
      }

      if(XPrincipal.ANONYMOUS.equals(userIdentity.name)) {
         return anonymous;
      }

      return null;
   }

   @Override
   public String getCredentialStamp(IdentityID userIdentity) {
      User user = getUser(userIdentity);
      return user == null ? null : digestCredential(
         user.getPasswordAlgorithm(), user.getPasswordSalt(), user.getPassword());
   }

   @Override
   public Organization getOrganization(String id) {
      if(Organization.getDefaultOrganizationID().equals(id)) {
         return Organization.getDefaultOrganization();
      }
      else {
         return null;
      }
   }

   @Override
   public String getOrgIdFromName(String name) {
      for(String oid : getOrganizationIDs()) {
         if(getOrganization(oid).getName().equals(name)) {
            return oid;
         }
      }
      return null;
   }

   @Override
   public String getOrgNameFromID(String id) {
      return getOrganization(id) == null ? null : getOrganization(id).name;
   }

   @Override
   public boolean isVirtual() {
      return true;
   }

   /**
    * Tear down the security provider.
    */
   @Override
   public void tearDown() {
      dmgr.clear();
   }

   /**
    * Save the virtual_security.xml file.
    *
    * @throws IOException if the file could not be written. The caller decides whether the
    *                     failure is reported (password change) or only logged (first-run bootstrap).
    */
   private void save() throws IOException {
      DataSpace space = DataSpace.getDataSpace();
      dmgr.removeChangeListener(space, null, fileName, changeListener);

      try(DataSpace.Transaction tx = space.beginTransaction();
          OutputStream out = tx.newStream(null, fileName))
      {
         PrintWriter writer = new PrintWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8));
         writer.print("<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n");
         writer.print("<virtualSecurityProvider>\n");
         admin.writeXML(writer);
         writer.print("</virtualSecurityProvider>\n");
         writer.flush();
         tx.commit();
      }
      finally {
         long ts = System.currentTimeMillis();
         dmgr.addChangeListener(space, null, fileName, changeListener);
      }
   }

   /**
    * Load the virtual_security.xml file.
    */
   private void load() {
      DataSpace space = DataSpace.getDataSpace();

      if(!space.exists(null, fileName)) {
         String password;

         try {
            password = AdminCredentialUtil.getRequiredAdminPassword();
         }
         catch(IllegalStateException e) {
            throw new IllegalStateException(
               "The security configuration file '" + fileName + "' was not found in the data space " +
               "and the INETSOFT_ADMIN_PASSWORD environment variable is not set or does not meet strength requirements." +
               "\nSet INETSOFT_ADMIN_PASSWORD or ensure storage initialization has completed successfully.", e);
         }

         admin = new FSUser(new IdentityID("admin", Organization.getDefaultOrganizationID()));
         SUtil.setPassword(admin, password);
         admin.setRoles(new IdentityID[] { new IdentityID("Administrator", null) });
         // a restart rebuilds this admin from INETSOFT_ADMIN_PASSWORD when the file is missing,
         // so it is the state to return to even if the write below fails
         savedAdmin = (FSUser) admin.clone();

         // best-effort: SecurityEngine.init() creates this provider on every init, also when
         // security is enabled, so a failed first-run write must not fail the security init
         try {
            save();
         }
         catch(Exception ex) {
            LOG.error("Failed to save virtual security file", ex);
         }

         return;
      }

      try(InputStream istream = space.getInputStream(null, fileName)) {
         dmgr.addChangeListener(space, null, fileName, changeListener);
         Document doc = Tool.parseXML(istream);
         Element root = doc.getDocumentElement();
         admin = new FSUser();
         admin.parseXML(Tool.getChildNodeByTagName(root, "FSUser"));
         savedAdmin = (FSUser) admin.clone();
      }
      catch(Exception ex) {
         LOG.error("Failed to load virtual security file: " + fileName, ex);
      }
   }

   /**
    * Add a user to the system.
    *
    * @param user the user to add.
    */
   @Override
   public void addUser(User user) {
      if(user == null) {
         return;
      }

      if(user.getName().equals("admin")) {
         admin = (FSUser) user;

         try {
            save();
            savedAdmin = (FSUser) admin.clone();
         }
         catch(Exception ex) {
            // callers change the password on the live admin object before calling addUser, so
            // restore the last saved admin to keep this node on the password a restart would load
            if(savedAdmin != null) {
               admin = (FSUser) savedAdmin.clone();
            }

            String message = "Failed to save the admin user to " + fileName;
            LOG.error(message, ex);
            throw new MessageException(message, ex);
         }
      }
   }

   private DataChangeListener changeListener = new DataChangeListener() {
      @Override
      public void dataChanged(DataChangeEvent e) {
         LOG.debug(e.toString());

         if((System.currentTimeMillis() - lastRefresh) > 7000) {
            lastRefresh = System.currentTimeMillis();
         }
      }
   };

   @Override
   public String getProviderName() {
      return getClass().getSimpleName();
   }

   @Override
   public void setProviderName(String providerName) {
   }

   private String fileName = "virtual_security.xml";
   private long lastRefresh = 0;
   private DataChangeListenerManager dmgr = new DataChangeListenerManager();
   private FSUser admin;
   // copy of the admin as last saved to (or loaded from) virtual_security.xml
   private FSUser savedAdmin;
   FSUser system;
   private FSUser anonymous;

   private static final Logger LOG = LoggerFactory.getLogger(VirtualAuthenticationProvider.class);
}
