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
import inetsoft.uql.util.Identity;
import inetsoft.util.Catalog;
import inetsoft.util.Tool;
import inetsoft.web.admin.security.action.ActionPermissionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.invoke.MethodHandles;
import java.security.Principal;
import java.util.*;
import java.util.stream.Collectors;

public class DefaultCheckPermissionStrategy implements CheckPermissionStrategy {
   public DefaultCheckPermissionStrategy(SecurityProvider provider) {
      this.provider = provider;
   }

   //IdentityID as resource passed as String key
   @Override
   public boolean checkPermission(Principal principal, ResourceType type,
                                  String resource, ResourceAction action)
   {
      // Bug #81497, a resource with no mapped type has no permission to grant, deny it (fail
      // closed) instead of failing on the type further down
      if(type == null) {
         return false;
      }

      if(isAllowedDefaultGlobalVSAction(principal, action, type, resource)) {
         return true;
      }

      Identity identity = SUtil.getExecuteIdentity(principal);
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
      IdentityID[] roles = null;
      IdentityID[] groups = null;
      String organization = null;
      PermissionChecker checker = new PermissionChecker(provider);
      IdentityID curOrgID = new IdentityID(OrganizationManager.getCurrentOrgName(),
                                           OrganizationManager.getInstance().getCurrentOrgID());
      // Bug #77061, delegated grants (org node, Users/Groups roots, org self grant) only cover
      // identities of the org they belong to, never a user/group/role/org of another org
      boolean targetOutOfOrg = isTargetOutOfOrg(principal, type, resource);
      // the roles a user/group/role target holds, with their inherited roles, resolved once for
      // the three checks below (null when the target is not a security identity or doesn't exist)
      IdentityID[] targetRoles = getTargetGrantedRoles(type, resource);
      // Bug #77075, org-wide delegated grants (org node, Groups root, org self grant) never
      // cover a group that grants system administrator, directly or through an ancestor group
      boolean adminGrantingGroup = type == ResourceType.SECURITY_GROUP &&
         anySystemAdminRole(provider, targetRoles);
      // Bug #77347, only system/site admins have permission over a user that grants system
      // administrator, directly or through its groups (see the check after the short-circuit)
      boolean adminGrantingUser = type == ResourceType.SECURITY_USER &&
         anySystemAdminRole(provider, targetRoles);
      // Bug #77498, the organization administrator twin of the two checks above: only system/site
      // admins and org admins (role based, see the check after the short-circuit) have
      // permission over a user, group or role that grants organization administrator. Delegated
      // grants (org node, Users/Groups/Roles roots, org self grant, wildcard, explicit grants)
      // never cover it, so a delegate can't take over an org admin or make itself one
      boolean orgAdminGrantingTarget = targetRoles != null &&
         Arrays.stream(targetRoles).anyMatch(r -> isOrgAdminRole(provider, r));

      //check admin permissions at org level. Bug #77347, this runs before the system/site admin
      //short-circuit below, so a user that grants system administrator is excluded here
      if(isSecurityIdentity(type) && !targetOutOfOrg && !adminGrantingGroup && !adminGrantingUser &&
         !orgAdminGrantingTarget &&
         isNotGlobalRole(type, IdentityID.getIdentityIDFromKey(resource)) &&
         provider.getPermission(ResourceType.SECURITY_ORGANIZATION, curOrgID) != null)
      {
         Permission permission =
            provider.getPermission(ResourceType.SECURITY_ORGANIZATION, curOrgID);

         if(checker.checkPermission(identity, permission, ResourceAction.ADMIN, true)) {
            return true;
         }
      }

      if(identity.getType() == Identity.USER) {
         Identity ssoIdentity = principal instanceof SRPrincipal ?
            ((SRPrincipal) principal).createUser() : null;
         identity = provider.getUser(pId);

         if(ssoIdentity != null) {
            roles = ssoIdentity.getRoles();
            String identityOrg = ssoIdentity.getOrganizationID();
            groups = Arrays.stream(ssoIdentity.getGroups()).map(u -> new IdentityID(u,identityOrg)).toArray(IdentityID[]::new);
            organization = ssoIdentity.getOrganizationID();

            if(identity != null) {
               Set<IdentityID> combinedRoles = new HashSet<>();
               Collections.addAll(combinedRoles, roles);
               Collections.addAll(combinedRoles, identity.getRoles());
               roles = combinedRoles.toArray(new IdentityID[0]);

               Set<IdentityID> combinedGroups = new HashSet<>();
               Collections.addAll(combinedGroups, groups);
               Collections.addAll(combinedGroups, Arrays.stream(identity.getGroups()).map(u ->
                                  new IdentityID(u, identityOrg)).toArray(IdentityID[]::new));
               groups = combinedGroups.toArray(new IdentityID[0]);
            }
            else {
               identity = ssoIdentity;
            }
         }
         else if(identity != null) {
            roles = identity.getRoles();
            String identityOrg = identity.getOrganizationID();
            groups = Arrays.stream(identity.getGroups()).map(u -> new IdentityID(u,identityOrg)).toArray(IdentityID[]::new);
            organization = identity.getOrganizationID();
         }
      }
      else if(identity.getType() == Identity.GROUP) {
         identity = provider.getGroup(pId);

         if(identity != null) {
            roles = identity.getRoles();
            String identityOrg = identity.getOrganizationID();
            groups = Arrays.stream(identity.getGroups()).map(u -> new IdentityID(u,identityOrg)).toArray(IdentityID[]::new);
            organization = identity.getOrganizationID();
         }
      }
      else if(identity.getType() == Identity.ROLE) {
         identity = provider.getRole(pId);

         if(identity != null) {
            roles = new IdentityID[]{identity.getIdentityID()};
         }
      }
      else if(identity.getType() == Identity.ORGANIZATION) {
         identity = provider.getOrganization(pId.name);

         if(identity != null) {
            organization = identity.getOrganizationID();
         }
      }
      else {
         identity = null;
         roles = provider.getRoles(pId);
         groups = Arrays.stream(provider.getUserGroups(pId)).map(u -> new IdentityID(u,pId.orgID)).toArray(IdentityID[]::new);
         organization = provider.getOrganization(pId.orgID).getOrganizationID();
      }

      //return true if admin permissions over root role
      if(type == ResourceType.SECURITY_ROLE) {
         String rootRole = Organization.getRootRoleName(principal);
         String rootOrgRole = Organization.getRootOrgRoleName(principal);
         Role role = provider.getRole(IdentityID.getIdentityIDFromKey(resource));
         Permission orgRoleRootPer;

         if(role != null && role.getOrganizationID() != null) {
            orgRoleRootPer = provider.getPermission(type, rootOrgRole);

            // "Organization Roles" is only exposed as a grantable node in the EM tree when
            // multi-tenant mode is on (see UserTreeService/SecurityTreeServer); when nobody
            // has ever configured a grant on it (no Permission object at all -- not merely
            // "doesn't grant this action"), fall back to the "Roles" root, the only node an
            // admin has ever had the option to grant on. Once "Organization Roles" is
            // actually in use, its grants take precedence and the roots stay independent
            // (Bug #75574).
            if(orgRoleRootPer == null) {
               orgRoleRootPer = provider.getPermission(type, rootRole);
            }
         }
         else {
            orgRoleRootPer = provider.getPermission(type, rootRole);
         }

         if(orgRoleRootPer != null && !targetOutOfOrg && !orgAdminGrantingTarget && (role == null ||
            Tool.equals(role.getOrganizationID(), OrganizationManager.getInstance().getCurrentOrgID())) &&
            checker.checkPermission(identity, orgRoleRootPer, action, true))
         {
            return true;
         }
      }
      else if(type == ResourceType.SECURITY_GROUP && !targetOutOfOrg && !adminGrantingGroup &&
         !orgAdminGrantingTarget)
      {
         IdentityID rootGroup = new IdentityID("Groups", OrganizationManager.getInstance().getCurrentOrgID());
         Permission rootGroupPerm = provider.getPermission(type, rootGroup);

         if(rootGroupPerm != null && checker.checkPermission(identity, rootGroupPerm, action, true))
         {
            return true;
         }
      }
      //return true if admin permissions over root role. Bug #77347, the Users/Groups roots are
      //checked before the system/site admin short-circuit, so exclude such a user here too
      else if(type == ResourceType.SECURITY_USER && !targetOutOfOrg && !adminGrantingUser &&
         !orgAdminGrantingTarget)
      {
         IdentityID rootUser = new IdentityID("Users", OrganizationManager.getInstance().getCurrentOrgID());
         Permission rootUserPerm = provider.getPermission(type, rootUser);

         if(rootUserPerm != null && checker.checkPermission(identity, rootUserPerm, action, true))
         {
            return true;
         }

         // if requested user is member of a group and group root has admin, allow access
         User resourceUser = provider.getUser((IdentityID.getIdentityIDFromKey(resource)));
         String[] userGroups = resourceUser == null ? null : resourceUser.getGroups();
          if(userGroups != null && userGroups.length > 0) {
            IdentityID rootGroup = new IdentityID("Groups", OrganizationManager.getInstance().getCurrentOrgID());
            Permission rootGroupPerm = provider.getPermission(ResourceType.SECURITY_GROUP, rootGroup);

            if(rootGroupPerm != null && checker.checkPermission(identity, rootGroupPerm, action, true))
            {
               return true;
            }
         }
      }

      XPrincipal xPrincipal = (principal instanceof XPrincipal) ? (XPrincipal) principal
         : new XPrincipal(new IdentityID(principal.getName(), pId.getOrgID()));

      xPrincipal.setRoles(roles);

      if(groups != null) {
         xPrincipal.setGroups(Arrays.stream(groups).map(g -> g.getName()).toArray(String[]::new));
      }

      String orgID = isOpeningShareGlobalAsset(principal) ? organization :
         OrganizationManager.getInstance().getCurrentOrgID(principal);;

      // Bug #40590, always check permission for additional connection (backward
      // compatibility)
      if((roles != null || groups != null || organization != null) &&
         !(action == ResourceAction.READ && (type == ResourceType.DATA_SOURCE ||
            type == ResourceType.DATA_SOURCE_FOLDER) && resource.contains("::")))
      {
        final boolean isSysAdmin = Arrays.stream(xPrincipal.getAllRoles(provider))
            .anyMatch(provider::isSystemAdministratorRole);

         if(isSysAdmin || OrganizationManager.getInstance().isSiteAdmin(principal)) {
            return true;
         }

         // Bug #77347, only system/site admins (handled above) have permission over a user that
         // grants system administrator, directly or through its groups. No other grant applies,
         // whatever the action: explicit user grants, org admin, the org node, the Users/Groups
         // roots, the cumulative merge, the group traversal, the wildcard or the org self grant.
         // Every later grant path is inside or after this block, which is always entered when
         // the checked identity exists (identity == null returns false below)
         if(adminGrantingUser) {
            return false;
         }

         final boolean isOrgAdministrator = Arrays.stream(xPrincipal.getAllRoles(provider))
            .anyMatch(provider::isOrgAdministratorRole);

         // Bug #77498, only system/site admins (handled above) and org admins have permission
         // over a user, group or role that grants organization administrator, whatever the
         // action. A holder of ADMIN on the org node that is not an org admin by role is not an
         // org admin here either (see checkOrgAdminPermission())
         if(orgAdminGrantingTarget && !isOrgAdministrator) {
            return false;
         }

         if(isOrgAdministrator && type == ResourceType.EM_COMPONENT &&
            "settings/content/data-space".equals(resource))
         {
            return false;
         }

         if(isOrgAdministrator) {
            IdentityID identityID = IdentityID.getIdentityIDFromKey(resource);

            if(identityID != null && "INETSOFT_SYSTEM".equals(identityID.name) &&
               identityID.orgID.endsWith("DataCycle Task"))
            {
               return true;
            }
         }

         //if admin permissions to this resource, return true. Bug #77061, a direct grant stored
         //on an identity or organization of another org never applies in the current org.
         //Bug #77251, in multi-tenant mode a resource excluded from org admins is reserved for
         //site admins (see the isOrgAdminAction() check below), so a direct ADMIN grant on it
         //never applies either. isOrgAdminAction() is evaluated first because
         //isMultiTenant() reads storage uncached (Bug #76920), as in the check below
         boolean hasResourcePermission = !targetOutOfOrg &&
            !(!ActionPermissionService.isOrgAdminAction(type, resource) && SUtil.isMultiTenant()) &&
            provider.getPermission(type, resource, orgID) != null &&
            provider.getPermission(type, resource, orgID)
               .getOrgScopedUserGrants(ResourceAction.ADMIN, OrganizationManager.getInstance().getCurrentOrgID())
               .contains(pId);

         if(hasResourcePermission) {
            return true;
         }

         // checkOrgAdminPermission() resolves a bare SECURITY_ORGANIZATION key to the current
         // org, so an out-of-org target must be rejected before it (Bug #77061)
         if(!targetOutOfOrg &&
            checkOrgAdminPermission(type, resource, organization, xPrincipal, action,
                                    orgAdminGrantingTarget))
         {
            return true;
         }
      }

      // Bug #77061, the remaining paths (cumulative ADMIN merge, group BFS, user wildcard and
      // org self grant fallback) are all grants of the current org, which never extend to an
      // identity or organization of another org
      if(targetOutOfOrg) {
         return false;
      }

      if(identity == null) {
         // Bug #79036, an authenticated (non-anonymous) principal with no roles, no groups and
         // no local user (e.g. an SSO user whose provider sends no roles) has no identity, but
         // must still get the "My Dashboards allowed by default" rule that a principal with at
         // least one role or group gets. Nothing else is granted without an identity.
         return isDefaultMyDashboardsRead(principal, pId, type, resource, action, orgID) ||
            isDefaultExtensionPermission(principal, pId, type, resource, orgID);
      }

      Permission perm = getPermission(type, resource, action, orgID);

      boolean useParent = (perm == null) || (!perm.hasOrgEditedGrantAll(orgID));
      boolean inheritedPermission = useParent || isSecurityIdentity(type);

      if(!ActionPermissionService.isOrgAdminAction(type, resource) && SUtil.isMultiTenant()) {
         return false;
      }

      // has organization user grants but has no organization grants, no need to check parent.
      if(perm != null && checker.checkPermission(identity, perm, action, true)) {
         return true;
      }

      if(useParent) {
         // when no permission defined for my report, the default value is true
         if(type == ResourceType.MY_DASHBOARDS ||
            type == ResourceType.REPORT && Tool.MY_DASHBOARD.equals(resource))
         {
            return true;
         }

         if(type == ResourceType.VIEWSHEET_TOOLBAR_ACTION ||
            type == ResourceType.REPORT_EXPORT ||
            type == ResourceType.VIEWSHEET_ACTION ||
            type == ResourceType.SHARE ||
            type == ResourceType.PORTAL_TAB && "Design".equals(resource) ||
            type == ResourceType.PORTAL_TAB && "Report".equals(resource) ||
            type == ResourceType.PORTAL_TAB && "Schedule".equals(resource) ||
            type == ResourceType.PORTAL_TAB && "Dashboard".equals(resource) ||
            type == ResourceType.SCHEDULE_OPTION ||
            type == ResourceType.PORTAL_REPOSITORY_TREE_DRAG_AND_DROP ||
            type == ResourceType.MATERIALIZATION ||
            type == ResourceType.CHART_TYPE_FOLDER ||
            type == ResourceType.WORKSHEET_EXPRESSION_COLUMN ||
            type == ResourceType.VIEWSHEET_CALCULATED_FIELD ||
            type == ResourceType.AI_ASSISTANT ||
            type == ResourceType.EXTENSION_PERMISSION &&
            ExtensionPermissionCatalog.get().isDefaultAllow(resource))
         {
            return true;
         }

         LOG.debug("No permissions found for " + resource);
      }

      while(type.isHierarchical() && useParent && isActualResource(resource, type)) {
         Resource parent = type.getParent(resource);

         if(parent != null) {
            perm = provider.getPermission(parent.getType(), parent.getPath(), orgID);
            useParent = (perm == null) ||  !perm.hasOrgEditedGrantAll(orgID);
            resource = parent.getPath();
            type = parent.getType();

            if(type == ResourceType.REPORT && Tool.MY_DASHBOARD.equals(resource)) {
               return true;
            }

            LOG.debug("Retrieve parent permission [{}]: {}", parent, perm);
         }
         else {
            parent = type.getRoot();

            if(parent != null) {
               perm = provider.getPermission(parent.getType(), parent.getPath(), orgID);
            }

            if(perm == null) {
               return false;
            }

            break;
         }
      }

      if(inheritedPermission && isSecurityIdentity(type) && type != ResourceType.SECURITY_ROLE) {
         if(perm != null && checker.checkPermission(identity, perm, action, true)) {
            return true;
         }
      }

      if(type == ResourceType.SECURITY_ROLE) {
         // "Organization Roles" admin delegation only covers roles actually scoped to this
         // org — never org-less/global roles like Administrator or Organization Administrator
         Role orgRolesTarget = provider.getRole(IdentityID.getIdentityIDFromKey(resource));
         boolean targetInOrgRoleScope = orgRolesTarget != null &&
            Tool.equals(orgRolesTarget.getOrganizationID(), organization) &&
            Arrays.stream(provider.getAllRoles(new IdentityID[]{ orgRolesTarget.getIdentityID() }))
               .noneMatch(provider::isSystemAdministratorRole);

         if(targetInOrgRoleScope) {
            Permission rolePerm = provider.getPermission(type, new IdentityID("Organization Roles", organization), orgID);

            // "Organization Roles" is only exposed as a grantable node in the EM tree when
            // multi-tenant mode is on; when nobody has ever configured a grant on it (no
            // Permission object at all), fall back to the "Roles" root -- the only node an
            // admin has ever had the option to grant on in non-multi-tenant mode. Mirrors the
            // fallback at the dedicated root-check block above (Bug #75795).
            if(rolePerm == null) {
               rolePerm = provider.getPermission(type, new IdentityID("Roles", organization), orgID);
            }

            if(rolePerm != null && checker.checkPermission(identity, rolePerm, action, true)) {
               return true;
            }
         }
      }

      if(inheritedPermission &&
         (type == ResourceType.SECURITY_GROUP || type == ResourceType.SECURITY_USER))
      {
         // we technically support membership in multiple groups, so we need to treat this as graph
         // traversal instead of walking up a tree path
         Set<Resource> visited = new HashSet<>();
         Deque<Resource> queue = new ArrayDeque<>();
         getSecurityResourceParents(new Resource(type, resource), organization).forEach(queue::addLast);

         while(!queue.isEmpty()) {
            Resource current = queue.removeFirst();

            // Bug #77075, the Groups root (and the org node above it) is an org-wide grant,
            // which doesn't reach a group that grants system administrator
            if(adminGrantingGroup && current.getType() == ResourceType.SECURITY_GROUP &&
               new IdentityID("Groups", organization).convertToKey().equals(current.getPath()))
            {
               continue;
            }

            perm = provider.getPermission(current.getType(), current.getPath(), orgID);
            useParent = (perm == null) || !perm.hasOrgEditedGrantAll(orgID);

            if(perm != null && checker.checkPermission(identity, perm, action, true)) {
               return true;
            }

            if(!useParent) {
               break;
            }

            visited.add(current);
            getSecurityResourceParents(current, organization).stream()
               .filter(r -> !visited.contains(r))
               .forEach(queue::addLast);
         }
      }

      if(inheritedPermission) {
         if(type == ResourceType.SECURITY_USER) {
            // check for the user/role wildcard
            perm = provider.getPermission(type, orgID);

            if(perm != null && checker.checkPermission(identity, perm, action, true)) {
               return true;
            }
         }

         if(type == ResourceType.SECURITY_USER ||
            type == ResourceType.SECURITY_GROUP ||
            type == ResourceType.SECURITY_ROLE)
         {
            if((perm == null) || !perm.hasOrgEditedGrantAll(orgID) || type == ResourceType.SECURITY_ROLE) {
               // org admin permission never extends to global (org-less) roles — e.g. the
               // built-in Administrator and Organization Administrator roles — only to
               // roles actually owned by this org
               boolean roleOutOfOrgAdminScope = false;

               if(type == ResourceType.SECURITY_ROLE) {
                  Role targetRole = provider.getRole(IdentityID.getIdentityIDFromKey(resource));

                  if(targetRole == null || !Tool.equals(targetRole.getOrganizationID(), organization)) {
                     roleOutOfOrgAdminScope = true;
                  }
                  else {
                     roleOutOfOrgAdminScope = Arrays.stream(
                        provider.getAllRoles(new IdentityID[]{ targetRole.getIdentityID() }))
                        .anyMatch(provider::isSystemAdministratorRole);
                  }
               }

               if(!roleOutOfOrgAdminScope && !adminGrantingGroup) {
                  // the org's self grant is keyed by (org name, org id), the same as
                  // checkOrgAdminPermission() and the writers in SecurityService
                  String orgName = provider.getOrgNameFromID(organization);
                  orgName = orgName == null ? organization : orgName;
                  Permission orgPerm = provider.getPermission(ResourceType.SECURITY_ORGANIZATION,
                     new IdentityID(orgName, organization), orgID);

                  if(orgPerm != null && checker.checkPermission(identity, orgPerm, ResourceAction.ADMIN, true)) {
                     return true;
                  }

                  // before its first rename an org's name is its id, so its self grant may still
                  // be keyed by (org id, org id). Only fall back to that key when no (name, id)
                  // grant exists, otherwise a stale pre-rename grant would override a revoke.
                  if(orgPerm == null && !Tool.equals(orgName, organization)) {
                     Permission legacyPerm = provider.getPermission(ResourceType.SECURITY_ORGANIZATION,
                        new IdentityID(organization, organization), orgID);

                     if(legacyPerm != null &&
                        checker.checkPermission(identity, legacyPerm, ResourceAction.ADMIN, true))
                     {
                        return true;
                     }
                  }
               }
            }
         }
      }

      if(perm == null) {
         return false;
      }

      if(inheritedPermission) {
         // when permissions are inherited from the parent, delete permission
         // should be given to all entities that have write or delete permission
         // on the parent

         perm = (Permission) perm.clone();

         Set<IdentityID> deleteIdentities = perm.getOrgScopedGroupGrants(ResourceAction.DELETE, orgID);
         Set<IdentityID> writeIdentities = perm.getOrgScopedGroupGrants(ResourceAction.WRITE, orgID);
         Set<IdentityID> newIdentities = new HashSet<>();

         newIdentities.addAll(deleteIdentities);
         newIdentities.addAll(writeIdentities);

         if(!newIdentities.isEmpty()) {
            perm.setGroupGrantsForOrg(ResourceAction.DELETE, newIdentities.stream()
                                 .map(id -> id.name).collect(Collectors.toSet()), orgID);
         }

         deleteIdentities = perm.getOrgScopedUserGrants(ResourceAction.DELETE, orgID);
         writeIdentities = perm.getOrgScopedUserGrants(ResourceAction.WRITE, orgID);
         newIdentities.clear();

         newIdentities.addAll(deleteIdentities);
         newIdentities.addAll(writeIdentities);

         if(!newIdentities.isEmpty()) {
            perm.setUserGrantsForOrg(ResourceAction.DELETE, newIdentities.stream()
                           .map(id -> id.name).collect(Collectors.toSet()), orgID);
         }

         deleteIdentities = perm.getOrgScopedRoleGrants(ResourceAction.DELETE, orgID);
         writeIdentities = perm.getOrgScopedRoleGrants(ResourceAction.WRITE, orgID);
         newIdentities.clear();

         newIdentities.addAll(deleteIdentities);
         newIdentities.addAll(writeIdentities);

         if(!newIdentities.isEmpty()) {
            perm.setRoleGrantsForOrg(ResourceAction.DELETE, newIdentities.stream()
                           .map(id -> id.name).collect(Collectors.toSet()), orgID);
         }

         deleteIdentities = perm.getOrgScopedOrganizationGrants(ResourceAction.DELETE, orgID);
         writeIdentities = perm.getOrgScopedOrganizationGrants(ResourceAction.WRITE, orgID);
         newIdentities.clear();

         newIdentities.addAll(deleteIdentities);
         newIdentities.addAll(writeIdentities);

         if(!newIdentities.isEmpty()) {
            perm.setOrganizationGrantsForOrg(ResourceAction.DELETE, newIdentities.stream()
                           .map(id -> id.name).collect(Collectors.toSet()), orgID);
         }
      }

      return checker.checkPermission(identity, perm, action, true);
   }

   /**
    * Check if the target resource and action should be allowed for shared global vs.
    * @param principal the current login in user.
    * @param action    the resource action.
    * @param type      the resource type.
    * @param resource  the resource name.
    * @return
    */
   private boolean isAllowedDefaultGlobalVSAction(Principal principal, ResourceAction action,
                                                  ResourceType type, String resource)
   {
      if(!isOpeningShareGlobalAsset(principal)) {
         return false;
      }

      if(action != ResourceAction.READ) {
         return false;
      }

      if(type == ResourceType.VIEWSHEET_TOOLBAR_ACTION) {
         return !"Edit".equals(resource) && !"Import".equals(resource) && !"Schedule".equals(resource);
      }

      return type == ResourceType.CHART_TYPE || type == ResourceType.SHARE;
   }

   private boolean isOpeningShareGlobalAsset(Principal principal) {
      String currOrgID = OrganizationManager.getInstance().getCurrentOrgID();
      String orgID = principal instanceof XPrincipal ? ((XPrincipal) principal).getOrgId() : null;

      return !Tool.equals(orgID, currOrgID) &&
         Organization.getDefaultOrganizationID().equals(currOrgID) && SUtil.isDefaultVSGloballyVisible(principal);
   }

   private boolean isNotGlobalRole(ResourceType type, IdentityID name) {
      return type != ResourceType.SECURITY_ROLE || provider.getRole(name) == null ||
             (provider.getRole(name).getOrganizationID() != null &&
             !provider.getRole(name).getOrganizationID().isEmpty());
   }

   private boolean isSecurityIdentity(ResourceType type) {
      // Bug #81497, type is null for a resource with no mapped type, which is no identity
      return type == ResourceType.SECURITY_USER ||
         type == ResourceType.SECURITY_GROUP ||
         type == ResourceType.SECURITY_ROLE ||
         type == ResourceType.SECURITY_ORGANIZATION;
   }

   /**
    * Whether the default "My Dashboards" READ rule applies to a principal that has no identity
    * (Bug #79036). Only an authenticated, non-anonymous SRPrincipal qualifies, only for READ on
    * MY_DASHBOARDS (or the REPORT "My Dashboards" folder), and only while no permission is
    * configured on it, mirroring the default applied to principals that have an identity.
    */
   private boolean isDefaultMyDashboardsRead(Principal principal, IdentityID pId,
                                             ResourceType type, String resource,
                                             ResourceAction action, String orgID)
   {
      if(!(principal instanceof SRPrincipal) || pId == null ||
         XPrincipal.ANONYMOUS.equals(pId.name) || action != ResourceAction.READ ||
         // internal principals (createUser() is null for them by design) stay denied
         "true".equals(((SRPrincipal) principal).getProperty("__internal__")) ||
         !(type == ResourceType.MY_DASHBOARDS ||
           type == ResourceType.REPORT && Tool.MY_DASHBOARD.equals(resource)))
      {
         return false;
      }

      if(!ActionPermissionService.isOrgAdminAction(type, resource) && SUtil.isMultiTenant()) {
         return false;
      }

      Permission perm = getPermission(type, resource, action, orgID);
      return perm == null || !perm.hasOrgEditedGrantAll(orgID);
   }

   /**
    * Default-allow of an EXTENSION_PERMISSION that
    * {@link ExtensionPermissionCatalog#isDefaultAllow} allows, for a principal with no identity
    * (no roles, no groups, no local user), mirroring the default applied to principals that have
    * an identity: it holds only while no permission is configured on the resource. Admin
    * permissions, the data-operation end-user permissions, anonymous and internal principals stay
    * denied.
    */
   private boolean isDefaultExtensionPermission(Principal principal, IdentityID pId,
                                                ResourceType type, String resource, String orgID)
   {
      if(!(principal instanceof SRPrincipal) || pId == null ||
         XPrincipal.ANONYMOUS.equals(pId.name) ||
         "true".equals(((SRPrincipal) principal).getProperty("__internal__")) ||
         type != ResourceType.EXTENSION_PERMISSION ||
         !ExtensionPermissionCatalog.get().isDefaultAllow(resource))
      {
         return false;
      }

      if(!ActionPermissionService.isOrgAdminAction(type, resource) && SUtil.isMultiTenant()) {
         return false;
      }

      Permission perm = getPermission(type, resource, ResourceAction.ACCESS, orgID);
      return perm == null || !perm.hasOrgEditedGrantAll(orgID);
   }

   /**
    * Check if a security identity resource (user, group, role or organization) belongs to an
    * org other than the one the permission is checked in. Global (org-less) roles and
    * resources whose org can't be determined are never considered out of org.
    */
   private boolean isTargetOutOfOrg(Principal principal, ResourceType type, String resource) {
      // in single tenant mode every identity is in the one org, skip the provider lookups
      if(!isSecurityIdentity(type) || Tool.isEmptyString(resource) || !SUtil.isMultiTenant()) {
         return false;
      }

      // the org the checked principal works in, the same org the permissions are read from.
      // The grant keys above use the thread's getCurrentOrgID(); for a principal other than
      // the thread principal the two can differ, which then fails closed (denies).
      String orgID;

      if(!(principal instanceof XPrincipal)) {
         orgID = OrganizationManager.getInstance().getCurrentOrgID();
      }
      else if(isOpeningShareGlobalAsset(principal)) {
         orgID = ((XPrincipal) principal).getOrgId();
      }
      else {
         orgID = OrganizationManager.getInstance().getCurrentOrgID(principal);
      }

      if(Tool.isEmptyString(orgID)) {
         return false;
      }

      String targetOrg;

      if(type == ResourceType.SECURITY_ORGANIZATION) {
         if("*".equals(resource)) {
            return true;
         }

         // a bare key is the org id (or, for some callers, the org name), it must not be
         // resolved through getIdentityIDFromKey(), which would map it to the current org
         if(!resource.contains(IdentityID.KEY_DELIMITER)) {
            return !isBareOrgKeyOfOrg(provider, resource, orgID);
         }

         targetOrg = IdentityID.getIdentityIDFromKey(resource).getOrgID();
      }
      else {
         IdentityID resourceID = IdentityID.getIdentityIDFromKey(resource);
         // identities not in the provider (e.g. SSO users) and the root/wildcard keys
         // (Users, Groups, Roles, *) carry their org in the key
         targetOrg = resourceID.getOrgID();
         Identity target = type == ResourceType.SECURITY_USER ? provider.getUser(resourceID) :
            type == ResourceType.SECURITY_GROUP ? provider.getGroup(resourceID) :
            type == ResourceType.SECURITY_ROLE ? provider.getRole(resourceID) : null;

         // a global role has no org, and stays on the existing global role handling
         if(target != null &&
            (type == ResourceType.SECURITY_ROLE || target.getOrganizationID() != null))
         {
            targetOrg = target.getOrganizationID();
         }
      }

      // org ids are case-insensitive, getCurrentOrgID() lower-cases them
      return !Tool.isEmptyString(targetOrg) && !targetOrg.equalsIgnoreCase(orgID);
   }

   /**
    * Check if a bare SECURITY_ORGANIZATION key denotes the given org. The key is the org id,
    * compared case-insensitively like all org ids. Some callers pass the org name instead, so
    * the org's name also matches, but only when it is not the id of any org: an org can be
    * renamed to another org's id, and must not alias that org (Bug #77061).
    */
   private static boolean isBareOrgKeyOfOrg(AuthenticationProvider provider, String key,
                                            String orgID)
   {
      if(orgID == null) {
         return false;
      }

      if(key.equalsIgnoreCase(orgID)) {
         return true;
      }

      if(!key.equals(provider.getOrgNameFromID(orgID))) {
         return false;
      }

      String[] orgIDs = provider.getOrganizationIDs();
      return orgIDs == null || Arrays.stream(orgIDs).noneMatch(key::equalsIgnoreCase);
   }

   private boolean checkOrgAdminPermission(ResourceType type, String resource, String orgID,
                                           XPrincipal principal, ResourceAction action,
                                           boolean orgAdminGrantingTarget)
   {
      // resolve users/roles/groups against the whole chain, not just the provider that holds the
      // caller -- the target identity (and its admin roles) may live in a different provider
      AuthenticationProvider currProvider = provider;
      boolean isSiteAdmin;
      final boolean isOrgAdmin = Arrays
         .stream(principal.getAllRoles(currProvider))
         .anyMatch(currProvider::isOrgAdministratorRole);
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
      IdentityID resourceID = IdentityID.getIdentityIDFromKey(resource);
      IdentityID orgIdentityID = new IdentityID(currProvider.getOrgNameFromID(orgID), orgID);
      Permission orgPermissions = provider.getPermission(ResourceType.SECURITY_ORGANIZATION, orgIdentityID);
      final boolean hasOrgAdminPermission = orgID != null &&
            orgPermissions != null && orgPermissions.getOrgScopedUserGrants(ResourceAction.ADMIN, orgID) != null &&
            orgPermissions.getOrgScopedUserGrants(ResourceAction.ADMIN, orgID).contains(pId);

      if(!isOrgAdmin && !hasOrgAdminPermission) {
         return false;
      }

      // Bug #77498, an ADMIN grant on the org node delegates the administration of the org's
      // identities, it doesn't make its holder an org admin (OrganizationManager.isOrgAdmin()
      // is role based). So it never covers a user, group or role that grants org admin
      if(!isOrgAdmin && orgAdminGrantingTarget) {
         return false;
      }

      // Org Admin has permission over all identities within an orgID except site admins
      switch(type) {
      case SECURITY_USER:
         if(resource.equals(new IdentityID("*", orgID).convertToKey()) ||
            new IdentityID("Users", orgID).convertToKey().equals(resource))
         {
            return true;
         }

         User user = currProvider.getUser(resourceID);

         // Bug #66393, SSO user do not in provider, so just equals org name.
         if(user == null) {
            return Objects.equals(resourceID.getOrgID(), orgID);
         }

         // Bug #77347, a user also grants system administrator through its groups and their
         // ancestors, which getRoles() doesn't include for every provider
         isSiteAdmin = grantsSystemAdminUser(currProvider, resourceID);

         return !isSiteAdmin && orgID.equals(currProvider.getUser(resourceID).getOrganizationID());
      case SECURITY_GROUP:
         if(resource.equals(new IdentityID("*",orgID).convertToKey()) ||
            resource.equals(new IdentityID("Groups", orgID).convertToKey()))
         {
            return true;
         }

         // Bug #77075, a group also grants system administrator through its ancestor groups
         isSiteAdmin = grantsSystemAdmin(currProvider, resourceID);

         return !isSiteAdmin && currProvider.getGroup(resourceID) != null &&
            orgID.equals(currProvider.getGroup(resourceID).getOrganizationID());
      case SECURITY_ROLE:
         String roleRoot = new IdentityID("Roles", orgID).convertToKey();
         String roleOrgRoot = new IdentityID("Organization Roles", orgID).convertToKey();
         IdentityID identityID = new IdentityID("*", orgID);

         if(resource.equals(roleRoot) || resource.equals(roleOrgRoot) ||
            identityID.convertToKey().equals(resource))
         {
            return true;
         }

         Role role = currProvider.getRole(resourceID);

         // role doesn't exist, so just equals org name (see Bug #66393 for SECURITY_USER).
         if(role == null) {
            return Objects.equals(resourceID.getOrgID(), orgID);
         }

         IdentityID[] roles = new IdentityID[]{role.getIdentityID()};
         isSiteAdmin = Arrays.stream(currProvider.getAllRoles(roles))
            .anyMatch(currProvider::isSystemAdministratorRole);

         // org admin permission never extends to global (org-less) roles — e.g. the built-in
         // Administrator role — only to roles owned by this org. The single exception is
         // read-only visibility of the built-in, org-less "Organization Administrator" role
         // itself: every org admin may see it (it's the role that grants their own privilege),
         // but may never gain WRITE/DELETE/ADMIN over it — that stays reserved for site admins.
         // The org-less check (not just the isOrgAdministratorRole name-based flag) also keeps
         // this from matching a differently-scoped, same-named custom role in another org.
         boolean isGlobalOrgAdminRole = role.getOrganizationID() == null &&
            currProvider.isOrgAdministratorRole(role.getIdentityID());

         return !isSiteAdmin && (Tool.equals(orgID, role.getOrganizationID()) ||
            (isGlobalOrgAdminRole && action == ResourceAction.READ));
      case SECURITY_ORGANIZATION:
         if(resource.equals("*")) {
            return false;
         }

         // a bare key is an org id (or name), getIdentityIDFromKey() would resolve it to the
         // current org and so match any org (Bug #77061)
         if(!resource.contains(IdentityID.KEY_DELIMITER)) {
            return isBareOrgKeyOfOrg(currProvider, resource, orgID);
         }

         return Tool.equals(orgID, resourceID.getOrgID()) ||
            new IdentityID(currProvider.getOrgNameFromID(orgID), orgID).convertToKey().equals(resource);
      default:
         return isOrgAdmin && ActionPermissionService.isOrgAdminAction(type, resource);
      }
   }

   /**
    * Check if a group, or one of its ancestor groups, holds a role that is or inherits a system
    * administrator role, so that membership in the group grants system administrator.
    */
   private static boolean grantsSystemAdmin(AuthenticationProvider provider, IdentityID groupID) {
      if(groupID == null || provider.getGroup(groupID) == null) {
         return false;
      }

      List<IdentityID> roles = new ArrayList<>();

      for(IdentityID id : provider.getAllGroups(new IdentityID[] { groupID })) {
         Group group = provider.getGroup(id);

         if(group != null && group.getRoles() != null) {
            roles.addAll(Arrays.asList(group.getRoles()));
         }
      }

      return Arrays.stream(provider.getAllRoles(roles.toArray(new IdentityID[0])))
         .anyMatch(r -> r != null && provider.isSystemAdministratorRole(r));
   }

   /**
    * Check if a user holds a role that is or inherits a system administrator role, directly or
    * through one of its groups or their ancestor groups, i.e. the user is a system administrator.
    */
   private static boolean grantsSystemAdminUser(AuthenticationProvider provider, IdentityID userID) {
      IdentityID[] roles = getUserGrantedRoles(provider, userID);
      return roles != null &&
         Arrays.stream(roles).anyMatch(r -> r != null && provider.isSystemAdministratorRole(r));
   }

   /**
    * Bug #77498, gets the roles, with their inherited roles, that a user holds directly or
    * through its groups and their ancestors, that a group or one of its ancestors holds, or that
    * a role is or inherits. Returns null when the resource is not a user, group or role, or it
    * doesn't exist.
    */
   private IdentityID[] getTargetGrantedRoles(ResourceType type, String resource) {
      if(Tool.isEmptyString(resource)) {
         return null;
      }

      if(type == ResourceType.SECURITY_USER) {
         return getUserGrantedRoles(provider, IdentityID.getIdentityIDFromKey(resource));
      }
      else if(type == ResourceType.SECURITY_GROUP) {
         return getGroupGrantedRoles(provider, IdentityID.getIdentityIDFromKey(resource));
      }
      else if(type == ResourceType.SECURITY_ROLE) {
         IdentityID roleID = IdentityID.getIdentityIDFromKey(resource);
         return roleID == null || provider.getRole(roleID) == null ? null :
            provider.getAllRoles(new IdentityID[] { roleID });
      }

      return null;
   }

   /**
    * Check if resolved roles include a system administrator role.
    */
   private static boolean anySystemAdminRole(AuthenticationProvider provider, IdentityID[] roles) {
      return roles != null &&
         Arrays.stream(roles).anyMatch(r -> r != null && provider.isSystemAdministratorRole(r));
   }

   /**
    * Check if a role, already expanded with its inherited roles, makes its holder an
    * organization administrator. The same as OrganizationManager.isOrgAdmin(), the built-in
    * Organization Administrator role doesn't count when multi-tenancy is disabled.
    */
   private static boolean isOrgAdminRole(AuthenticationProvider provider, IdentityID role) {
      return role != null && provider.isOrgAdministratorRole(role) &&
         (!"Organization Administrator".equals(role.name) || SUtil.isMultiTenant());
   }

   /**
    * Gets the roles, with their inherited roles, a group holds directly or through its ancestor
    * groups, or null when the group doesn't exist.
    */
   private static IdentityID[] getGroupGrantedRoles(AuthenticationProvider provider,
                                                    IdentityID groupID)
   {
      if(groupID == null || provider.getGroup(groupID) == null) {
         return null;
      }

      List<IdentityID> roles = new ArrayList<>();

      for(IdentityID id : provider.getAllGroups(new IdentityID[] { groupID })) {
         Group group = provider.getGroup(id);

         if(group != null && group.getRoles() != null) {
            roles.addAll(Arrays.asList(group.getRoles()));
         }
      }

      return provider.getAllRoles(roles.toArray(new IdentityID[0]));
   }

   /**
    * Gets the roles, with their inherited roles, a user holds directly or through its groups and
    * their ancestor groups, or null when the user doesn't exist.
    */
   private static IdentityID[] getUserGrantedRoles(AuthenticationProvider provider,
                                                   IdentityID userID)
   {
      User user = userID == null ? null : provider.getUser(userID);

      if(user == null) {
         return null;
      }

      Set<IdentityID> roles = new HashSet<>();
      IdentityID[] userRoles = provider.getRoles(userID);

      if(userRoles != null) {
         roles.addAll(Arrays.asList(userRoles));
      }

      if(user.getRoles() != null) {
         roles.addAll(Arrays.asList(user.getRoles()));
      }

      String[] groupNames = user.getGroups();

      if(groupNames != null && groupNames.length > 0) {
         String orgID = user.getOrganizationID() != null ?
            user.getOrganizationID() : userID.getOrgID();
         IdentityID[] groupIDs = Arrays.stream(groupNames)
            .map(g -> new IdentityID(g, orgID))
            .toArray(IdentityID[]::new);

         for(IdentityID id : provider.getAllGroups(groupIDs)) {
            Group group = provider.getGroup(id);

            if(group != null && group.getRoles() != null) {
               roles.addAll(Arrays.asList(group.getRoles()));
            }
         }
      }

      return provider.getAllRoles(roles.toArray(new IdentityID[0]));
   }

   private Permission getPermission(final ResourceType type, final String resource,
                                    final ResourceAction action, String orgId)
   {
      if(orgId == null) {
         orgId = OrganizationManager.getInstance().getCurrentOrgID();
      }

      if(action == ResourceAction.ADMIN) {
         // admin permissions are cumulative on the entire resource path
         ResourceType currentType = type;
         String currentResource = resource;

         Set<IdentityID> users = new HashSet<>();
         Set<IdentityID> roles = new HashSet<>();
         Set<IdentityID> groups = new HashSet<>();
         Set<IdentityID> organizations = new HashSet<>();
         Map<String, Boolean> orgUpdatedList = new HashMap<>();

         Permission perm = provider.getPermission(type, currentResource);

         if(perm != null) {
            users.addAll(perm.getOrgScopedUserGrants(action, orgId));
            roles.addAll(perm.getOrgScopedRoleGrants(action, orgId));
            groups.addAll(perm.getOrgScopedGroupGrants(action, orgId));
            organizations.addAll(perm.getOrgScopedOrganizationGrants(action, orgId));
            orgUpdatedList.put(orgId, perm.hasOrgEditedGrantAll(orgId));
         }

         Resource parent = currentType.getParent(currentResource);

         while(currentType.isHierarchical() && isActualResource(currentResource, currentType)) {
            if(parent != null) {
               perm = provider.getPermission(parent.getType(), parent.getPath());
               currentResource = parent.getPath();
               currentType = parent.getType();
               parent = currentType.getParent(currentResource); //Check next parent early

               if(perm != null) {
                  users.addAll(perm.getOrgScopedUserGrants(action, orgId));
                  roles.addAll(perm.getOrgScopedRoleGrants(action, orgId));
                  groups.addAll(perm.getOrgScopedGroupGrants(action, orgId));
                  organizations.addAll(perm.getOrgScopedOrganizationGrants(action, orgId));
                  orgUpdatedList.put(orgId, perm.hasOrgEditedGrantAll(orgId));
               }

               if(parent != null && parent.getType() == ResourceType.LIBRARY) {
                  perm = provider.getPermission(parent.getType(), parent.getPath());
                  currentResource = parent.getPath();
                  currentType = parent.getType();

                  if(perm != null) {
                     users.addAll(perm.getOrgScopedUserGrants(action, orgId));
                     roles.addAll(perm.getOrgScopedRoleGrants(action, orgId));
                     groups.addAll(perm.getOrgScopedGroupGrants(action, orgId));
                     organizations.addAll(perm.getOrgScopedOrganizationGrants(action, orgId));
                     orgUpdatedList.put(orgId, perm.hasOrgEditedGrantAll(orgId));
                  }
               }

               if(currentType == ResourceType.REPORT && Tool.MY_DASHBOARD.equals(currentResource)) {
                  break;
               }
            }
            else {
               parent = currentType.getRoot();

               if(parent != null) {
                  perm = provider.getPermission(parent.getType(), parent.getPath());

                  if(perm != null) {
                     users.addAll(perm.getOrgScopedUserGrants(action, orgId));
                     roles.addAll(perm.getOrgScopedRoleGrants(action, orgId));
                     groups.addAll(perm.getOrgScopedGroupGrants(action, orgId));
                     organizations.addAll(perm.getOrgScopedOrganizationGrants(action, orgId));
                     orgUpdatedList.put(orgId, perm.hasOrgEditedGrantAll(orgId));
                  }
               }

               break;
            }
         }

         if(currentType == ResourceType.SECURITY_GROUP || currentType == ResourceType.SECURITY_USER) {
            // we technically support membership in multiple groups, so we need to treat this as graph
            // traversal instead of walking up a tree path

            Set<Resource> visited = new HashSet<>();
            Deque<Resource> queue = new ArrayDeque<>();
            getSecurityResourceParents(new Resource(currentType, currentResource)).forEach(queue::addLast);

            while(!queue.isEmpty()) {
               Resource current = queue.removeFirst();
               perm = provider.getPermission(current.getType(), current.getPath());

               if(perm != null) {
                  users.addAll(perm.getOrgScopedUserGrants(action, orgId));
                  roles.addAll(perm.getOrgScopedRoleGrants(action, orgId));
                  groups.addAll(perm.getOrgScopedGroupGrants(action, orgId));
                  organizations.addAll(perm.getOrgScopedOrganizationGrants(action, orgId));
               }

               visited.add(current);
               getSecurityResourceParents(current).stream()
                  .filter(r -> !visited.contains(r))
                  .forEach(queue::addLast);
            }
         }

         if(currentType == ResourceType.SECURITY_USER) {
            // check for the user/role wildcard
            perm = provider.getPermission(currentType, new IdentityID("Users", OrganizationManager.getInstance().getCurrentOrgID()));

            if(perm != null) {
               users.addAll(perm.getOrgScopedUserGrants(action, orgId));
               roles.addAll(perm.getOrgScopedRoleGrants(action, orgId));
               groups.addAll(perm.getOrgScopedGroupGrants(action, orgId));
               organizations.addAll(perm.getOrgScopedOrganizationGrants(action, orgId));
            }
         }
         else if(currentType == ResourceType.SECURITY_ROLE) {
            // "Organization Roles" and "Roles" (global) are independent permission roots —
            // only merge the one that actually owns the checked role (mirrors the guard at
            // the dedicated root-check block above, lines ~135-154)
            Role currentRole = provider.getRole(IdentityID.getIdentityIDFromKey(currentResource));

            if(currentRole != null && currentRole.getOrganizationID() != null &&
               Tool.equals(currentRole.getOrganizationID(), OrganizationManager.getInstance().getCurrentOrgID()))
            {
               perm = provider.getPermission(currentType, new IdentityID("Organization Roles", OrganizationManager.getInstance().getCurrentOrgID()));

               // "Organization Roles" is only exposed as a grantable node when multi-tenant
               // mode is on; when nobody has ever configured a grant on it, fall back to the
               // "Roles" root -- the only node an admin has ever had the option to grant on
               // in non-multi-tenant mode (Bug #75795).
               if(perm == null) {
                  perm = provider.getPermission(currentType, new IdentityID("Roles", OrganizationManager.getInstance().getCurrentOrgID()));
               }
            }
            else if(currentRole == null || currentRole.getOrganizationID() == null) {
               perm = provider.getPermission(currentType, new IdentityID("Roles", OrganizationManager.getInstance().getCurrentOrgID()));
            }
            else {
               perm = null; // role belongs to a different org — no cumulative admin merge applies
            }

            if(perm != null) {
               users.addAll(perm.getOrgScopedUserGrants(action, orgId));
               roles.addAll(perm.getOrgScopedRoleGrants(action, orgId));
               groups.addAll(perm.getOrgScopedGroupGrants(action, orgId));
               organizations.addAll(perm.getOrgScopedOrganizationGrants(action, orgId));
            }
         }

         Permission permission = new Permission();
         permission.setUserGrantsForOrg(action, users.stream().map(id-> id.name).collect(Collectors.toSet()), orgId);
         permission.setRoleGrantsForOrg(action, roles.stream().map(id-> id.name).collect(Collectors.toSet()), orgId);
         permission.setGroupGrantsForOrg(action, groups.stream().map(id-> id.name).collect(Collectors.toSet()), orgId);
         permission.setOrganizationGrantsForOrg(action, organizations.stream().map(id-> id.name).collect(Collectors.toSet()), orgId);
         permission.setOrgEditedGrantAll(orgUpdatedList);
         return permission;
      }
      else {
         return provider.getPermission(type, resource, orgId);
      }
   }

   private boolean isActualResource(String currentResource, ResourceType resourceType) {
      if(isSecurityIdentity(resourceType) && resourceType != ResourceType.SECURITY_ORGANIZATION) {
         String rootIDKey = new IdentityID("*", OrganizationManager.getInstance().getCurrentOrgID()).convertToKey();
         return !"/".equals(currentResource) && !rootIDKey.equals(currentResource) ||
            (rootIDKey.equals(currentResource) && (ResourceType.SCRIPT_LIBRARY == resourceType) ||
               ResourceType.TABLE_STYLE_LIBRARY == resourceType);
      }
      else {
         return !"/".equals(currentResource) && !"*".equals(currentResource) ||
            ("*".equals(currentResource) && (ResourceType.SCRIPT_LIBRARY == resourceType) ||
               ResourceType.TABLE_STYLE_LIBRARY == resourceType);
      }
   }

   private Set<Resource> getSecurityResourceParents(Resource resource) {
      return getSecurityResourceParents(resource, null);
   }

   private Set<Resource> getSecurityResourceParents(Resource resource, String org) {
      String[] groups;
      IdentityID resourceID = IdentityID.getIdentityIDFromKey(resource.getPath());
      Catalog catalog = Catalog.getCatalog();

      if(resource.getType() == ResourceType.SECURITY_USER &&
         !new IdentityID("Users", org).convertToKey().equals(resource.getPath()))
      {
         groups = provider.getUserGroups(resourceID);
      }
      else if(resource.getType() == ResourceType.SECURITY_GROUP &&
         !new IdentityID("Groups", org).convertToKey().equals(resource.getPath()))
      {
         groups = provider.getGroupParentGroups(resourceID);
      }
      else if((resource.getType() == ResourceType.SECURITY_GROUP ||
         resource.getType() == ResourceType.SECURITY_USER) && new IdentityID("Groups", org).convertToKey().equals(resource.getPath()) &&
         !Tool.isEmptyString(org))
      {
         return Collections.singleton(new Resource(ResourceType.SECURITY_ORGANIZATION, org));
      }
      else {
         groups = null;
      }

      if(groups == null) {
         return Collections.emptySet();
      }
      else if(groups.length == 0 && resource.getType() == ResourceType.SECURITY_GROUP &&
         !new IdentityID("Groups", org).convertToKey().equals(resource.getPath()))
      {
         return Collections.singleton(new Resource(ResourceType.SECURITY_GROUP, new IdentityID("Groups", org).convertToKey()));
      }
      else if(groups.length == 0 && resource.getType() == ResourceType.SECURITY_USER &&
         !Tool.isEmptyString(org))
      {
         return Collections.singleton(new Resource(ResourceType.SECURITY_ORGANIZATION, org));
      }
      else {
         return Arrays.stream(groups)
            .map(name -> new IdentityID(name, resourceID.orgID))
            .map(g -> new Resource(ResourceType.SECURITY_GROUP, g.convertToKey()))
            .collect(Collectors.toSet());
      }
   }

   private final SecurityProvider provider;
   private final Logger LOG = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());
}
