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

package inetsoft.web.wiz;

import inetsoft.sree.security.*;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.Identity;
import inetsoft.util.Tool;
import inetsoft.web.admin.security.action.ActionPermissionService;
import inetsoft.web.wiz.WizRequirements.Requirement;

import java.security.Principal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Checks and grants the StyleBI permissions of {@link WizRequirements} for one identity (a user, a
 * group or a role), so the Wiz Authorization page can show which identities would be refused when
 * they use a feature, and offer to fix it.
 */
public final class WizRequirementChecker {
   private WizRequirementChecker() {
   }

   /** Why a requirement could not be granted from here. */
   public enum Reason {
      /**
       * The folder's permission derives from its parent folder and the parent chain already grants
       * the action to somebody. Granting here would switch the derivation off and take that access
       * away from them, so the administrator must do it in the Enterprise Manager.
       */
      INHERITED_FOLDER,
      /** An organization administrator of a multi-tenant deployment may not change this one. */
      SITE_ADMIN_ONLY
   }

   /**
    * What a grant did.
    *
    * @param granted      the requirement ids that were granted.
    * @param notGrantable the requirement ids that were left alone, with the reason.
    */
   public record Outcome(List<String> granted, Map<String, Reason> notGrantable) {
   }

   /**
    * A principal that stands for the identity alone: the user with the roles and groups the security
    * provider gives them, or a role or group as itself (the same virtual principal a scheduled task
    * uses to run as a role or a group).
    */
   static Principal principalFor(int identityType, IdentityID id) {
      SRPrincipal principal = new SRPrincipal(id, new IdentityID[0], new String[0], id.getOrgID(),
                                              Tool.getSecureRandom().nextLong());

      if(identityType == Identity.GROUP || identityType == Identity.ROLE) {
         principal.setProperty("virtual", "true");
         principal.setProperty("identity_type", identityType == Identity.GROUP ? "group" : "role");
      }

      return principal;
   }

   /**
    * Whether the principal holds the requirement. This is {@code SecurityEngine.checkPermission}
    * without its "has logged in" test, which a stand-in principal can never pass: the provider's
    * answer, then the ADMIN action that implies every other one.
    */
   static boolean holds(SecurityProvider provider, Principal principal, Requirement requirement) {
      if(provider.checkPermission(principal, requirement.type(), requirement.resource(),
                                  requirement.action()))
      {
         return true;
      }

      return requirement.action() != ResourceAction.ADMIN &&
         provider.checkPermission(principal, requirement.type(), requirement.resource(),
                                  ResourceAction.ADMIN);
   }

   /**
    * The ids of the requirements the identity does not hold. A check that fails to run counts as
    * not held: the page then warns, which is the safe side, and the log says why.
    */
   public static List<String> missing(SecurityProvider provider, int identityType, IdentityID id,
                                      List<Requirement> requirements)
   {
      if(requirements.isEmpty()) {
         return List.of();
      }

      Principal principal = principalFor(identityType, id);
      List<String> missing = new ArrayList<>();

      for(Requirement requirement : requirements) {
         boolean held;

         try {
            held = holds(provider, principal, requirement);
         }
         catch(RuntimeException e) {
            held = false;
         }

         if(!held) {
            missing.add(requirement.id());
         }
      }

      return missing;
   }

   /**
    * Adds the identity to each requirement's permission. It only adds: nobody loses anything.
    *
    * @param callerIsSiteAdmin whether the caller may also change what an organization
    *                          administrator of a multi-tenant deployment may not.
    * @param multiTenant       whether the deployment is multi-tenant.
    */
   public static Outcome grant(SecurityProvider provider, int identityType, IdentityID id,
                               String orgId, List<Requirement> requirements,
                               boolean callerIsSiteAdmin, boolean multiTenant)
   {
      List<String> granted = new ArrayList<>();
      Map<String, Reason> notGrantable = new LinkedHashMap<>();

      for(Requirement requirement : requirements) {
         if(multiTenant && !callerIsSiteAdmin &&
            !ActionPermissionService.isOrgAdminAction(requirement.type(), requirement.resource()))
         {
            notGrantable.put(requirement.id(), Reason.SITE_ADMIN_ONLY);
            continue;
         }

         Permission existing =
            provider.getPermission(requirement.type(), requirement.resource(), orgId);

         if(requirement.folder() && !safeToOwnAcl(provider, requirement, existing, orgId)) {
            notGrantable.put(requirement.id(), Reason.INHERITED_FOLDER);
            continue;
         }

         Permission updated = existing == null ? new Permission() : (Permission) existing.clone();
         // the stored object is live and clone() shares the flag map: work on a map of our own
         updated.setOrgEditedGrantAll(existing == null || existing.getOrgEditedGrantAll() == null ?
            new HashMap<>() : new HashMap<>(existing.getOrgEditedGrantAll()));
         Set<String> names = ownGrantNames(updated, requirement.action(), identityType, orgId);
         names.add(id.getName());

         switch(identityType) {
         case Identity.USER ->
            updated.setUserGrantsForOrg(requirement.action(), names, orgId);
         case Identity.GROUP ->
            updated.setGroupGrantsForOrg(requirement.action(), names, orgId);
         default ->
            updated.setRoleGrantsForOrg(requirement.action(), names, orgId);
         }

         updated.updateGrantAllByOrg(orgId, true);
         provider.setPermission(requirement.type(), requirement.resource(), updated, orgId);
         granted.add(requirement.id());
      }

      return new Outcome(granted, notGrantable);
   }

   /**
    * Creates the repository folder of a folder requirement when it does not exist yet. Granting
    * WRITE on a folder that is not there is not enough: the first save has to create it, which needs
    * WRITE on its parent (the repository root), so the identity would still be refused.
    *
    * @param principal the administrator who grants; they may create it, the identity may not.
    *
    * @return true if the folder was created, false if it was there or is not a folder requirement.
    */
   public static boolean ensureFolder(AssetRepository repository, Requirement requirement,
                                      Principal principal)
      throws Exception
   {
      if(!requirement.folder()) {
         return false;
      }

      AssetEntry.Type type = requirement.type() == ResourceType.REPORT ?
         AssetEntry.Type.REPOSITORY_FOLDER : AssetEntry.Type.FOLDER;
      AssetEntry folder = new AssetEntry(
         AssetRepository.GLOBAL_SCOPE, type, requirement.resource(), null);

      if(repository.containsEntry(folder)) {
         return false;
      }

      try {
         repository.addFolder(folder, principal);
         return true;
      }
      catch(Exception e) {
         // created by someone else in the meantime
         if(repository.containsEntry(folder)) {
            return false;
         }

         throw e;
      }
   }

   /**
    * Whether the folder's permission may become its own list with the identity added.
    *
    * <p>A folder that already has its own list only gains an entry. A folder that derives from its
    * parent loses what it inherits when it gets a list of its own, so that is allowed only when
    * nobody inherits the action: no ancestor with a permission of its own grants it to anyone.</p>
    */
   private static boolean safeToOwnAcl(SecurityProvider provider, Requirement requirement,
                                       Permission existing, String orgId)
   {
      if(existing != null && existing.hasOrgEditedGrantAll(orgId)) {
         return true;
      }

      Resource parent = requirement.type().getParent(requirement.resource());

      while(parent != null) {
         Permission permission = provider.getPermission(parent.getType(), parent.getPath(), orgId);

         if(permission != null && permission.hasOrgEditedGrantAll(orgId)) {
            return !grantsAnyone(permission, requirement.action(), orgId);
         }

         parent = parent.getType().getParent(parent.getPath());
      }

      return true;
   }

   private static boolean grantsAnyone(Permission permission, ResourceAction action, String orgId) {
      for(ResourceAction a : new ResourceAction[] { action, ResourceAction.ADMIN }) {
         for(int type : new int[] { Identity.USER, Identity.GROUP, Identity.ROLE }) {
            if(!permission.getGrants(a, type, orgId).isEmpty()) {
               return true;
            }
         }
      }

      return false;
   }

   /** The grantees in the organization's own bucket (organization-less grants are left alone). */
   private static Set<String> ownGrantNames(Permission permission, ResourceAction action,
                                            int identityType, String orgId)
   {
      return permission.getGrants(action, identityType, orgId).stream()
         .filter(g -> orgId.equals(g.getOrganizationID()))
         .map(Permission.PermissionIdentity::getName)
         .collect(Collectors.toCollection(TreeSet::new));
   }
}
