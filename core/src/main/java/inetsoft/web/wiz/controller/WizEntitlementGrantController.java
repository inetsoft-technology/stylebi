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

package inetsoft.web.wiz.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.util.Identity;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.admin.ai.AdminAiCallerGuard;
import inetsoft.web.admin.ai.AdminIdentityRefs;
import inetsoft.web.admin.security.action.ActionPermissionService;
import inetsoft.web.admin.security.user.SecurityTreeNode;
import inetsoft.web.admin.security.user.SecurityTreeRootModel;
import inetsoft.web.admin.security.user.SecurityTreeServer;
import inetsoft.web.wiz.WizPermissions;
import inetsoft.web.wiz.WizRequirementChecker;
import inetsoft.web.wiz.WizRequirements;
import inetsoft.web.wiz.WizUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;
import java.sql.Timestamp;
import java.util.*;
import java.util.stream.Collectors;

/**
 * wiz-services-facing read and write of the direct grants of the Wiz permissions
 * ({@code ResourceType.WIZ_PERMISSION}, action {@code ACCESS}) in the caller's organization. The
 * caller arrives as a wiz principal carrying the user's real roles, groups and organization, so
 * the {@code entitlement.read}/{@code entitlement.write} gates are evaluated on the request
 * principal itself. The organization is
 * always the caller's, never a request value.
 * <p>
 * It also lists the users, groups and organization roles the caller may name in a grant, for the
 * Wiz portal's name suggestions: the identities the caller administers, flattened to the caller's
 * organization. In multi-tenant mode the built-in, org-less "Organization Administrator" role is
 * listed too, as not grantable, so an organization administrator can see which roles inherit it
 * (the same read-only visibility {@code DefaultCheckPermissionStrategy} gives that role, lines
 * 887-895); no other global role is listed.
 */
@RestController
public class WizEntitlementGrantController {
   @Autowired
   public WizEntitlementGrantController(SecurityEngine securityEngine,
                                        SecurityTreeServer securityTreeServer)
   {
      this.securityEngine = securityEngine;
      this.securityTreeServer = securityTreeServer;
   }

   @GetMapping("/api/wiz/v1/entitlements/grants")
   public List<GrantEntry> getGrants(Principal principal)
      throws inetsoft.sree.security.SecurityException
   {
      Principal real = requirePermission(principal, "entitlement.read");
      String orgId = OrganizationManager.getInstance().getCurrentOrgID(principal);
      SecurityProvider provider = securityEngine.getSecurityProvider();
      boolean orgAdmin = ActionPermissionService.isOrgAdministrator(provider, real);
      List<GrantEntry> result = new ArrayList<>();

      for(String permission : WizPermissions.ALL) {
         // the global permissions are not the organization administrator's to see, as in the EM tree
         if(!orgAdmin || ActionPermissionService.isOrgAdminAction(
            ResourceType.WIZ_PERMISSION, permission))
         {
            result.add(read(provider, permission, orgId));
         }
      }

      return result;
   }

   /**
    * The names the caller may grant to: the identities of the caller's organization the caller
    * administers. Global roles are left out (a grant to one is refused) except, in multi-tenant
    * mode, the built-in Organization Administrator role, which is listed with
    * {@code grantable=false}: it already holds every organization-grantable Wiz permission, and a
    * grant to it is still refused. A name missing here may still exist; the grant itself remains
    * the judge.
    */
   @GetMapping("/api/wiz/v1/entitlements/principals")
   public PrincipalList getPrincipals(Principal principal,
                                      @RequestParam(value = "permission", required = false)
                                      String permission)
      throws inetsoft.sree.security.SecurityException
   {
      Principal real = requirePermission(principal, "entitlement.write");

      if(permission != null && !WizPermissions.ALL.contains(permission)) {
         throw badRequest("permission: must be one of " + WizPermissions.ALL);
      }

      String orgId = OrganizationManager.getInstance().getCurrentOrgID(principal);
      SecurityTreeRootModel tree;

      try {
         // The real user, never the wiz principal: the tree filters every identity by the caller's
         // own SECURITY_* ADMIN grants, which the wiz delegation strategy would approve wholesale.
         tree = securityTreeServer.getSecurityTree(null, real, true, false, false, false);
      }
      catch(RuntimeException e) {
         LOG.error("Failed to list the principals of organization {}", orgId, e);
         throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                                           "the principal list could not be built");
      }

      PrincipalList list = flatten(tree, orgId, securityEngine.getSecurityProvider());
      return permission == null ? list : withMissing(list, permission, orgId);
   }

   /**
    * Adds to every user, group and role the ids of the StyleBI permissions its {@code permission}
    * needs that the identity does not hold ({@code missing}, empty when it holds them all), so the
    * Authorization page can mark the identities that would be refused. Computed with the list, one
    * check per identity and requirement.
    */
   private PrincipalList withMissing(PrincipalList list, String permission, String orgId) {
      List<WizRequirements.Requirement> requirements = WizRequirements.checkableFor(permission);
      SecurityProvider provider = securityEngine.getSecurityProvider();
      long start = System.currentTimeMillis();

      PrincipalList result = new PrincipalList(
         withMissing(list.users(), Identity.USER, requirements, orgId, provider),
         withMissing(list.groups(), Identity.GROUP, requirements, orgId, provider),
         withMissing(list.roles(), Identity.ROLE, requirements, orgId, provider));
      LOG.debug("Checked {} requirement(s) of {} for {} identities in {} ms", requirements.size(),
                permission,
                list.users().size() + list.groups().size() + list.roles().size(),
                System.currentTimeMillis() - start);
      return result;
   }

   private static List<PrincipalRef> withMissing(List<PrincipalRef> refs, int type,
                                                 List<WizRequirements.Requirement> requirements,
                                                 String orgId, SecurityProvider provider)
   {
      return refs.stream().map(ref -> {
         // the built-in Organization Administrator role holds everything: it is not checked
         if(Boolean.FALSE.equals(ref.grantable())) {
            return ref.withMissing(List.of());
         }

         return ref.withMissing(WizRequirementChecker.missing(
            provider, type, new IdentityID(ref.name(), orgId), requirements));
      }).toList();
   }

   /**
    * The StyleBI permissions each Wiz permission depends on, for the Authorization page: the
    * requirement ids (the page words them), whether each can be checked and granted from here, and
    * which permission needs which.
    */
   @GetMapping("/api/wiz/v1/entitlements/requirements")
   public RequirementCatalog getRequirements(Principal principal)
      throws inetsoft.sree.security.SecurityException
   {
      requirePermission(principal, "entitlement.read");
      List<RequirementInfo> requirements = new ArrayList<>();

      for(WizRequirements.Requirement requirement : WizRequirements.ALL) {
         requirements.add(new RequirementInfo(requirement.id(), true));
      }

      for(String id : WizRequirements.DATA_ONLY) {
         requirements.add(new RequirementInfo(id, false));
      }

      return new RequirementCatalog(requirements, WizRequirements.mapping());
   }

   /**
    * Grants one identity the StyleBI permissions its Wiz permission needs and it lacks. Only
    * additions are made. The caller must be an administrator who may edit StyleBI's action
    * permissions: holding {@code entitlement.write} is not enough to change StyleBI's security.
    * What cannot be granted from here (a folder that inherits from a parent that grants the action
    * to others, or something only a site administrator may change) is reported, not failed.
    */
   @PostMapping("/api/wiz/v1/entitlements/requirements/grant")
   public RequirementGrantResult grantRequirements(
      @RequestBody(required = false) RequirementGrantRequest request, Principal principal)
      throws inetsoft.sree.security.SecurityException
   {
      Principal real = requirePermission(principal, "entitlement.write");

      if(request == null) {
         throw badRequest("body: required");
      }

      String permission = request.permission();

      if(permission == null || !WizPermissions.ALL.contains(permission)) {
         throw badRequest("permission: must be one of " + WizPermissions.ALL);
      }

      int type = identityType(request.principalType());
      requireVisible(real, permission);
      OrganizationManager orgManager = OrganizationManager.getInstance();
      boolean siteAdmin = orgManager.isSiteAdmin(real);

      if(!siteAdmin && !orgManager.isOrgAdmin(real) ||
         !securityEngine.checkPermission(real, ResourceType.EM_COMPONENT,
                                         "settings/security/actions", ResourceAction.ACCESS))
      {
         throw new ResponseStatusException(
            HttpStatus.FORBIDDEN,
            "granting StyleBI permissions requires an administrator who can edit the action " +
            "permissions");
      }

      String orgId = orgManager.getCurrentOrgID(principal);
      IdentityID id = resolveIdentity(request.principal(), type, orgId, true);
      List<WizRequirements.Requirement> requirements = WizRequirements.checkableFor(permission);
      WizRequirementChecker.Outcome outcome;
      List<String> stillMissing;
      SecurityProvider provider;

      synchronized(WRITE_LOCK) {
         provider = securityEngine.getSecurityProvider();
         Set<String> lacking = new HashSet<>(
            WizRequirementChecker.missing(provider, type, id, requirements));
         List<WizRequirements.Requirement> toGrant =
            requirements.stream().filter(r -> lacking.contains(r.id())).toList();
         ensureFolders(toGrant, real);
         outcome = WizRequirementChecker.grant(provider, type, id, orgId, toGrant, siteAdmin,
                                               SUtil.isMultiTenant());
         // the stored permissions changed: ask again instead of assuming
         stillMissing = WizRequirementChecker.missing(provider, type, id, requirements);
      }

      // outside the lock: the audit backend may do database I/O
      for(String granted : outcome.granted()) {
         auditRequirement(principal, WizRequirements.find(granted),
                          "grant " + request.principalType() + " " + id.getName(), orgId, provider);
      }

      Map<String, String> notGrantable = new LinkedHashMap<>();
      outcome.notGrantable().forEach((key, reason) -> notGrantable.put(key, reason.name()));
      return new RequirementGrantResult(outcome.granted(), notGrantable, stillMissing);
   }

   /**
    * Creates the folders the requirements are about when they are not there yet, as the
    * administrator who grants: the first save would otherwise have to create them, which needs
    * WRITE on the repository root. A failure is logged and does not stop the grant.
    */
   void ensureFolders(List<WizRequirements.Requirement> requirements, Principal caller) {
      for(WizRequirements.Requirement requirement : requirements) {
         if(!requirement.folder()) {
            continue;
         }

         try {
            WizRequirementChecker.ensureFolder(assetRepository(), requirement, caller);
         }
         catch(Exception e) {
            LOG.warn("Could not create the folder of requirement {}", requirement.id(), e);
         }
      }
   }

   /** The repository the folders live in; a seam for tests. */
   AssetRepository assetRepository() {
      return inetsoft.uql.asset.internal.AssetUtil.getAssetRepository(false);
   }

   /**
    * Flattens an EM security tree into the caller's organization's users, groups (with the
    * enclosing group of a nested one) and organization roles (with their direct parent roles).
    * Covers both tree shapes: the
    * single-tenant one (top-level users/groups/roles folders, global and organization roles mixed)
    * and the multi-tenant one (an organization node holding the folders, plus a top-level roles
    * folder of global roles). Folders are root nodes and the organization node is not an
    * identity, so neither is listed.
    */
   static PrincipalList flatten(SecurityTreeRootModel tree, String orgId,
                                SecurityProvider provider)
   {
      Map<String, PrincipalRef> users = new LinkedHashMap<>();
      Map<String, PrincipalRef> groups = new LinkedHashMap<>();
      Map<String, PrincipalRef> roles = new LinkedHashMap<>();

      for(SecurityTreeNode root : new SecurityTreeNode[] {
         tree.users(), tree.groups(), tree.roles(), tree.organizations() })
      {
         if(root != null) {
            collect(root, null, orgId, provider, tree.isMultiTenant(), users, groups, roles);
         }
      }

      return new PrincipalList(sorted(users), sorted(groups), sorted(roles));
   }

   /**
    * Walks one tree, keeping the first entry per name. A group that belongs to several parent
    * groups appears under each of them in the tree, so it is reported with the first parent the
    * walk meets; the parent is display-only (a hint in the name picker), never used for a grant.
    */
   private static void collect(SecurityTreeNode node, String parentGroup, String orgId,
                               SecurityProvider provider, boolean multiTenant,
                               Map<String, PrincipalRef> users, Map<String, PrincipalRef> groups,
                               Map<String, PrincipalRef> roles)
   {
      boolean folder = node.root() || node.type() == Identity.ORGANIZATION;
      IdentityID id = node.identityID();
      String childParent = parentGroup;

      // The built-in Organization Administrator role has no organization. Multi-tenant only: a
      // single-tenant deployment has no organization administrator tier.
      if(!folder && multiTenant && node.type() == Identity.ROLE && id != null &&
         id.getOrgID() == null && provider.isOrgAdministratorRole(id))
      {
         roles.putIfAbsent(id.getName(), role(id, orgId, provider, false));
      }
      // a user can also appear under each group it belongs to: the first occurrence is kept
      else if(!folder && id != null && orgId.equals(id.getOrgID())) {
         String name = id.getName();

         switch(node.type()) {
         case Identity.USER -> users.putIfAbsent(name, new PrincipalRef(name, null));
         case Identity.GROUP -> {
            groups.putIfAbsent(name, new PrincipalRef(name, parentGroup));
            childParent = name;
         }
         case Identity.ROLE -> {
            // single tenant keeps leaving out an org-admin-flag role; multi-tenant lists it as an
            // ordinary organization role
            if(multiTenant || !provider.isOrgAdministratorRole(id)) {
               roles.putIfAbsent(name, role(id, orgId, provider, true));
            }
         }
         default -> {
         }
         }
      }

      for(SecurityTreeNode child : node.children()) {
         collect(child, childParent, orgId, provider, multiTenant, users, groups, roles);
      }
   }

   private static PrincipalRef role(IdentityID id, String orgId, SecurityProvider provider,
                                    boolean grantable)
   {
      return new PrincipalRef(id.getName(), null, inherits(id, orgId, provider), grantable);
   }

   /**
    * The direct parent roles of a role, by name: those of the caller's organization and the
    * built-in Organization Administrator role. Other global parents (the site administrator role)
    * are not offered to an organization caller, so they are not named either. The tree repeats a
    * role under each parent, so the parents come from the role itself, not from the walk.
    */
   private static List<String> inherits(IdentityID id, String orgId, SecurityProvider provider) {
      Role role = provider.getRole(id);
      IdentityID[] parents = role == null ? null : role.getRoles();

      if(parents == null) {
         return List.of();
      }

      return Arrays.stream(parents)
         .filter(p -> p != null && (orgId.equals(p.getOrgID()) ||
            (p.getOrgID() == null && provider.isOrgAdministratorRole(p))))
         .map(IdentityID::getName)
         .distinct()
         .toList();
   }

   private static List<PrincipalRef> sorted(Map<String, PrincipalRef> refs) {
      return refs.values().stream()
         .sorted(Comparator.comparing(PrincipalRef::name, String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(PrincipalRef::name))
         .toList();
   }

   @PostMapping("/api/wiz/v1/entitlements/grants")
   public GrantEntry setGrant(@RequestBody(required = false) GrantRequest request,
                              Principal principal)
      throws inetsoft.sree.security.SecurityException
   {
      Principal real = requirePermission(principal, "entitlement.write");

      if(request == null) {
         throw badRequest("body: required");
      }

      String permission = request.permission();

      if(permission == null || !WizPermissions.ALL.contains(permission)) {
         throw badRequest("permission: must be one of " + WizPermissions.ALL);
      }

      int type = identityType(request.principalType());

      if(!(request.granted() instanceof Boolean)) {
         throw badRequest("granted: must be the JSON boolean true or false");
      }

      boolean granted = (Boolean) request.granted();
      requireVisible(real, permission);

      if(granted && SUtil.isMultiTenant() &&
         !ActionPermissionService.isOrgAdminAction(ResourceType.WIZ_PERMISSION, permission))
      {
         throw badRequest("permission '" + permission +
                          "' is not grantable in multi-tenant mode");
      }

      String orgId = OrganizationManager.getInstance().getCurrentOrgID(principal);
      IdentityID id = resolveIdentity(request.principal(), type, orgId, granted);

      // One node only: this serializes the read-modify-write below inside this JVM. A cluster
      // would need storage-level help (compare-and-set), which this does not provide.
      GrantEntry result;
      boolean changed;
      SecurityProvider provider = securityEngine.getSecurityProvider();

      synchronized(WRITE_LOCK) {
         provider = securityEngine.getSecurityProvider();
         Permission existing =
            provider.getPermission(ResourceType.WIZ_PERMISSION, permission, orgId);
         // The stored object is live and Permission.clone() shares its edited-flag map, so the
         // update works on a copy whose flag map is also its own: nothing reachable from the stored
         // permission may change before setPermission succeeds.
         Permission updated = existing == null ? new Permission() : (Permission) existing.clone();
         updated.setOrgEditedGrantAll(existing == null || existing.getOrgEditedGrantAll() == null ?
            new HashMap<>() : new HashMap<>(existing.getOrgEditedGrantAll()));
         Set<String> names = ownGrantNames(updated, type, orgId);

         // GET lists organization-less (global) grantees too, but only the caller's own bucket can
         // be edited here, so a revoke of one must say so instead of silently doing nothing
         if(!granted && !names.contains(id.getName()) && isGlobalGrant(updated, type, id.getName())) {
            throw badRequest("principal: this grant is global (organization-less) and can only " +
                             "be changed in the Enterprise Manager");
         }

         changed = granted ? names.add(id.getName()) : names.remove(id.getName());

         if(changed) {
            setGrantNames(updated, type, names, orgId);

            // The organization's edited flag follows SecurityService.setPermission (Bug #78041):
            // a grant sets it, and a write that leaves no grant for the organization removes it, so
            // the permission derives from its default again. A revoke that leaves a grant keeps it.
            if(granted) {
               updated.updateGrantAllByOrg(orgId, true);
            }
            else if(!hasAnyGrant(updated, orgId)) {
               updated.removeGrantAllByOrg(orgId);
            }

            try {
               provider.setPermission(ResourceType.WIZ_PERMISSION, permission, updated, orgId);
            }
            catch(RuntimeException e) {
               LOG.error("Failed to store Wiz permission {}", permission, e);
               throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                                                 "the grant could not be stored");
            }

         }

         result = read(provider, permission, orgId).withChanged(changed);
      }

      // outside the lock: the audit backend may do database I/O
      if(changed) {
         audit(principal, permission,
               (granted ? "grant " : "revoke ") + request.principalType() + " " + id.getName(),
               orgId, provider);
      }

      return result;
   }

   /**
    * Removes every grantee of the permission's ACCESS action in the caller's organization and
    * clears the organization's edited flag, restoring the default behaviour. It only removes, so
    * unlike a grant it is also allowed for the global config.* names in multi-tenant mode (it is
    * the clean-up path). Only the caller's organization bucket is removed: grants with no
    * organization (global role grants) are kept, and the returned {@code roles} still lists them.
    * The default-allow outcome of an end-user permission is not affected by them: it depends on
    * the organization's edited flag, which the reset clears, so after a reset the permission is
    * held by everybody again even while such a global grant remains.
    */
   @PostMapping("/api/wiz/v1/entitlements/grants/reset")
   public GrantEntry resetGrants(@RequestBody(required = false) ResetRequest request,
                                 Principal principal)
      throws inetsoft.sree.security.SecurityException
   {
      Principal real = requirePermission(principal, "entitlement.write");

      if(request == null) {
         throw badRequest("body: required");
      }

      String permission = request.permission();

      if(permission == null || !WizPermissions.ALL.contains(permission)) {
         throw badRequest("permission: must be one of " + WizPermissions.ALL);
      }

      requireVisible(real, permission);

      String orgId = OrganizationManager.getInstance().getCurrentOrgID(principal);
      GrantEntry result;
      boolean changed = false;
      SecurityProvider provider = securityEngine.getSecurityProvider();

      synchronized(WRITE_LOCK) {
         Permission existing =
            provider.getPermission(ResourceType.WIZ_PERMISSION, permission, orgId);

         if(existing != null && (existing.hasOrgEditedGrantAll(orgId) || hasOwnGrants(existing, orgId))) {
            Permission updated = (Permission) existing.clone();
            updated.setOrgEditedGrantAll(existing.getOrgEditedGrantAll() == null ?
               new HashMap<>() : new HashMap<>(existing.getOrgEditedGrantAll()));
            Set<String> none = Set.of();
            updated.setUserGrantsForOrg(ResourceAction.ACCESS, none, orgId);
            updated.setGroupGrantsForOrg(ResourceAction.ACCESS, none, orgId);
            updated.setRoleGrantsForOrg(ResourceAction.ACCESS, none, orgId);
            updated.setOrganizationGrantsForOrg(ResourceAction.ACCESS, none, orgId);
            updated.removeGrantAllByOrg(orgId);

            try {
               provider.setPermission(ResourceType.WIZ_PERMISSION, permission, updated, orgId);
            }
            catch(RuntimeException e) {
               LOG.error("Failed to reset Wiz permission {}", permission, e);
               throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                                                 "the reset could not be stored");
            }

            changed = true;
         }

         result = read(provider, permission, orgId).withChanged(changed);
      }

      if(changed) {
         audit(principal, permission, "reset all grants", orgId, provider);
      }

      return result;
   }

   private static boolean hasOwnGrants(Permission perm, String orgId) {
      for(int type : new int[] { Identity.USER, Identity.GROUP, Identity.ROLE,
                                 Identity.ORGANIZATION })
      {
         if(perm.getGrants(ResourceAction.ACCESS, type, orgId).stream()
            .anyMatch(g -> orgId.equals(g.getOrganizationID())))
         {
            return true;
         }
      }

      return false;
   }

   /**
    * Refuses a permission the caller does not see in the list: an organization administrator of a
    * multi-tenant deployment has no say over the global permissions, so a direct call may not
    * change one either (grant, revoke or reset). A site administrator is not affected.
    */
   private void requireVisible(Principal real, String permission) {
      if(ActionPermissionService.isOrgAdministrator(securityEngine.getSecurityProvider(), real) &&
         !ActionPermissionService.isOrgAdminAction(ResourceType.WIZ_PERMISSION, permission))
      {
         throw new ResponseStatusException(
            HttpStatus.FORBIDDEN, "permission '" + permission + "' is not administered by an " +
            "organization administrator");
      }
   }

   /** Answers the real (non-wiz) user the permission was checked on. */
   private Principal requirePermission(Principal principal, String permission)
      throws inetsoft.sree.security.SecurityException
   {
      AdminAiCallerGuard.requireBearerAuthenticatedRequest();

      if(!(principal instanceof XPrincipal)) {
         throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
      }

      Principal real = (XPrincipal) principal;

      if(!securityEngine.checkPermission(
         real, ResourceType.WIZ_PERMISSION, permission, ResourceAction.ACCESS))
      {
         throw new ResponseStatusException(HttpStatus.FORBIDDEN, permission + " required");
      }

      return real;
   }

   private static int identityType(String type) {
      if(type != null) {
         switch(type) {
         case "user":
            return Identity.USER;
         case "group":
            return Identity.GROUP;
         case "role":
            return Identity.ROLE;
         default:
            break;
         }
      }

      throw badRequest("principalType: must be one of user, group, role");
   }

   private IdentityID resolveIdentity(String raw, int type, String orgId, boolean mustExist) {
      if(raw == null || raw.isBlank()) {
         throw badRequest("principal: required");
      }

      if(raw.length() > MAX_PRINCIPAL_LENGTH) {
         throw badRequest("principal: must be at most " + MAX_PRINCIPAL_LENGTH + " characters");
      }

      AdminIdentityRefs.Kind kind = switch(type) {
         case Identity.USER -> AdminIdentityRefs.Kind.USER;
         case Identity.GROUP -> AdminIdentityRefs.Kind.GROUP;
         default -> AdminIdentityRefs.Kind.ROLE;
      };
      AdminIdentityRefs.Directory directory =
         AdminIdentityRefs.of(() -> securityEngine.getSecurityProvider());
      // every failure gets the same message: the parser's own messages would tell a caller which
      // organization ids exist
      String notFound = "principal: no such " + kind.name().toLowerCase() +
         " in the caller's organization";
      IdentityID id;

      try {
         id = AdminIdentityRefs.parse("principal", raw, orgId, kind, false, false, directory);
      }
      catch(IllegalArgumentException e) {
         throw badRequest(notFound);
      }

      if(id == null) {
         throw badRequest(notFound);
      }

      // A revoke only has to name an org-scoped identity: the grantee may have been deleted since,
      // and a grant that is not there is an idempotent no-op.
      if(!mustExist) {
         return id;
      }

      if(!directory.exists(kind, id)) {
         throw badRequest(notFound);
      }

      // directory.exists() also accepts a global (organization-less) role under the caller's org
      // (it falls back to (name, null)); a grant stored for it never matches its members, whose
      // role identity has no organization. Same test as SecurityService.isGlobalRole.
      if(kind == AdminIdentityRefs.Kind.ROLE &&
         securityEngine.getSecurityProvider().getRole(id) == null)
      {
         throw badRequest("principal: global roles cannot be granted Wiz permissions; " +
                          "use an organization role");
      }

      return id;
   }

   private static GrantEntry read(SecurityProvider provider, String permission, String orgId) {
      Permission perm = provider.getPermission(ResourceType.WIZ_PERMISSION, permission, orgId);

      if(perm == null) {
         return new GrantEntry(permission, List.of(), List.of(), List.of(), false,
                               WizPermissions.isDefaultAllow(permission));
      }

      return new GrantEntry(permission,
                            names(perm.getOrgScopedUserGrants(ResourceAction.ACCESS, orgId)),
                            names(perm.getOrgScopedGroupGrants(ResourceAction.ACCESS, orgId)),
                            names(perm.getOrgScopedRoleGrants(ResourceAction.ACCESS, orgId)),
                            perm.hasOrgEditedGrantAll(orgId) && WizPermissions.isEndUser(permission),
                            WizPermissions.isDefaultAllow(permission));
   }

   private static List<String> names(Set<IdentityID> ids) {
      return ids.stream().map(IdentityID::getName).sorted().collect(Collectors.toList());
   }

   /** The grantees stored in the caller's own bucket (global, org-less grants are left alone). */
   private static Set<String> ownGrantNames(Permission perm, int type, String orgId) {
      return perm.getGrants(ResourceAction.ACCESS, type, orgId).stream()
         .filter(g -> orgId.equals(g.getOrganizationID()))
         .map(Permission.PermissionIdentity::getName)
         .collect(Collectors.toCollection(TreeSet::new));
   }

   /** Any grant of any action for the organization, including organization-less role grants. */
   private static boolean hasAnyGrant(Permission perm, String orgId) {
      for(ResourceAction action : ResourceAction.values()) {
         for(int type : new int[] { Identity.USER, Identity.GROUP, Identity.ROLE,
                                    Identity.ORGANIZATION })
         {
            if(!perm.getGrants(action, type, orgId).isEmpty()) {
               return true;
            }
         }
      }

      return false;
   }

   private static boolean isGlobalGrant(Permission perm, int type, String name) {
      return perm.getGrants(ResourceAction.ACCESS, type, null).stream()
         .anyMatch(g -> g.getOrganizationID() == null && name.equals(g.getName()));
   }

   private static void setGrantNames(Permission perm, int type, Set<String> names, String orgId) {
      switch(type) {
      case Identity.USER -> perm.setUserGrantsForOrg(ResourceAction.ACCESS, names, orgId);
      case Identity.GROUP -> perm.setGroupGrantsForOrg(ResourceAction.ACCESS, names, orgId);
      default -> perm.setRoleGrantsForOrg(ResourceAction.ACCESS, names, orgId);
      }
   }

   private static void audit(Principal principal, String permission, String description,
                             String orgId, SecurityProvider provider)
   {
      try {
         ActionRecord record = SUtil.getActionRecord(
            principal, ActionRecord.ACTION_NAME_EDIT,
            ResourceType.WIZ_PERMISSION + ":" + permission + " [" + description + "]",
            ActionRecord.OBJECT_TYPE_OBJECTPERMISSION);
         String orgName = provider.getOrgNameFromID(orgId);
         record.setResourceOrganization(orgId);
         record.setResourceOrganizationName(orgName == null ? orgId : orgName);
         Audit.getInstance().auditAction(record, principal);
      }
      catch(Exception e) {
         // an audit failure must not replace the outcome of the write
         LOG.error("Failed to audit Wiz permission grant change", e);
      }
   }

   private static void auditRequirement(Principal principal,
                                        WizRequirements.Requirement requirement,
                                        String description, String orgId,
                                        SecurityProvider provider)
   {
      try {
         ActionRecord record = SUtil.getActionRecord(
            principal, ActionRecord.ACTION_NAME_EDIT,
            requirement.type() + ":" + requirement.resource() + " " + requirement.action() +
               " [" + description + "] (Wiz requirement " + requirement.id() + ")",
            ActionRecord.OBJECT_TYPE_OBJECTPERMISSION);
         String orgName = provider.getOrgNameFromID(orgId);
         record.setResourceOrganization(orgId);
         record.setResourceOrganizationName(orgName == null ? orgId : orgName);
         Audit.getInstance().auditAction(record, principal);
      }
      catch(Exception e) {
         // an audit failure must not replace the outcome of the write
         LOG.error("Failed to audit the grant of Wiz requirement {}", requirement.id(), e);
      }
   }

   private static ResponseStatusException badRequest(String message) {
      return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
   }

   /**
    * As in StyleBI's own permission save, revoking the last grantee restores the default; the
    * "restricted to nobody" state can only come from a deleted grantee or an EM edit, and the
    * explicit reset clears it.
    *
    * @param restricted   true only for end-user permissions whose default allow is switched off for
    *                     the organization; the grantee lists then name who still holds it,
    *                     possibly nobody. Always false for an admin permission, which is denied
    *                     unless granted whatever the organization's edited flag says.
    * @param defaultAllow true for an end-user permission, which everybody holds while it is not
    *                     restricted; false for an admin permission, denied unless granted.
    * @param changed      set only on the response of a grant, revoke or reset: whether the call
    *                     changed anything (false for a repeated grant, a revoke of a grantee that
    *                     is not held, a reset with nothing to clear); null (left out of the JSON)
    *                     on a read.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record GrantEntry(String permission, List<String> users, List<String> groups,
                            List<String> roles, boolean restricted, boolean defaultAllow,
                            Boolean changed)
   {
      public GrantEntry(String permission, List<String> users, List<String> groups,
                        List<String> roles, boolean restricted, boolean defaultAllow)
      {
         this(permission, users, groups, roles, restricted, defaultAllow, null);
      }

      GrantEntry withChanged(boolean changed) {
         return new GrantEntry(permission, users, groups, roles, restricted, defaultAllow,
                               changed);
      }
   }

   public record ResetRequest(String permission) {
   }

   /** {@code granted} is read as an Object so that only a real JSON boolean is accepted. */
   public record GrantRequest(String permission, String principalType, String principal,
                              Object granted)
   {
   }

   /** The names the caller may grant to, each list sorted by name. */
   public record PrincipalList(List<PrincipalRef> users, List<PrincipalRef> groups,
                               List<PrincipalRef> roles)
   {
   }

   /**
    * @param name      the organization-local name, as {@code POST .../grants} takes it.
    * @param parent    the enclosing group of a nested group; null (and left out of the JSON)
    *                  otherwise.
    * @param inherits  roles only: the names of the role's direct parent roles; null (left out of
    *                  the JSON) for a user or group.
    * @param grantable roles only: false for the built-in Organization Administrator role, which
    *                  is shown but cannot be granted; null (left out of the JSON) for a user or
    *                  group.
    */
   @JsonInclude(JsonInclude.Include.NON_NULL)
   public record PrincipalRef(String name, String parent, List<String> inherits,
                              Boolean grantable, List<String> missing)
   {
      public PrincipalRef(String name, String parent, List<String> inherits, Boolean grantable) {
         this(name, parent, inherits, grantable, null);
      }

      public PrincipalRef(String name, String parent) {
         this(name, parent, null, null, null);
      }

      PrincipalRef withMissing(List<String> missing) {
         return new PrincipalRef(name, parent, inherits, grantable, missing);
      }
   }

   /**
    * @param id        the requirement id the Authorization page words.
    * @param checkable whether it can be checked for an identity and granted from here; false for a
    *                  permission that follows the data the user asks about.
    */
   public record RequirementInfo(String id, boolean checkable) {
   }

   /** What each Wiz permission needs in StyleBI: the known requirements, and who needs which. */
   public record RequirementCatalog(List<RequirementInfo> requirements,
                                    Map<String, List<String>> byPermission)
   {
   }

   public record RequirementGrantRequest(String permission, String principalType,
                                         String principal)
   {
   }

   /**
    * @param granted      the requirement ids granted by this call.
    * @param notGrantable the requirement ids that could not be granted from here, each with why:
    *                     {@code INHERITED_FOLDER} or {@code SITE_ADMIN_ONLY}.
    * @param missing      what the identity still lacks, checked again after the grant.
    */
   public record RequirementGrantResult(List<String> granted, Map<String, String> notGrantable,
                                        List<String> missing)
   {
   }

   private static final int MAX_PRINCIPAL_LENGTH = 256;
   private static final Object WRITE_LOCK = new Object();
   private static final Logger LOG = LoggerFactory.getLogger(WizEntitlementGrantController.class);
   private final SecurityEngine securityEngine;
   private final SecurityTreeServer securityTreeServer;
}
