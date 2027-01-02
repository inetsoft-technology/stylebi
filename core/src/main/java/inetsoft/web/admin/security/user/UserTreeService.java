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
package inetsoft.web.admin.security.user;

import inetsoft.mv.MVManager;
import inetsoft.report.internal.license.LicenseManager;
import inetsoft.sree.PropertiesEngine;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.DataCycleManager;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.portal.CustomTheme;
import inetsoft.sree.portal.CustomThemesManager;
import inetsoft.sree.security.*;
import inetsoft.sree.web.dashboard.DashboardManager;
import inetsoft.sree.web.dashboard.DashboardRegistryManager;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.uql.asset.sync.DependencyTool;
import inetsoft.uql.erm.HiddenColumns;
import inetsoft.uql.erm.XDataModel;
import inetsoft.uql.erm.vpm.VirtualPrivateModel;
import inetsoft.uql.util.Identity;
import inetsoft.util.*;
import inetsoft.web.admin.properties.PropertyValueValidator;
import inetsoft.util.audit.*;
import inetsoft.util.log.LogLevel;
import inetsoft.web.RecycleBin;
import inetsoft.web.admin.favorites.FavoritesService;
import inetsoft.web.admin.general.LocalizationSettingsService;
import inetsoft.web.admin.general.model.LocalizationModel;
import inetsoft.web.admin.security.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.annotation.SubscribeMapping;
import org.springframework.stereotype.Service;

import java.rmi.RemoteException;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.Lock;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
public class UserTreeService {
   @Autowired
   public UserTreeService(AuthenticationProviderService authenticationProviderService,
                          SystemAdminService systemAdminService,
                          IdentityService identityService,
                          LocalizationSettingsService localizationSettingsService,
                          SecurityEngine securityEngine,
                          IdentityThemeService themeService,
                          SimpMessagingTemplate messagingTemplate,
                          FavoritesService favoritesService,
                          DataCycleManager dataCycleManager,
                          LicenseManager licenseManager,
                          MVManager mvManager,
                          IndexedStorage indexedStorage,
                          CustomThemesManager customThemesManager,
                          DashboardRegistryManager dashboardRegistryManager,
                          XRepository xRepository,
                          DependencyStorageService dependencyStorageService,
                          RecycleBin recycleBin)
   {
      this.authenticationProviderService = authenticationProviderService;
      this.systemAdminService = systemAdminService;
      this.identityService = identityService;
      this.localizationSettingsService = localizationSettingsService;
      this.securityEngine = securityEngine;
      this.themeService = themeService;
      this.messagingTemplate = messagingTemplate;
      this.customThemesManager = customThemesManager;
      this.dashboardRegistryManager = dashboardRegistryManager;
      this.editOrganizationListener = new EditOrganizationListener(messagingTemplate, securityEngine);
      this.favoritesService = favoritesService;
      this.dataCycleManager = dataCycleManager;
      this.licenseManager = licenseManager;
      this.mvManager = mvManager;
      this.indexedStorage = indexedStorage;
      this.xRepository = xRepository;
      this.dependencyStorageService = dependencyStorageService;
      this.recycleBin = recycleBin;
   }

   /**
    * Sets the dashboard manager, which removes the viewsheets of the dashboard creates refused
    * while a user is renamed (Bug #78101). It is resolved when it is used.
    */
   @Autowired
   public void setDashboardManager(ObjectProvider<DashboardManager> dashboardManager) {
      this.dashboardManager = dashboardManager;
   }

   public List<String> getOrganizationTree(String providerName, Principal principal) {
      final AuthenticationProvider provider = providerName == null ?
         getSecurityProvider().getAuthenticationProvider() :
         authenticationProviderService.getProviderByName(providerName);

      final String[] organizations = provider.getOrganizationIDs();

      return Arrays.stream(organizations)
      .sorted()
      .collect(Collectors.toList());
   }

   public SecurityTreeNode getUserRoot(AuthenticationProvider provider, Principal principal,
                                boolean isMultiTenant, String curOrgID, String currOrgName)
   {
      String rootOrgUserKey = new IdentityID("Users", curOrgID).convertToKey();
      boolean readOnly = !getSecurityProvider().checkPermission(
         principal, ResourceType.SECURITY_USER, rootOrgUserKey, ResourceAction.ADMIN) &&
         !OrganizationManager.getInstance().isOrgAdmin(principal);

      List <SecurityTreeNode> userChildren = getFilteredUsers(provider.getUsers(), principal);

      //filter multi-tenant users to this organization only
      if(isMultiTenant) {
         userChildren = userChildren.stream()
            .filter(node -> {
               User u = AuthenticationChain.lookupListedUser(
                  provider, node.identityID(), () -> provider.getUser(node.identityID()));
               return u != null && u.getOrganizationID().equals(curOrgID);
            })
            .collect(Collectors.toList());
      }

      String name = "Users";
      IdentityID id = new IdentityID(name, curOrgID);

      return SecurityTreeNode.builder()
         .label(Catalog.getCatalog(principal).getString(name))
         .identityID(id)
         .organization(currOrgName)
         .type(Identity.USER)
         .children(userChildren)
         .root(!isMultiTenant)
         .readOnly(readOnly)
         .build();
   }

   private List<SecurityTreeNode> getFilteredUsers(IdentityID[] users, Principal principal) {
      return Arrays.stream(users)
         .filter(r -> Boolean.TRUE.equals(AuthenticationChain.lookupListedUser(
            getSecurityProvider(), r, () -> getSecurityProvider().checkPermission(
               principal, ResourceType.SECURITY_USER, r.convertToKey(), ResourceAction.ADMIN))))
         .sorted()
         .map(this::createSecurityTreeNode)
         .collect(Collectors.toList());
   }

   public SecurityTreeNode getGroupRoot(AuthenticationProvider provider, Principal principal,
                                 boolean isMultiTenant, String curOrg)
   {
      final IdentityID[] groups = provider.getGroups();

      Set<String> childGroups = Arrays.stream(groups)
         .map(provider::getGroup)
         .filter(Objects::nonNull)
         .filter(g -> g.getGroups().length > 0)
         .map(Group::getName)
         .collect(Collectors.toSet());

      final Map<String, List<Identity>> groupMemberMap = provider.createGroupMemberMap(curOrg);

      List <SecurityTreeNode> groupChildren = Arrays.stream(groups)
            .filter(group -> !childGroups.contains(group.name))
            .filter(group -> !"".equals(group.name))
            .sorted()
            .map(groupName -> getGroup(provider, groupMemberMap, groupName, principal))
            .filter(Optional::isPresent)
            .map(Optional::get)
            .collect(Collectors.toList());

      //filter multi-tenant groups to this organization only
      if(isMultiTenant) {
         groupChildren = groupChildren.stream()
            .filter(node -> provider.getGroup(node.identityID()).getOrganizationID().equals(curOrg))
            .collect(Collectors.toList());
      }

      String name = "Groups";
      String rootGroupKey = new IdentityID(name, curOrg).convertToKey();
      boolean readOnly = !getSecurityProvider().checkPermission(
         principal, ResourceType.SECURITY_GROUP, rootGroupKey, ResourceAction.ADMIN) &&
         !OrganizationManager.getInstance().isOrgAdmin(principal);

      IdentityID id = new IdentityID(name, curOrg);

      return SecurityTreeNode.builder()
         .label(Catalog.getCatalog(principal).getString(name))
         .identityID(id)
         .organization(curOrg)
         .type(Identity.GROUP)
         .children(groupChildren)
         .root(!isMultiTenant)
         .readOnly(readOnly)
         .build();
   }

   private Optional<SecurityTreeNode> getGroup(AuthenticationProvider provider,
                                               Map<String, List<Identity>> groupMemberMap,
                                               IdentityID groupName,
                                               Principal principal)
   {
      final Identity[] groupMembers = provider.getGroupMembers(groupName, groupMemberMap);

      List<SecurityTreeNode> groupChildren = Arrays.stream(groupMembers)
         .filter(i -> i.getType() == Identity.GROUP)
         .map(Identity::getIdentityID)
         .sorted()
         .map(g -> getGroup(provider, groupMemberMap, g, principal))
         .filter(Optional::isPresent)
         .map(Optional::get)
         .collect(Collectors.toList());

      IdentityID[] groupUsers = Arrays.stream(groupMembers)
         .filter(identity -> identity.getType() == Identity.USER)
         .map(Identity::getIdentityID)
         .toArray(IdentityID[]::new);
      List<SecurityTreeNode> userChildren = getFilteredUsers(groupUsers, principal);

      boolean readOnly = !getSecurityProvider().checkPermission(
         principal, ResourceType.SECURITY_GROUP, groupName.convertToKey(), ResourceAction.ADMIN);

      if(readOnly && groupChildren.isEmpty() && userChildren.isEmpty()) {
         return Optional.empty();
      }

      return Optional.of(SecurityTreeNode.builder()
         .label(groupName.name)
         .organization(groupName.orgID)
         .identityID(groupName)
         .type(Identity.GROUP)
         .addAllChildren(groupChildren)
         .addAllChildren(userChildren)
         .root(false)
         .readOnly(readOnly)
         .build());
   }

   public SecurityTreeNode getRoleTree(AuthenticationProvider provider, Principal principal,
                                        boolean isMultiTenant, String curOrg)
   {
      final boolean allRolesReadOnly = !(getSecurityProvider().checkPermission(
         principal, ResourceType.SECURITY_ROLE, new IdentityID("Roles", curOrg).convertToKey(), ResourceAction.ADMIN) ||
         getSecurityProvider().checkPermission(
            principal, ResourceType.SECURITY_ROLE, new IdentityID("Organization Roles", curOrg).convertToKey(), ResourceAction.ADMIN));

      final Role[] roles = Arrays.stream(provider.getRoles())
         .sorted()
         .map(provider::getRole)
         .filter(Objects::nonNull)
         .toArray(Role[]::new);

      List <SecurityTreeNode> roleChildren = getRoleChildren(roles, allRolesReadOnly, principal);

      if(!isMultiTenant) {
         //filter any org admin roles that are not sys admin from appearing
         roleChildren = roleChildren.stream()
            .filter(node -> provider.getRole(node.identityID()).getOrganizationID() == null
               || provider.getRole(node.identityID()).getOrganizationID().equals(curOrg))
            .filter(node -> !(!provider.isSystemAdministratorRole(node.identityID()) &&
                             (provider.isOrgAdministratorRole(node.identityID()))))
            .collect(Collectors.toList());
      }
      else if(OrganizationManager.getInstance().isSiteAdmin(principal)) {
            //filter global only
            roleChildren = roleChildren.stream()
               .filter(node -> provider.getRole(node.identityID()).getOrganizationID() == null)
               .collect(Collectors.toList());
         }
      else {
         roleChildren = Collections.emptyList();
      }


      final List<SecurityTreeNode> topChildrenNodes = (roleChildren).stream()
         .filter(r -> {
            Role role = provider.getRole(r.identityID());

            if(role == null) {
               return false;
            }

            return role.getRoles() == null || role.getRoles().length == 0;
         })
         .collect(Collectors.toList());

      return SecurityTreeNode.builder()
         .label(Catalog.getCatalog(principal).getString("Roles"))
         .identityID(new IdentityID("Roles", curOrg))
         .type(Identity.ROLE)
         .children(topChildrenNodes)
         .root(true)
         .readOnly(allRolesReadOnly)
         .build();
   }

   private List<SecurityTreeNode> getRoleChildren(Role[] roles, boolean allRolesReadOnly,
                                                  Principal principal)
   {
      final Map<IdentityID, List<Role>> parentRoleMap = new HashMap<>();

      for(Role role : roles) {
         final IdentityID[] parentRoles = role.getRoles() == null ? new IdentityID[0] : role.getRoles();

         for(IdentityID parentRole : parentRoles) {
            parentRoleMap.compute(parentRole, (key, list) -> {
               if(list == null) {
                  list = new ArrayList<>(1);
               }

               list.add(role);
               return list;
            });
         }
      }

      final List<SecurityTreeNode> topLevelNodes = new ArrayList<>();
      final Map<IdentityID, SecurityTreeNode> roleMap = new HashMap<>();

      for(Role role : roles) {
         if(role != null && !"".equals(role.getName())) {
            boolean hasPermission = !allRolesReadOnly || getSecurityProvider().checkPermission(
               principal, ResourceType.SECURITY_ROLE, role.getIdentityID().convertToKey(), ResourceAction.ASSIGN);
            List<SecurityTreeNode> children =
               getRoleChildren(role.getIdentityID(), allRolesReadOnly,
                               !allRolesReadOnly || hasPermission, parentRoleMap, roleMap,
                               principal);

            //filter out other organizations
            children = children.stream().filter(child -> {
                  Role childRole = getSecurityProvider().getRole(child.identityID());

                  return (childRole != null && (
                  (role.getOrganizationID() == null && childRole.getOrganizationID() == null) ||
                  (role.getOrganizationID() != null && (role.getOrganizationID().equals(childRole.getOrganizationID()) ||
                     childRole.getOrganizationID() == null && OrganizationManager.getInstance().getCurrentOrgID().equals(role.getOrganizationID()))) ||
                  (role.getOrganizationID() == null && OrganizationManager.getInstance().getCurrentOrgID().equals(childRole.getOrganizationID()))));
            })
            .collect(Collectors.toList());

            if((role.getRoles().length == 0 || role.getOrganizationID() == null) &&
               (!allRolesReadOnly || hasPermission ||
               children.size() > 0))
            {
               SecurityTreeNode node = SecurityTreeNode.builder()
                  .children(children)
                  .label(role.getName())
                  .identityID(role.getIdentityID())
                  .type(role.getType())
                  .root(false)
                  .readOnly(allRolesReadOnly)
                  .build();
               topLevelNodes.add(node);
            }
         }
      }

      return topLevelNodes;
   }

   private Map<IdentityID, List<IdentityID>> getRolesParentMap(IdentityID[] roles,
                                                               AuthenticationProvider provider)
   {
      final Map<IdentityID, List<IdentityID>> parentRoleMap = new HashMap<>();

      for(IdentityID roleId : roles) {
         Role role = provider.getRole(roleId);
         final IdentityID[] parentRoles = role.getRoles() == null ? new IdentityID[0] :
            role.getRoles();

         for(IdentityID parentRole : parentRoles) {
            parentRoleMap.compute(parentRole, (key, list) -> {
               if(list == null) {
                  list = new ArrayList<>(1);
               }

               list.add(roleId);
               return list;
            });
         }
      }

      return parentRoleMap;
   }

   private SecurityTreeNode getRoleNode(Role role, boolean allRolesReadOnly,
                                        boolean inheritPermission,
                                        Map<IdentityID, List<Role>> parentRoleMap,
                                        Map<IdentityID, SecurityTreeNode> roleMap,
                                        Principal principal)
   {
      SecurityTreeNode node = roleMap.get(role.getIdentityID());

      if(node == null) {
         node = SecurityTreeNode.builder()
            .children(getRoleChildren(role.getIdentityID(), allRolesReadOnly, inheritPermission,
                                      parentRoleMap, roleMap, principal))
            .label(role.getName())
            .identityID(role.getIdentityID())
            .type(role.getType())
            .root(false)
            .readOnly(allRolesReadOnly)
            .build();
         roleMap.put(role.getIdentityID(), node);
      }

      return node;
   }

   private List<SecurityTreeNode> getRoleChildren(
      IdentityID parentRoleName,
      boolean allRolesReadOnly,
      boolean inheritPermission,
      Map<IdentityID, List<Role>> parentRoleMap,
      Map<IdentityID, SecurityTreeNode> roleMap,
      Principal principal)
   {
      final List<Role> childRoles = parentRoleMap.get(parentRoleName);

      if(childRoles == null) {
         return Collections.emptyList();
      }

      final List<SecurityTreeNode> childNodes = new ArrayList<>(childRoles.size());

      for(Role childRole : childRoles) {
         boolean hasPermission = false;

         if(childRole == null) {
            continue;
         }

         if(!allRolesReadOnly || inheritPermission ||
            (hasPermission = getSecurityProvider().checkPermission(
               principal, ResourceType.SECURITY_ROLE, childRole.getIdentityID().convertToKey(), ResourceAction.ASSIGN)))
         {
            childNodes.add(getRoleNode(childRole, allRolesReadOnly,
                                       inheritPermission || hasPermission, parentRoleMap, roleMap,
                                       principal));
         }
      }

      return childNodes;
   }

   /**
    * Create a new group
    */
   EditGroupPaneModel createGroup(String selectedProvider, String parentGroup, Principal principal)
   {
      SecurityProvider securityProvider = securityEngine.getSecurityProvider();
      String currOrgId = OrganizationManager.getInstance().getCurrentOrgID();

      if(!securityProvider.checkPermission(principal, ResourceType.SECURITY_GROUP,
                                           IdentityID.getIdentityRootResorucePath(currOrgId), ResourceAction.ADMIN))
      {
         return null;
      }

      ActionRecord actionRecord =
         SUtil.getActionRecord(principal, ActionRecord.ACTION_NAME_CREATE,
                               null, ActionRecord.OBJECT_TYPE_USERPERMISSION);
      IdentityInfoRecord identityInfoRecord = null;

      try {
         final AuthenticationProvider provider =
            authenticationProviderService.getProviderByName(selectedProvider);

         if(!(provider instanceof EditableAuthenticationProvider)) {
            return null;
         }

         String currOrgID =  OrganizationManager.getInstance().getCurrentOrgID();

         if(provider.getOrganization(currOrgID) == null) {
            throw new InvalidOrgException(Catalog.getCatalog().getString("em.security.invalidOrganizationPassed"));
         }

         identityService.checkSystemAdminParentGroup(parentGroup, currOrgID, principal);
         FSGroup identity = null;
         String warning = null;

         for(int i = 0; identity == null; i++) {
            String name = "group" + i;
            IdentityID id = new IdentityID(name, currOrgID);

            if(provider.getGroup(id) == null) {
               identity = new FSGroup(id);
               addOrganizationMember(currOrgID, name, (EditableAuthenticationProvider) provider);

               if(parentGroup != null) {
                  identity.setGroups(new String[]{ parentGroup });
               }

               ((EditableAuthenticationProvider) provider).addGroup(identity);
               // Bug #78217, the group is already created, a failed grant is shown as a warning
               warning = identityService.createIdentityPermissions(
                  id, ResourceType.SECURITY_GROUP, principal);
            }
         }

         actionRecord.setObjectName(identity.getName());
         identityInfoRecord = SUtil.getIdentityInfoRecord(identity.getIdentityID(),
                                                          identity.getType(),
                                                          IdentityInfoRecord.ACTION_TYPE_CREATE,
                                                          null,
                                                          IdentityInfoRecord.STATE_NONE);

         return EditGroupPaneModel.builder()
            .name(identity.getName())
            .organization(currOrgID)
            .identityNames(getOrgGroups(provider, currOrgID))
            .members(new ArrayList<>())
            .roles(new ArrayList<>())
            .permittedIdentities(new ArrayList<>())
            .warning(warning)
            .build();
      }
      catch(Exception e) {
         actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         actionRecord.setActionError(e.getMessage());
         throw e;
      }
      finally {
         Audit.getInstance().auditAction(actionRecord, principal);

         if(identityInfoRecord != null) {
            Audit.getInstance().auditIdentityInfo(identityInfoRecord, principal);
         }
      }
   }

   EditGroupPaneModel getGroupModel(String selectedProvider, IdentityID groupID, Principal principal)
   {
      String orgGroupRoot = "Groups";

      final AuthenticationProvider currentProvider =
         authenticationProviderService.getProviderByName(selectedProvider);

      if(currentProvider.getOrganization(OrganizationManager.getInstance().getCurrentOrgID()) == null) {
         throw new InvalidOrgException(Catalog.getCatalog().getString("em.security.invalidOrganizationPassed"));
      }

      if((!SUtil.isMultiTenant() || !securityEngine.isSecurityEnabled()) && isGroupRoot(groupID, principal) &&
         (getSecurityProvider().checkPermission(principal, ResourceType.SECURITY_GROUP,
                   new IdentityID(orgGroupRoot, OrganizationManager.getInstance().getCurrentOrgID()).convertToKey(), ResourceAction.ADMIN) ||
          getSecurityProvider().checkPermission(principal, ResourceType.SECURITY_GROUP, groupID.convertToKey(), ResourceAction.ADMIN)))
      {
         return getRootGroupModel(principal, currentProvider);
      }

      boolean orgAdmin = OrganizationManager.getInstance().isOrgAdmin(principal);

      if(SUtil.isMultiTenant() && securityEngine.isSecurityEnabled() &&
         isGroupRoot(groupID, principal) && (orgAdmin || hasOrgAdminPermission(OrganizationManager.getInstance().getCurrentOrgID(), principal) ||
         getSecurityProvider().checkPermission(principal, ResourceType.SECURITY_GROUP,
                      new IdentityID(orgGroupRoot, OrganizationManager.getInstance().getCurrentOrgID()).convertToKey(), ResourceAction.ADMIN) ||
         getSecurityProvider().checkPermission(principal, ResourceType.SECURITY_GROUP, orgGroupRoot, ResourceAction.ADMIN)))
      {
         return getRootGroupModelForOrg(principal, OrganizationManager.getInstance().getCurrentOrgID(), currentProvider);
      }

      final Group group = currentProvider.getGroup(groupID);

      if(group == null) {
         throw new MessageException(Catalog.getCatalog().getString(
            "em.security.groupNotFound", groupID.getName()));
      }

      if(!OrganizationManager.getInstance().isSiteAdmin(principal)) {
         if(Arrays.stream(group.getRoles()).anyMatch(currentProvider::isSystemAdministratorRole)) {
            throw new MessageException(Catalog.getCatalog().getString("em.security.orgAdmin.identityPermissionDenied"));
         }
      }

      IdentityInfo info = identityService
         .getIdentityInfo(groupID, Identity.GROUP, currentProvider);

      String org = group.getOrganizationID();
      if(org == null || "".equals(org)) {
         org = Organization.getDefaultOrganizationID();
      }

      String orgID = getSecurityProvider().getOrganization(org).getId();

      return EditGroupPaneModel.builder()
         .name(groupID.name)
         .members(info.getMembers())
         .roles(Arrays.asList(group.getRoles()))
         .organization(org)
         .permittedIdentities(
            filterOtherOrgs(identityService.getPermission(groupID, ResourceType.SECURITY_GROUP, orgID, principal)))
         .editable(currentProvider instanceof EditableAuthenticationProvider)
         .theme(themeService.getTheme(groupID, CustomTheme::getGroups))
         .build();
   }

   private EditGroupPaneModel getRootGroupModel(Principal principal,
                                                AuthenticationProvider currentProvider)
   {
      String org = OrganizationManager.getInstance().getCurrentOrgName(principal);
      String orgID = OrganizationManager.getInstance().getUserOrgId(principal);

      return EditGroupPaneModel.builder()
         .name("Groups")
         .label(Catalog.getCatalog(principal).getString("Groups"))
         .editable(currentProvider instanceof EditableAuthenticationProvider)
         .permittedIdentities(
            filterOtherOrgs(identityService.getPermission(new IdentityID("Groups", orgID),
                                                          ResourceType.SECURITY_GROUP, orgID, principal)))
         .root(true)
         .build();
   }

   private EditGroupPaneModel getRootGroupModelForOrg(Principal principal, String orgID,
                                                      AuthenticationProvider currentProvider)
   {
      IdentityID rootGroup = new IdentityID("Groups", orgID);

      return EditGroupPaneModel.builder()
         .name("Groups")
         .label(Catalog.getCatalog(principal).getString("Groups"))
         .organization(orgID)
         .editable(currentProvider instanceof EditableAuthenticationProvider)
         .permittedIdentities(
            filterOtherOrgs(identityService.getPermission(rootGroup,
                                                          ResourceType.SECURITY_GROUP, orgID, principal)))
         .root(true)
         .build();
   }

   private boolean isGroupRoot(IdentityID group, Principal principal) {
      String groupRoot = "Groups";
      String orgGroupRoot = groupRoot + IdentityID.KEY_DELIMITER + OrganizationManager.getInstance().getCurrentOrgID();
      String defOrgGroupRoot = groupRoot + IdentityID.KEY_DELIMITER +Organization.getDefaultOrganizationID();

      return Tool.equals(group.name, groupRoot) || Tool.equals(group.name, orgGroupRoot) || Tool.equals(group.name, defOrgGroupRoot);
   }

   void editGroup(String providerName, IdentityID group, EditGroupPaneModel model, Principal principal)
      throws Exception
   {
      // The caller was authorized on the path group only, so the body must name that same group.
      // Otherwise the IDs below would be built from an identity that was never authorized.
      if(group == null || !Tool.equals(model.oldName(), group.getName()) ||
         !Tool.equals(model.organization(), group.getOrgID(), false))
      {
         throw new java.lang.SecurityException("Unauthorized access to edit group \"" + model.oldName() +
            "\": the request does not match the group being edited, by user " + principal);
      }

      IdentityID root = new IdentityID("Groups", group.getOrgID());

      String currOrgID = OrganizationManager.getInstance().getCurrentOrgID();

      if(securityEngine.getSecurityProvider().getOrganization(currOrgID) == null) {
         throw new InvalidOrgException(Catalog.getCatalog().getString("em.security.invalidOrganizationPassed"));
      }

      if(isGroupRoot(new IdentityID(model.name(), group.orgID), principal)) {
         if(getSecurityProvider().checkPermission(principal, ResourceType.SECURITY_GROUP, root.convertToKey(), ResourceAction.ADMIN) ||
            getSecurityProvider().checkPermission(principal, ResourceType.SECURITY_GROUP, new IdentityID(model.name(), group.getOrgID()).convertToKey(), ResourceAction.ADMIN))
         {
            identityService.setIdentityPermissions(
               root, root, ResourceType.SECURITY_GROUP, principal, model.permittedIdentities(), group.getOrgID());
         }

         return;
      }

      final AuthenticationProvider provider =
         authenticationProviderService.getProviderByName(providerName);
      final Group oldGroup = provider.getGroup(group);

      if(oldGroup == null) {
         throw new MessageException(Catalog.getCatalog().getString(
            "em.security.groupNotFound", group.getName()));
      }

      // build every identity that is written below from the stored (authorized) group
      final IdentityID storedID = oldGroup.getIdentityID();
      final String groupOrgID = storedID.getOrgID() == null || storedID.getOrgID().isEmpty() ?
         group.getOrgID() : storedID.getOrgID();
      final IdentityID oldID = new IdentityID(storedID.getName(), groupOrgID);
      final IdentityID newID = new IdentityID(model.name(), groupOrgID);

      if(!Objects.equals(model.organization(), groupOrgID)) {
         // case-variant org id: write with the stored org id
         model = EditGroupPaneModel.builder().from(model).organization(groupOrgID).build();
      }

      if(!OrganizationManager.getInstance().isSiteAdmin(principal)) {
         checkGroupEditedHasSysAdmin(oldGroup, model, principal);
      }

      final IdentityModification groupChange =
         systemAdminService.getGroupModification(oldGroup, model, principal);

      if(!systemAdminService.hasSysAdmin(Collections.singleton(groupChange))) {
         throw new MessageException(Catalog.getCatalog().getString("em.security.noSystemAdmin"));
      }
      else if(!systemAdminService.hasOrgAdmin(Collections.singleton(groupChange))) {
         throw new MessageException(Catalog.getCatalog().getString("em.security.noOrgAdmin"));
      }

      // if the group has admin permission on themselves, rename the group in the grant
      List<IdentityModel> permittedIdentities = getRenamedPermittedIdentities(
         model.permittedIdentities(), Identity.GROUP, oldID, newID);
      identityService.setIdentity(oldGroup, model, provider, principal);
      // scope by the permission-checked group from the path, not the organization in the body
      themeService.updateIdentityTheme(group.name, model.name(), group.orgID, model.theme(),
                                       CustomTheme::getGroups, principal);
      // the rename is already saved, so a failed permission write must not skip the migration;
      // the failure is reported after it
      RuntimeException permissionFailure = null;

      try {
         identityService.setIdentityPermissions(oldID, newID, ResourceType.SECURITY_GROUP,
                                                principal, permittedIdentities, groupOrgID);
      }
      catch(RuntimeException e) {
         permissionFailure = e;
      }

      try {
         if(!oldID.equals(newID)) {
            migrateGroupRename(oldID, newID);
         }
      }
      catch(Exception e) {
         if(permissionFailure == null) {
            throw e;
         }

         permissionFailure.addSuppressed(e);
      }

      if(permissionFailure != null) {
         throw permissionFailure;
      }
   }

   /**
    * Updates the stored data that references a renamed group: the schedule tasks that run as the
    * group or email it, and the data cycle notifications. The data of a same-named user is left
    * untouched.
    *
    * @param oldID the old group ID, which also gives the organization to update.
    * @param newID the new group ID.
    */
   public void migrateGroupRename(IdentityID oldID, IdentityID newID) throws Exception {
      if(newID.equals(oldID)) {
         return;
      }

      IndexedStorage storage = indexedStorage;
      DataCycleManager cycleManager = dataCycleManager;

      // the data cycle migration resolves the current org, which is not the group's org when a
      // site admin edits a group of another org
      OrganizationManager.runInOrgScope(oldID.getOrgID(), () -> {
         storage.migrateStorageData(oldID, newID, Identity.GROUP);
         cycleManager.updateCycleInfoNotify(oldID.getName(), newID.getName(), false);
         return null;
      });
   }

   /**
    * Create a new user
    */
   EditUserPaneModel createUser(String providerName, String parentGroup, Principal principal) {
      SecurityProvider securityProvider = securityEngine.getSecurityProvider();
      String currOrgId = OrganizationManager.getInstance().getCurrentOrgID();

      if(!securityProvider.checkPermission(principal, ResourceType.SECURITY_USER,
                                           IdentityID.getIdentityRootResorucePath(currOrgId), ResourceAction.ADMIN))
      {
         return null;
      }

      ActionRecord actionRecord = SUtil.getActionRecord(
         principal, ActionRecord.ACTION_NAME_CREATE, null,
         ActionRecord.OBJECT_TYPE_USERPERMISSION);
      IdentityInfoRecord identityInfoRecord = null;
      final AuthenticationProvider provider =
         authenticationProviderService.getProviderByName(providerName);
      Principal oldPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setContextPrincipal(principal);
      String currOrgID = OrganizationManager.getInstance().getCurrentOrgID();

      if(securityEngine.getSecurityProvider().getOrganization(currOrgID) == null) {
         throw new InvalidOrgException(Catalog.getCatalog().getString("em.security.invalidOrganizationPassed"));
      }

      try {
         if(!(provider instanceof EditableAuthenticationProvider)) {
            return null;
         }

         identityService.checkSystemAdminParentGroup(parentGroup, currOrgID, principal);
         EditableAuthenticationProvider editProvider = (EditableAuthenticationProvider) provider;
         String prefix = "user";
         FSUser identity;

         for(int i = 0; ; i++) {
            String name = prefix + i;
            IdentityID id = new IdentityID(name, currOrgID);

            if(provider.getUser(id) == null) {
               identity = new FSUser(id);
               identity.setOrganization(currOrgID);
               addOrganizationMember(currOrgID, name, editProvider);
               identity.setRoles(identityService.filterAssignableDefaultRoles(
                                    getDefaultRoles(editProvider, currOrgID), principal)
                                    .toArray(new IdentityID[0]));
               if(parentGroup != null) {
                  identity.setGroups(new String[] { parentGroup });
               }

               editProvider.addUser(identity);
               break;
            }
         }

         String state = IdentityInfoRecord.STATE_ACTIVE;
         actionRecord.setObjectName(identity.getName());
         identityInfoRecord = SUtil.getIdentityInfoRecord(identity.getIdentityID(),
                                                          identity.getType(),
                                                          IdentityInfoRecord.ACTION_TYPE_CREATE,
                                                          null, state);

         // Bug #78217, the user is already created, a failed grant is shown as a warning
         String warning = identityService.createIdentityPermissions(
            identity.getIdentityID(), ResourceType.SECURITY_USER, principal);

         List<String> localesList = localizationSettingsService.getModel().locales()
            .stream().map(LocalizationModel::label).collect(Collectors.toList());

         return EditUserPaneModel.builder()
            .name(identity.getName())
            .alias("")
            .email("")
            .organization(currOrgID)
            .identityNames(getOrgGroups(provider, currOrgID))
            .members(new ArrayList<>())
            .roles(new ArrayList<>())
            .permittedIdentities(new ArrayList<>())
            .localesList(localesList)
            .theme(themeService.getTheme(identity.getIdentityID(), CustomTheme::getUsers))
            .newUser(true)
            .supportChangePassword(true)
            .warning(warning)
            .build();
      }
      catch(Exception e) {
         actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         actionRecord.setActionError(e.getMessage());
         throw e;
      }
      finally {
         ThreadContext.setContextPrincipal(oldPrincipal);
         Audit.getInstance().auditAction(actionRecord, principal);

         if(identityInfoRecord != null) {
            Audit.getInstance().auditIdentityInfo(identityInfoRecord, principal);
         }
      }
   }

   private void addOrganizationMember(String orgID, String memberName, EditableAuthenticationProvider provider) {
      Organization org = provider.getOrganization(orgID);
      List<String> members = org.getMembers() != null ? new ArrayList<>(Arrays.asList(org.getMembers())) : new ArrayList<>();
      members.add(memberName);
      org.setMembers(members.toArray(new String[0]));
      provider.setOrganization(orgID, org);
   }

   public EditUserPaneModel getUserModel(String provider, IdentityID userName, Principal principal) {
      AuthenticationProvider currentProvider =
         authenticationProviderService.getProviderByName(provider);
      String rootUser = "Users";
      String orgID = OrganizationManager.getInstance().getCurrentOrgID();

      if(securityEngine.getSecurityProvider().getOrganization(orgID) == null) {
         throw new InvalidOrgException(Catalog.getCatalog().getString("em.security.invalidOrganizationPassed"));
      }

      if(rootUser.equals(userName.name) &&
         (getSecurityProvider().checkPermission(principal, ResourceType.SECURITY_USER, new IdentityID(rootUser, OrganizationManager.getInstance().getCurrentOrgID()).convertToKey(), ResourceAction.ADMIN) ||
            getSecurityProvider().checkPermission(principal, ResourceType.SECURITY_USER, userName.convertToKey(), ResourceAction.ADMIN)))
      {
         return getRootUserModel(principal, currentProvider);
      }

      User user = currentProvider.getUser(userName);

      if(user == null) {
         throw new MessageException(Catalog.getCatalog().getString(
            "em.security.userNotFound", userName.getName()));
      }

      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());

      if(SUtil.isMultiTenant()) {
         if(!OrganizationManager.getInstance().isSiteAdmin(principal)) {
            if(Arrays.stream(user.getRoles()).anyMatch(currentProvider::isSystemAdministratorRole)) {
               throw new MessageException(Catalog.getCatalog().getString("em.security.orgAdmin.identityPermissionDenied"));
            }
         }
      }

      List<IdentityModel> grantedUsers =
         identityService.getPermission(userName, ResourceType.SECURITY_USER, orgID, principal);
      IdentityInfo info = identityService.getIdentityInfo(userName, Identity.USER, currentProvider);
      List<LocalizationModel> locales = localizationSettingsService.getModel().locales();
      List<String> localesList = locales.stream()
         .map(LocalizationModel::label).collect(Collectors.toList());

      String locale = null;

      for(LocalizationModel localeModel : locales) {
         String loc = String.join("_", localeModel.language(), localeModel.country());

         if(loc.equals(user.getLocale())) {
            locale = localeModel.label();
         }
      }

      String[] emails = user.getEmails();

      String org = user.getOrganizationID();
      if(org == null || "".equals(org)) {
         org = Organization.getDefaultOrganizationID();
      }

      return EditUserPaneModel.builder()
         .name(userName.name)
         .password(null)
         .status(user.isActive())
         .organization(org)
         .alias(user.getAlias())
         .email(emails != null ? String.join(",", emails) : "")
         .locale(locale == null ? "" : locale)
         .identityNames(getOrgGroups(currentProvider, org))
         .members(info.getMembers())
         .roles(Arrays.asList(info.getRoles()))
         .permittedIdentities(filterOtherOrgs(grantedUsers))
         .editable(user.isEditable() && currentProvider instanceof EditableAuthenticationProvider)
         .currentUser(userName.equals(pId))
         .localesList(localesList)
         .theme(themeService.getTheme(userName, CustomTheme::getUsers))
         .supportChangePassword(Tool.isEmptyString(user.getGoogleSSOId()))
         .hasPassword(!Tool.isEmptyString(user.getPassword()))
         .build();
   }

   /**
    * Create a new user
    */
   public EditOrganizationPaneModel createOrganization(String copyFromOrgID, String providerName,
                                                       String orgName, String orgID, Principal principal,
                                                       String defaultPassword)
   {
      ActionRecord actionRecord = SUtil.getActionRecord(
         principal, ActionRecord.ACTION_NAME_CREATE, null,
         ActionRecord.OBJECT_TYPE_USERPERMISSION);
      IdentityInfoRecord identityInfoRecord = null;
      final AuthenticationProvider provider =
         authenticationProviderService.getProviderByName(providerName);
      Principal oldPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setContextPrincipal(principal);
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
      String newOrgId = null;
      Lock createLock = null;

      try {
         // creating (or cloning) an organization is a site admin operation, an org admin must
         // not be able to reach it through the users settings component they hold
         if(SUtil.isMultiTenant() && !OrganizationManager.getInstance().isSiteAdmin(principal)) {
            throw new java.lang.SecurityException("Unauthorized access to create organization");
         }

         if(!(provider instanceof EditableAuthenticationProvider)) {
            return null;
         }

         // Bug #79875, before an id is looked up, an interrupted clone or id change is finished
         // or undone, its half done state would make the id unusable
         recoverInterruptedOperations(principal);

         // Bug #79867, the next free id is chosen and the organization registered under one
         // cluster lock, otherwise concurrent requests pick the same id and the later add
         // overwrites the earlier one. Released in the finally below on every exit.
         Lock acquired = createOrganizationLock();
         acquired.lock();
         createLock = acquired;

         EditableAuthenticationProvider editProvider = (EditableAuthenticationProvider) provider;
         SecurityProvider securityProvider = securityEngine.getSecurityProvider();
         FSOrganization identity;
         IdentityID newOrgKey = new IdentityID(orgName, orgID);

         if(Tool.isEmptyString(orgID)) {
            String prefix = "organization";
            for(int i = 0; ; i++) {
               final String orgKey = prefix + i;
               boolean found = Arrays.stream(getSecurityProvider().getOrganizationIDs()).anyMatch(o -> o.equalsIgnoreCase(orgKey)) ||
                  Arrays.stream(getSecurityProvider().getOrganizationNames()).anyMatch(o -> o.equalsIgnoreCase(orgKey)) ||
                  getSecurityProvider().getOrgNameFromID(orgKey) != null ||
                  // skip ids whose data space paths exist, they are not this org's own files
                  OrganizationIdRules.hasDataSpacePaths(orgKey);

               if(!found) {
                  newOrgKey = new IdentityID(orgKey, orgKey);
                  break;
               }
            }
         }
         else if(editProvider.getOrganization(orgID) != null ||
            Arrays.stream(securityProvider.getOrganizationIDs())
               .anyMatch(o -> o != null && o.equalsIgnoreCase(orgID)))
         {
            // provided org id already exists (org ids are case-insensitive), return error
            throw new MessageException(Catalog.getCatalog().getString("em.duplicateOrganizationID"));
         }
         else if(editProvider.getOrgIdFromName(orgName) != null) {
            //provided org name already exists, return error
            throw new MessageException(Catalog.getCatalog().getString("em.duplicateOrganizationName"));
         }
         else {
            // org names and ids share one case-insensitive namespace
            throwOrgIdentityConflict(
               OrganizationIdentityConflict.find(securityProvider, null, orgName, orgID));
         }

         OrganizationIdRules.checkCreate(orgID);
         newOrgId = newOrgKey.orgID;
         fireCreateOrganizationEvent(EditOrganizationEvent.STARTED, copyFromOrgID, newOrgId, principal);

         if(copyFromOrgID != null && !Tool.isEmptyString(copyFromOrgID)) {
            if(Tool.isEmptyString(defaultPassword)) {
               throw new MessageException(Catalog.getCatalog().getString("em.cloneOrg.passwordRequired"));
            }

            try {
               IdentityService.validatePasswordStrength(defaultPassword);
            }
            catch(MessageException e) {
               throw new MessageException(
                  Catalog.getCatalog().getString("em.cloneOrg.passwordInvalid"));
            }

            Organization fromOrg = provider.getOrganization(copyFromOrgID);
            List<IdentityID> userList = Arrays.stream(provider.getUsers()).filter(user ->
               user.getOrgID().equals(copyFromOrgID)).collect(Collectors.toList());
            int namedUserCount = getNamedUserCount();
            int userCount = provider.getUsers().length + userList.size();

            if(namedUserCount > 0 && userCount > namedUserCount) {
               Catalog catalog = Catalog.getCatalog(ThreadContext.getContextPrincipal());
               throw new MessageException(
                  catalog.getString("em.namedUsers.exceeded", userCount, namedUserCount));
            }

            editProvider.copyOrganization(fromOrg, newOrgKey.orgID, identityService, themeService, dashboardRegistryManager, dataCycleManager, principal, false, defaultPassword);
            identity = (FSOrganization) editProvider.getOrganization(newOrgKey.orgID);
         }
         else {
            FSOrganization newOrganization = new FSOrganization(newOrgKey);
            editProvider.addOrganization(newOrganization);
            identity = newOrganization;
         }

         List<IdentityModel> defMembers = new ArrayList<IdentityModel>();
         String state = IdentityInfoRecord.STATE_NONE;
         actionRecord.setObjectName(identity.getId());
         identityInfoRecord = SUtil.getIdentityInfoRecord(identity.getIdentityID(),
                                                          identity.getType(),
                                                          IdentityInfoRecord.ACTION_TYPE_CREATE,
                                                          null, state);

         List<String> localesList = localizationSettingsService.getModel().locales()
            .stream().map(LocalizationModel::label).collect(Collectors.toList());

         return EditOrganizationPaneModel.builder()
            .name(identity.getName())
            .id(identity.getId())
            .oldId(identity.getId())
            .identityNames(getOrgGroups(provider, newOrgKey.orgID))
            .members(defMembers)
            .roles(new ArrayList<>())
            .permittedIdentities(new ArrayList<>())
            .localesList(localesList)
            .theme(identity.getTheme())
            .currentUserName(pId.name)
            .build();
      }
      catch(Exception e) {
         actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         actionRecord.setActionError(e.getMessage());
         newOrgId = null;
         throw e;
      }
      finally {
         try {
            ThreadContext.setContextPrincipal(oldPrincipal);
            Audit.getInstance().auditAction(actionRecord, principal);

            if(identityInfoRecord != null) {
               Audit.getInstance().auditIdentityInfo(identityInfoRecord, principal);
            }

            //update to new organization
            if(newOrgId != null) {
               OrganizationManager.getInstance().setCurrentOrgID(newOrgId);
            }
         }
         finally {
            if(createLock != null) {
               createLock.unlock();
            }
         }
      }
   }

   /**
    * Cluster-wide lock serializing organization creation. Separate from the recovery lock of
    * {@link OrgOperationRecovery}, which a clone must not hold for its whole duration.
    */
   Lock createOrganizationLock() {
      return Cluster.getInstance().getLock(
         UserTreeService.class.getName() + ".createOrganization.lock");
   }

   private int getNamedUserCount() {
      LicenseManager manager = licenseManager;
      return manager.getNamedUserCount() + manager.getNamedUserViewerSessionCount();
   }

   public EditOrganizationPaneModel getOrganizationModel(String provider, IdentityID orgID, Principal principal,
                                                         boolean setTheme, String newTheme)
   {
      AuthenticationProvider currentProvider =
         authenticationProviderService.getProviderByName(provider);

      if(currentProvider.getOrganization(OrganizationManager.getInstance().getCurrentOrgID()) == null) {
         throw new InvalidOrgException(Catalog.getCatalog().getString("em.security.invalidOrganizationPassed"));
      }

      if(Catalog.getCatalog(principal).getString("Organizations").equals(orgID.name) &&
         getSecurityProvider().checkPermission(
            principal, ResourceType.SECURITY_ORGANIZATION, "*", ResourceAction.ADMIN))
      {
         return getRootOrganizationModel(principal, currentProvider);
      }

      Organization organization = orgID.orgID == null ? null :
         currentProvider.getOrganization(orgID.orgID);

      // a key without a matching org id (e.g. name only) must not resolve to another organization
      if(organization == null || !Tool.equals(organization.getName(), orgID.name)) {
         throw new MessageException(Catalog.getCatalog().getString(
            "em.security.organization.not.exist", orgID.name));
      }

      List<PropertyModel> properties = new ArrayList<>();
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
      Set<Object> keyset = SreeEnv.getProperties().keySet();
      String orgPrefix = PropertiesEngine.getOrgPropertyPrefix(orgID.getOrgID());

      for(Object key : keyset) {
         String qualifiedName = (String) key;

         if(!qualifiedName.startsWith(orgPrefix)) {
            continue;
         }

         // a global-only setting stored as an org override is never used, so don't show it as
         // an org setting or post it back on save. It stays in EM All Properties, where it can be
         // deleted (Bug #77885).
         if(PropertiesEngine.isExcludedOrgProperty(qualifiedName)) {
            continue;
         }

         String propName = qualifiedName.substring(orgPrefix.length());

         // read by the already-org-qualified key (orgScope=false) instead of re-resolving the
         // bare name against the CALLER's current org (orgScope=true), which silently drops
         // every property whenever the caller is viewing an org other than their own
         String propValue = SreeEnv.getProperty(qualifiedName, false, false);

         if(propValue != null) {
            properties.add(PropertyModel.builder().name(propName).value(propValue).build());
         }
      }

      List<IdentityModel> grantedOrganizations =
         identityService.getPermission(orgID, ResourceType.SECURITY_ORGANIZATION, orgID.orgID, principal);

      IdentityInfo info = identityService.getIdentityInfo(orgID, Identity.ORGANIZATION, currentProvider);

      List<LocalizationModel> locales = localizationSettingsService.getModel().locales();
      List<String> localesList = locales.stream()
         .map(LocalizationModel::label).collect(Collectors.toList());

      String locale = null;

      for(LocalizationModel localeModel : locales) {
         String loc = String.join("_", localeModel.language(), localeModel.country());

         if(loc.equals(organization.getLocale())) {
            locale = localeModel.label();
         }
      }

      List<IdentityModel> members = getOrganizationMembers(info.getMembers(), principal);
      Set<CustomTheme> themes = customThemesManager.getCustomThemes();
      String themeID = null;

      if(setTheme) {
         themeID = newTheme;
      }
      else {
         for(CustomTheme theme : themes) {
            if(organization.getTheme() != null &&
               organization.getTheme().equals(theme.getId()))
            {
               themeID = organization.getTheme();
            }
         }
      }

      return EditOrganizationPaneModel.builder()
         .name(orgID.name)
         .id(orgID.orgID)
         .oldId(orgID.orgID)
         .status(organization.isActive())
         .locale(locale == null ? "" : locale)
         .identityNames(getOrgGroups(currentProvider, orgID.orgID))
         .members(members)
         .roles(new ArrayList<>())
         .permittedIdentities(filterOtherOrgs(grantedOrganizations))
         .properties(sortProperties(properties))
         .editable(organization.isEditable() && currentProvider instanceof EditableAuthenticationProvider)
         .currentUser(orgID.name.equals(pId.name))
         .localesList(localesList)
         .theme(themeID)
         .currentUserName(pId.name)
         .build();
   }

   private EditUserPaneModel getRootUserModel(Principal principal, AuthenticationProvider currentProvider) {
      IdentityID rootUser = new IdentityID("Users", OrganizationManager.getInstance().getCurrentOrgID());
      return EditUserPaneModel.builder()
         .name("Users")
         .label(Catalog.getCatalog(principal).getString("Users"))
         .organization(OrganizationManager.getInstance().getCurrentOrgID())
         .editable(currentProvider instanceof EditableAuthenticationProvider)
         .permittedIdentities(
            filterOtherOrgs(identityService.getPermission(rootUser, ResourceType.SECURITY_USER, OrganizationManager.getInstance().getCurrentOrgID(principal), principal)))
         .root(true)
         .build();
   }

   private EditOrganizationPaneModel getRootOrganizationModel(Principal principal,
                                                              AuthenticationProvider currentProvider)
   {
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
      return EditOrganizationPaneModel.builder()
         .name(Catalog.getCatalog(principal).getString("Organizations"))
         .editable(currentProvider instanceof EditableAuthenticationProvider)
         .permittedIdentities(
            filterOtherOrgs(identityService.getPermission("*", ResourceType.SECURITY_ORGANIZATION, principal)))
         .root(true)
         .currentUserName(pId.name)
         .build();
   }

   /**
    * Gets the groups of the given organization. {@link AuthenticationProvider#getGroups()}
    * returns the groups of every organization, so in multi-tenant mode it must be scoped
    * before being sent to the client. Groups without an organization are kept, as in
    * {@link #filterOtherOrgs(List)}.
    */
   static List<IdentityID> getOrgGroups(AuthenticationProvider provider, String orgID) {
      IdentityID[] groups = provider.getGroups();

      if(groups == null) {
         return new ArrayList<>();
      }

      if(!SUtil.isMultiTenant()) {
         return Arrays.stream(groups).toList();
      }

      return Arrays.stream(groups)
         .filter(g -> g != null && (g.orgID == null || Tool.equals(g.orgID, orgID)))
         .toList();
   }

   public List<IdentityModel> filterOtherOrgs(List<IdentityModel> pList) {
      String thisOrg = OrganizationManager.getInstance().getCurrentOrgID();
      return pList.stream()
         //must be valid identity, then must be in this org or global role
         .filter(i -> i.identityID().orgID == null  ||
            i.identityID().orgID.equals(thisOrg))
         .toList();
   }

   /**
    * Edit user model information
    */
   void editUser(EditUserPaneModel model, String providerName,
                 Principal principal) throws Exception
   {
      String rootUser = "Users";
      IdentityID rootID = new IdentityID(rootUser, model.organization());

      if(rootUser.equals(model.name())) {
         if(getSecurityProvider().checkPermission(
            principal, ResourceType.SECURITY_USER, new IdentityID(rootUser, model.organization()).convertToKey(), ResourceAction.ADMIN) ||
            getSecurityProvider().checkPermission(principal, ResourceType.SECURITY_USER, rootID.convertToKey(), ResourceAction.ADMIN))
         {
            identityService.setIdentityPermissions(
              rootID, rootID, ResourceType.SECURITY_USER, principal, model.permittedIdentities(),
              model.organization());
         }

         return;
      }

      final AuthenticationProvider provider =
         authenticationProviderService.getProviderByName(providerName);
      IdentityID oldID = new IdentityID(model.oldName(), model.organization());
      IdentityID newID = new IdentityID(model.name(), model.organization());
      final User oldUser = provider.getUser(oldID);

      if(oldUser == null) {
         throw new MessageException(
            Catalog.getCatalog().getString("em.security.editingUser.not.exist", oldID.getName()));
      }

      if(Tool.isEmptyString(oldUser.getGoogleSSOId()) &&
         Tool.isEmptyString(oldUser.getPassword()) &&
         Tool.isEmptyString(model.password()))
      {
         throw new MessageException(Catalog.getCatalog().getString("em.users.passwordRequired"));
      }

      final IdentityModification userChange =
         systemAdminService.getUserModification(oldUser, model, principal);

      if(!systemAdminService.hasSysAdmin(Collections.singleton(userChange))) {
         throw new MessageException(Catalog.getCatalog().getString("em.security.noSystemAdmin"));
      }
      else if(!systemAdminService.hasOrgAdmin(Collections.singleton(userChange))) {
         throw new MessageException(Catalog.getCatalog().getString("em.security.noSystemAdmin"));
      }

      if(provider instanceof EditableAuthenticationProvider) {
         identityService.setIdentity(oldUser, model, provider, principal);
      }

      themeService.updateUserTheme(model.oldName(), model.name(), model.organization(),
                                   model.theme());

      // if the user has admin permission on themselves, rename the user in the grant
      List<IdentityModel> permittedIdentities = getRenamedPermittedIdentities(
         model.permittedIdentities(), Identity.USER, oldID, newID);
      // the rename is already saved, so a failed permission write must not skip the migration;
      // the failure is reported after it
      RuntimeException permissionFailure = null;

      try {
         identityService.setIdentityPermissions(
            oldID, newID, ResourceType.SECURITY_USER, principal, permittedIdentities,
            model.organization());
      }
      catch(RuntimeException e) {
         permissionFailure = e;
      }

      try {
         migrateUserRename(oldID, newID);
      }
      catch(Exception e) {
         if(permissionFailure == null) {
            throw e;
         }

         permissionFailure.addSuppressed(e);
      }

      if(permissionFailure != null) {
         throw permissionFailure;
      }
   }


   /**
    * Edit organization model information
    */
   void editOrganization(EditOrganizationPaneModel model, String providerName,
                 Principal principal) throws Exception
   {
      final AuthenticationProvider provider =
         authenticationProviderService.getProviderByName(providerName);

      // Bug #79875, before the organization is looked up, an interrupted clone or id change is
      // finished or undone
      if(provider instanceof EditableAuthenticationProvider) {
         // the request edits the organization that the model names. After a recovery of an
         // operation on it, the model is stale: its members would be written over the recovered
         // organization
         String requestedOldId = provider.getOrganizationId(model.oldName());
         IdentityService.checkNotRecovered(recoverInterruptedOperations(principal),
                                           requestedOldId, model.id());
      }

      final Organization oldOrg = provider.getOrganization(provider.getOrganizationId(model.oldName()));
      IdentityID oldID = new IdentityID( model.oldName(), provider.getOrganizationId(model.oldName())) ;
      IdentityID newID = new IdentityID( model.name(), model.id());
      final boolean siteAdmin = OrganizationManager.getInstance().isSiteAdmin(principal);

      if(oldOrg == null) {
         throw new InvalidOrgException(Catalog.getCatalog().getString(
            "em.security.invalidOrganizationPassed"));
      }

      checkPaneOrganization(model, oldOrg);

      // the @PermissionPath on the bare org name resolves against the caller's own org, so a
      // non-site admin must be confined to editing their own current organization here
      if(!siteAdmin && !oldOrg.getId().equalsIgnoreCase(
         OrganizationManager.getInstance().getCurrentOrgID(principal)))
      {
         throw new java.lang.SecurityException(
            "Unauthorized access to organization: " + model.oldName());
      }

      if(!siteAdmin) {
         checkOrgEditedHasSysAdmin(oldOrg, model, principal);
      }

      final IdentityModification orgChange =
         systemAdminService.getOrganizationModification(oldOrg, model, principal);

      if(!systemAdminService.hasSysAdmin(Collections.singleton(orgChange))) {
         throw new MessageException(Catalog.getCatalog().getString("em.security.noSystemAdmin"));
      }
      if(!systemAdminService.hasOrgAdmin(Collections.singleton(orgChange))) {
         throw new MessageException(Catalog.getCatalog().getString("em.security.noOrgAdmin"));
      }

      if(!oldOrg.getName().equals(model.name()) &&
         (Organization.getDefaultOrganizationName().equals(oldOrg.getName()) ||
            Organization.getSelfOrganizationName().equals(oldOrg.getName())))
      {
         // cannot edit Default Organization name
         throw new MessageException(Catalog.getCatalog().getString("em.security.writeDefaultOrgName"));
      }
      // the "is the id changing" trigger must be case-SENSITIVE to match the migration cascade
      // in IdentityService.setOrganizationInfo, which is gated on !Tool.equals(). A case-only
      // rename (e.g. "host-org" -> "HOST-ORG") is a real rename to that cascade, so it must be
      // subjected to this refusal too. The inner comparisons stay case-insensitive: organization
      // ids are case-insensitive to physical storage, whose buckets are keyed by toLowerCase().
      else if(!Tool.equals(oldOrg.getId(), model.id()) &&
              (Organization.getDefaultOrganizationID().equalsIgnoreCase(oldOrg.getId()) ||
               Organization.getSelfOrganizationID().equalsIgnoreCase(oldOrg.getId()))) {
         throw new MessageException(Catalog.getCatalog().getString("em.security.writeDefaultOrgId"));
      }

      if(!Tool.equals(oldID, newID) || !Tool.equals(oldOrg.getId(), model.id())) {
         checkDuplicateOrgIDs(model, oldOrg);
      }

      // before any org property is saved, so a rejected rename or theme leaves nothing behind
      OrganizationIdRules.checkRename(oldOrg.getId(), model.id());
      identityService.checkOrganizationTheme(oldOrg, model, principal);

      // a JVM-wide setting is always read globally, so an organization override of it is never
      // used. Refuse it, as EM All Properties does (Bug #77694), before anything is written so a
      // refused save leaves nothing behind (Bug #77885). Only names that would be written are
      // checked, so a non-site admin's save is never newly refused. getOrganizationModel hides an
      // already-stored override, so an unchanged save does not post it back.
      String orgPrefix = PropertiesEngine.getOrgPropertyPrefix(oldOrg.getId());

      for(PropertyModel property : model.properties()) {
         if((siteAdmin || propertyNames.contains(property.name())) &&
            PropertiesEngine.isExcludedOrgProperty(orgPrefix + property.name()))
         {
            throw new MessageException(
               Catalog.getCatalog(principal).getString(
                  "em.properties.orgOverrideNotAllowed", property.name()),
               LogLevel.INFO, false);
         }

         // the same rule as EM All Properties. A value already stored is posted back unchanged,
         // and doesn't block the save.
         if((siteAdmin || propertyNames.contains(property.name())) &&
            !Tool.equals(property.value(),
                         SreeEnv.getProperty(orgPrefix + property.name(), false, false)))
         {
            String problem = PropertyValueValidator.findProblem(
               property.name(), property.value(), principal);

            if(problem != null) {
               throw new MessageException(problem, LogLevel.INFO, false);
            }
         }
      }

      OrganizationManager.runInOrgScope(oldOrg.getId(), () -> {
         boolean saveProperties = false;

         for(PropertyModel property: model.properties()) {
            // non-site admins may only write the org properties exposed in the EM UI
            if(!siteAdmin && !propertyNames.contains(property.name())) {
               continue;
            }

            SreeEnv.setProperty(property.name(), PropertyValueValidator.canonicalize(
               property.name(), property.value()), true);
            saveProperties = true;
         }

         String[] propertyNames = {"max.row.count", "max.col.count", "max.cell.size", "max.user.count"};
         List<String> properties = model.properties().stream().map(p -> p.name()).toList();

         for(String key : propertyNames) {
            if(SreeEnv.getProperty(key, false, true) != null && !properties.contains(key)) {
               SreeEnv.setProperty(key, null, true);
               saveProperties = true;
            }
         }

         if(saveProperties) {
            SreeEnv.save();
         }

         return null;
      });

      if(provider instanceof EditableAuthenticationProvider) {
         identityService.setIdentity(oldOrg, model, provider, principal);
      }

      ///permitted Identities
      // if the organization has admin permission on themselves, rename the Organization in the grant
      List<IdentityModel> permittedIdentities = getRenamedPermittedIdentities(
         model.permittedIdentities(), Identity.ORGANIZATION, oldID, newID);

      if(!model.name().equals(model.oldName())) {
         permittedIdentities = handleOrgNameChangePermittedIdentities(model.oldName(), model.name(),
            permittedIdentities);
      }

      identityService.setIdentityPermissions(
         oldID, newID, ResourceType.SECURITY_ORGANIZATION, principal,
         permittedIdentities, model.id());
   }

   private List<OrgOperationJournal.Entry> recoverInterruptedOperations(Principal principal) {
      return identityService == null ? List.of() :
         identityService.recoverInterruptedOrganizationOperations(principal);
   }

   /**
    * Bug #79875, refuses the save of a pane that was loaded for another organization id than the
    * one the old name resolves to now. The pane was loaded before the id was changed, by another
    * request or by the recovery of an interrupted change, and its members, that were read while
    * the change ran, are not the members of the organization any more: the save drops every
    * member that the pane lacks (the members of an organization whose change was interrupted
    * are partly moved already, so the pane of it lists few or none).
    */
   static void checkPaneOrganization(EditOrganizationPaneModel model, Organization oldOrg)
      throws MessageException
   {
      String loaded = model.oldId();

      if(loaded != null && !loaded.isEmpty() && !loaded.equals(oldOrg.getId())) {
         throw new MessageException(
            "The ID of organization " + oldOrg.getName() + " was changed from " + loaded +
            " to " + oldOrg.getId() + " after this page was loaded. Reload the organization " +
            "and apply the change again if it is still needed.");
      }
   }

   private void checkDuplicateOrgIDs(EditOrganizationPaneModel model, Organization oldOrg) throws MessageException {
      // org names and ids share one case-insensitive namespace: reject a name or id that equals
      // another org's name or id. Unchanged fields are not checked so existing orgs stay editable.
      throwOrgIdentityConflict(OrganizationIdentityConflict.find(
         securityEngine.getSecurityProvider(), oldOrg, model.name(), model.id()));
   }

   private static void throwOrgIdentityConflict(OrganizationIdentityConflict conflict)
      throws MessageException
   {
      if(conflict == OrganizationIdentityConflict.NAME) {
         throw new MessageException(Catalog.getCatalog().getString("em.duplicateOrganizationName"));
      }
      else if(conflict == OrganizationIdentityConflict.ID) {
         throw new MessageException(Catalog.getCatalog().getString("em.duplicateOrganizationID"));
      }
   }

   private List<IdentityModel> handleOrgNameChangePermittedIdentities(String oldName, String newOrgname, List<IdentityModel> ids) {
      List<IdentityModel> updatedIds = new ArrayList<>();
      for (IdentityModel id : ids ) {
         if(id.type() == Identity.ROLE || id.type() == Identity.GROUP) {
            IdentityID newName = new IdentityID(id.identityID().name, newOrgname);
            updatedIds.add(IdentityModel.builder().identityID(newName).type(id.type()).parentNode(id.parentNode()).build());
         }
         else {
            updatedIds.add(id);
         }
      }
      return updatedIds;
   }

   private List<IdentityModel> getRenamedPermittedIdentities(List<IdentityModel> permittedIdentities,
                                                             int type, IdentityID oldID,
                                                             IdentityID newID)
   {
      if(oldID == null || oldID.equals(newID)) {
         return permittedIdentities;
      }

      return permittedIdentities.stream().map(identity -> {
         IdentityID updatedID = identity.type() == type && identity.identityID().equals(oldID) ?
            newID : new IdentityID(identity.identityID().name, oldID.orgID);
         return IdentityModel.builder()
            .from(identity)
            .identityID(updatedID)
            .build();
      }).collect(Collectors.toList());
   }

   private SecurityTreeNode createSecurityTreeNode(IdentityID userName) {
      return SecurityTreeNode.builder()
         .identityID(userName)
         .label(userName.name)
         .type(Identity.USER)
         .children(Collections.emptyList())
         .root(false)
         .build();
   }

   /**
    * Creates the node of a user in an organization, or <tt>null</tt> if the user doesn't exist
    * or the principal may not see it.
    */
   private SecurityTreeNode createOrgUserNode(AuthenticationProvider provider, IdentityID userName,
                                              String currOrgName, Principal principal)
   {
      User user = provider.getUser(userName);

      if(user == null) {
         return null;
      }

      if(!OrganizationManager.getInstance().isSiteAdmin(principal)) {
         IdentityID userID = user.getIdentityID();

         if(OrganizationManager.getInstance().isSiteAdmin(provider, userID) ||
            !getSecurityProvider().checkPermission(principal, ResourceType.SECURITY_USER,
                                                   userID.convertToKey(), ResourceAction.ADMIN))
         {
            return null;
         }
      }

      return SecurityTreeNode.builder()
         .children(Collections.emptyList())
         .label(user.getName())
         .organization(currOrgName)
         .identityID(user.getIdentityID())
         .type(user.getType())
         .root(false)
         .build();
   }

   public SecurityTreeNode createOrgSecurityTreeNode(IdentityID orgID, String currOrgName,
                                                      AuthenticationProvider provider,
                                                      Principal principal, boolean topOnly,
                                                      boolean isPermissions,
                                                      boolean hideOrgAdminRole)
   {

      //readOnly as false if returning permissions
      boolean readOnly = !isPermissions && !getSecurityProvider().checkPermission(
         principal, ResourceType.SECURITY_ORGANIZATION, orgID.convertToKey(), ResourceAction.ADMIN) &&
         !OrganizationManager.getInstance().isOrgAdmin(principal) && !hasOrgAdminPermission(orgID.orgID, principal);


      if(topOnly) {
         return SecurityTreeNode.builder()
            .label(orgID.name)
            .identityID(orgID)
            .type(Identity.ORGANIZATION)
            .children(Collections.emptyList())
            .root(false)
            .readOnly(readOnly)
            .build();
      }
      else {
         return SecurityTreeNode.builder()
            .label(orgID.name)
            .identityID(orgID)
            .type(Identity.ORGANIZATION)
            .children(getOrgNodeChildren(orgID.orgID, currOrgName, isPermissions, provider, principal, hideOrgAdminRole))
            .root(false)
            .readOnly(readOnly)
            .build();
      }
   }

   private Iterable<? extends SecurityTreeNode> getOrgNodeChildren(String orgID, String currOrgName,
                                                                   boolean isPermissions,
                                                                   AuthenticationProvider provider,
                                                                   Principal principal,
                                                                   boolean hideOrgAdminRole)
   {
      List<SecurityTreeNode> orgMembersList = new ArrayList<SecurityTreeNode>();
      List<SecurityTreeNode> orgUsersList = new ArrayList<SecurityTreeNode>();
      List<SecurityTreeNode> orgGroupsList = new ArrayList<SecurityTreeNode>();
      List<SecurityTreeNode> orgRolesList = new ArrayList<SecurityTreeNode>();

      IdentityID[] users = Arrays.stream(provider.getUsers()).filter(id -> orgID.equals(id.orgID)).sorted().toArray(IdentityID[]::new);
      IdentityID[] groups = Arrays.stream(provider.getGroups()).filter(id -> orgID.equals(id.orgID)).sorted().toArray(IdentityID[]::new);
      IdentityID[] roles = Arrays.stream(provider.getRoles()).filter(id -> id.orgID == null || orgID.equals(id.orgID)).sorted().toArray(IdentityID[]::new);

      for(IdentityID userName : users) {
         SecurityTreeNode node = AuthenticationChain.lookupListedUser(
            provider, userName,
            () -> createOrgUserNode(provider, userName, currOrgName, principal));

         if(node != null) {
            orgUsersList.add(node);
         }
      }

      Set<IdentityID> childGroups = Arrays.stream(groups)
         .map(provider::getGroup)
         .filter(Objects::nonNull)
         .filter(g -> g.getOrganizationID().equals(orgID))
         .filter(g -> g.getGroups().length > 0)
         .map(Group::getIdentityID)
         .collect(Collectors.toSet());

      final Map<String, List<Identity>> groupMemberMap = provider.createGroupMemberMap(orgID);

      orgGroupsList = Arrays.stream(groups)
         .filter(g -> orgID.equals(provider.getGroup(g).getOrganizationID()))
         .filter(group -> !childGroups.contains(group))
         .filter(group -> !"".equals(group.name))
         .sorted()
         .map(groupID -> getGroup(provider, groupMemberMap, groupID, principal))
         .filter(Optional::isPresent)
         .map(Optional::get)
         .collect(Collectors.toList());

      boolean orgAdminOnly = OrganizationManager.getInstance().isOrgAdmin(principal) && !OrganizationManager.getInstance().isSiteAdmin(principal);
      boolean allRolesReadOnly = !OrganizationManager.getInstance().isOrgAdmin(principal) && !OrganizationManager.getInstance().isSiteAdmin(principal) &&
         !getSecurityProvider().checkPermission(principal, ResourceType.SECURITY_ROLE,
                   new IdentityID("Organization Roles", OrganizationManager.getInstance().getCurrentOrgID()).convertToKey(), ResourceAction.ADMIN) &&
         !getSecurityProvider().checkPermission(principal, ResourceType.SECURITY_ROLE,
            Organization.getRootOrgRoleName(principal), ResourceAction.ADMIN) &&
         !getSecurityProvider().checkPermission(principal, ResourceType.SECURITY_ROLE,
            Organization.getRootRoleName(principal), ResourceAction.ADMIN);

      final List<IdentityID> topLevenRoles = Arrays.stream(roles)
         .sorted()
         .filter(r -> {
            Role role = provider.getRole(r);

               if(role == null) {
               return false;
            }

            return role.getRoles() == null || role.getRoles().length == 0;
         })
         .collect(Collectors.toList());

      Map<IdentityID, List<IdentityID>> rolesParentMap = getRolesParentMap(roles, provider);
      getOrgRoleList(orgRolesList, topLevenRoles, rolesParentMap, provider, orgID, orgAdminOnly,
         allRolesReadOnly, hideOrgAdminRole, principal);
      String name = "Users";
      String label = Catalog.getCatalog(principal).getString(name);

      //readOnly as false if returning permissions
      boolean readOnly = !isPermissions && !getSecurityProvider().checkPermission(
         principal, ResourceType.SECURITY_USER, new IdentityID(name, orgID).convertToKey(), ResourceAction.ADMIN) &&
         !OrganizationManager.getInstance().isOrgAdmin(principal) && !hasOrgAdminPermission(orgID, principal);

      SecurityTreeNode userRoot = SecurityTreeNode.builder()
         .label(label)
         .identityID(new IdentityID(name, orgID))
         .type(Identity.USER)
         .children(orgUsersList)
         .root(true)
         .organization(currOrgName)
         .readOnly(readOnly)
         .build();

      orgMembersList.add(userRoot);

      String groupName = "Groups";
      readOnly = !isPermissions && !getSecurityProvider().checkPermission(
         principal, ResourceType.SECURITY_GROUP, new IdentityID(groupName, orgID).convertToKey(), ResourceAction.ADMIN) &&
         !OrganizationManager.getInstance().isOrgAdmin(principal) && !hasOrgAdminPermission(orgID, principal);


      SecurityTreeNode groupRoot = SecurityTreeNode.builder()
         .label(Catalog.getCatalog(principal).getString("Groups"))
         .identityID(new IdentityID(groupName, orgID))
         .type(Identity.GROUP)
         .children(orgGroupsList)
         .root(true)
         .organization(currOrgName)
         .readOnly(readOnly)
         .build();

      orgMembersList.add(groupRoot);

      String orgRoleName = "Organization Roles";
      readOnly = !isPermissions && !getSecurityProvider().checkPermission(
         principal, ResourceType.SECURITY_ROLE, new IdentityID(orgRoleName, orgID).convertToKey(), ResourceAction.ADMIN) &&
         !OrganizationManager.getInstance().isOrgAdmin(principal) && !hasOrgAdminPermission(orgID, principal);

      SecurityTreeNode roleRoot = SecurityTreeNode.builder()
         .label(Catalog.getCatalog(principal).getString("Organization Roles"))
         .identityID(new IdentityID(orgRoleName, orgID))
         .type(Identity.ROLE)
         .children(orgRolesList)
         .root(true)
         .readOnly(readOnly)
         .organization(currOrgName)
         .build();

      orgMembersList.add(roleRoot);


      return orgMembersList;
   }

   private void getOrgRoleList(List<SecurityTreeNode> orgRolesList, List<IdentityID> roles,
                               Map<IdentityID, List<IdentityID>> rolesParentMap,
                               AuthenticationProvider provider, String orgID,
                               boolean orgAdminOnly, boolean allRolesReadOnly,
                               boolean hideOrgAdminRole, Principal principal)
   {
      if(roles == null) {
         return;
      }

      AuthenticationProvider currentProvider = provider;

      if(provider instanceof AuthenticationChain) {
         for(AuthenticationProvider p : ((AuthenticationChain) provider).getProviders()) {
            IdentityID id = IdentityID.getIdentityIDFromKey(principal.getName());

            if(p.getUser(id) != null) {
               currentProvider = p;
               break;
            }
         }
      }

      for(int i = 0; i < roles.size(); i++) {
         Role role = provider.getRole(roles.get(i));
         boolean hasPermission = false;
         boolean permissionExists = getSecurityProvider().checkPermission(principal,
            ResourceType.SECURITY_ROLE, role.getIdentityID().convertToKey(), ResourceAction.ASSIGN);

         if(orgAdminOnly && provider.isOrgAdministratorRole(role.getIdentityID())) {
            if(!currentProvider.isOrgAdministratorRole(role.getIdentityID())) {
               continue;
            }

            hasPermission = true;
         }
         else if(role.getOrganizationID() != null && role.getOrganizationID().equals(orgID)) {
            hasPermission = !allRolesReadOnly || permissionExists;
         }

         boolean isSiteAdmin = OrganizationManager.getInstance().isSiteAdmin(principal);
         boolean isOrgAdmin = OrganizationManager.getInstance().isOrgAdmin(principal);

         boolean assignedPermission = !orgAdminOnly && !isSiteAdmin && permissionExists;
         boolean isOtherOrgRole = role.getOrganizationID() != null &&
            !role.getOrganizationID().equals(OrganizationManager.getInstance().getCurrentOrgID());
         boolean notSiteAdmin = (!isSiteAdmin && provider.isSystemAdministratorRole(role.getIdentityID()));
         boolean notOrgAdmin = (!isOrgAdmin || hideOrgAdminRole) && !isSiteAdmin &&
            provider.isOrgAdministratorRole(role.getIdentityID());

         if(isOtherOrgRole || notSiteAdmin || notOrgAdmin || (!hasPermission && !assignedPermission)) {
            continue;
         }

         List<SecurityTreeNode> children = new ArrayList<>();
         getOrgRoleList(children, rolesParentMap.get(roles.get(i)), rolesParentMap, provider,
            orgID, orgAdminOnly, allRolesReadOnly, hideOrgAdminRole, principal);

         SecurityTreeNode node = SecurityTreeNode.builder()
            .children(children)
            .label(role.getName())
            .identityID(role.getIdentityID())
            .type(role.getType())
            .root(false)
            .readOnly(allRolesReadOnly && !assignedPermission)
            .build();
         orgRolesList.add(node);
      }
   }

   void editRole(EditRolePaneModel model, String providerName,
                 Principal principal) throws Exception
   {
      String rootName = "Roles";
      String rootOrgName = "Organization Roles";
      IdentityID oldID = new IdentityID(model.oldName(), model.organization());
      IdentityID rootID = new IdentityID(rootName, model.organization());
      IdentityID rootOrgID = new IdentityID(rootOrgName, model.organization());

      if(model.name().equals(rootName)) {
         if(getSecurityProvider().checkPermission(
            principal, ResourceType.SECURITY_ROLE, rootID.convertToKey(), ResourceAction.ADMIN) ||
            getSecurityProvider().checkPermission(
               principal, ResourceType.SECURITY_ROLE, new IdentityID(model.name(), model.organization()).convertToKey(), ResourceAction.ADMIN))
         {
            identityService.setIdentityPermissions(
               new IdentityID(model.name(), model.organization()), new IdentityID(model.name(), model.organization()),
               ResourceType.SECURITY_ROLE, principal, model.permittedIdentities(),
               model.organization());
         }

         return;
      }
      else if(model.name().equals(rootOrgName)) {
         if(getSecurityProvider().checkPermission(
            principal, ResourceType.SECURITY_ROLE, rootOrgID.convertToKey(), ResourceAction.ADMIN) ||
            getSecurityProvider().checkPermission(
               principal, ResourceType.SECURITY_ROLE, new IdentityID(model.name(), model.organization()).convertToKey(), ResourceAction.ADMIN))
         {
            identityService.setIdentityPermissions(
               rootOrgID, rootOrgID, ResourceType.SECURITY_ROLE, principal, model.permittedIdentities(),
               model.organization());
         }

         return;
      }

      final AuthenticationProvider provider =
         authenticationProviderService.getProviderByName(providerName);
      final Role oldRole = provider.getRole(oldID);

      // Bug #71826, for edge case, only reproduce when the server responds very slowly + renaming identity +
      // quickly click "Apply" button more than once("Apply" button not quickly change to disabled
      // becauseof the slow server response)
      if(oldRole == null) {
         return;
      }

      final IdentityModification roleChange =
         systemAdminService.getRoleModification(oldRole, model, principal);

      if(!systemAdminService.hasSysAdmin(Collections.singleton(roleChange))) {
         throw new MessageException(Catalog.getCatalog().getString("em.security.noSystemAdmin"));
      }
      else if(SUtil.isMultiTenant() && !systemAdminService.hasOrgAdmin(Collections.singleton(roleChange))) {
         throw new MessageException(Catalog.getCatalog().getString("em.security.noOrgAdmin"));
      }

      identityService.setIdentity(oldRole, model, provider, principal);
      themeService.updateIdentityTheme(model.oldName(), model.name(), model.organization(),
                                       model.theme(), CustomTheme::getRoles, principal);
      final IdentityID newID = new IdentityID(model.name(), model.organization());

      // Bug #80956, the rename is already saved, so a failed move of the role's own permission
      // must not skip the migration; the failure is reported after it
      RuntimeException permissionFailure = null;

      try {
         identityService.moveIdentityPermission(ResourceType.SECURITY_ROLE, oldID, newID);
      }
      catch(RuntimeException e) {
         permissionFailure = e;
      }

      try {
         migrateRoleRename(oldID, newID);
      }
      catch(Exception e) {
         if(permissionFailure == null) {
            throw e;
         }

         permissionFailure.addSuppressed(e);
      }

      if(permissionFailure != null) {
         throw permissionFailure;
      }
   }

   private List<IdentityID> getDefaultRoles(AuthenticationProvider provider, String org) {
      return Arrays.stream(provider.getRoles())
         .filter(role -> (org != null && org.equals(provider.getRole(role).getOrganizationID())) ||
                                   provider.getRole(role).getOrganizationID() == null)
         .filter(role -> provider.getRole(role).isDefaultRole())
         .collect(Collectors.toList());
   }

   private boolean hasOrgAdminPermission(String organizationID, Principal principal) {
      IdentityID pId = IdentityID.getIdentityIDFromKey(principal.getName());
      IdentityID orgID = new IdentityID(getSecurityProvider().getOrgNameFromID(organizationID), organizationID);
      Permission orgPermissions = getSecurityProvider().getPermission(ResourceType.SECURITY_ORGANIZATION, orgID);
      Set<IdentityID> userGrants = orgPermissions == null ? Collections.emptySet() :
                  orgPermissions.getOrgScopedUserGrants(ResourceAction.ADMIN, organizationID);
      return organizationID != null && orgPermissions != null &&
         userGrants != null && userGrants.contains(pId);
   }

   private void checkOrgEditedHasSysAdmin(Organization oldOrg, EditOrganizationPaneModel model, Principal principal) {
      List<IdentityID> newUsersList = model.members().stream()
         .filter(i -> i.type() == Identity.USER)
         .map(IdentityModel::identityID)
         .toList();
      boolean removedUserAdmin = Arrays.stream(getSecurityProvider().getOrganizationMembers(oldOrg.getId()))
         .map(n -> new IdentityID(n, oldOrg.getId()))
         .filter(n -> getSecurityProvider().getUser(n) != null)
         // hidden members aren't sent by the client and are kept on save, so aren't removed
         .filter(u -> !identityService.isOrgMemberHiddenFrom(u, principal))
         .filter(u -> !newUsersList.contains(u))
         .anyMatch(userID -> OrganizationManager.getInstance().isSiteAdmin(userID));

      List<IdentityID> newGroupList = model.members().stream()
         .filter(i -> i.type() == Identity.GROUP)
         .map(IdentityModel::identityID)
         .toList();
      List<IdentityID> removedGroups = Arrays.stream(getSecurityProvider().getOrganizationMembers(oldOrg.getId()))
         .map(i -> new IdentityID(i, oldOrg.getId()))
         .filter(i -> getSecurityProvider().getGroup(i) != null)
         .filter(g -> !newGroupList.contains(g))
         .toList();

      boolean deletedGroupHasSysAdminChild = checkGroupChildrenSysAdmin(removedGroups);

      if(removedUserAdmin || deletedGroupHasSysAdminChild)
      {
         throw new MessageException(Catalog.getCatalog().getString("em.security.orgAdmin.identityPermissionDenied"));
      }
   }

   private void checkGroupEditedHasSysAdmin(Group oldGroup, EditGroupPaneModel model, Principal principal)
   {
      List<IdentityID> newUsersList = model.members().stream()
         .filter(i -> i.type() == Identity.USER)
         .map(IdentityModel::identityID)
         .toList();
      boolean removedUserAdmin = Arrays.stream(getSecurityProvider().getGroupMembers(oldGroup.getIdentityID()))
         .filter(i -> i.getType() == Identity.USER)
         .filter(u -> !newUsersList.contains(u))
         .anyMatch(u -> {
            IdentityID userID = u.getIdentityID();
            return OrganizationManager.getInstance().isSiteAdmin(userID);
         });

      List<IdentityID> newGroupList = model.members().stream()
         .filter(i -> i.type() == Identity.GROUP)
         .map(IdentityModel::identityID)
         .toList();
      List<IdentityID> removedGroups = Arrays.stream(getSecurityProvider().getGroupMembers(oldGroup.getIdentityID()))
         .filter(i -> i.getType() == Identity.GROUP)
         .map(Identity::getIdentityID)
         .filter(g -> !newGroupList.contains(g))
         .toList();

         boolean deletedGroupHasSysAdminChild = checkGroupChildrenSysAdmin(removedGroups);

         if(removedUserAdmin || deletedGroupHasSysAdminChild) {
            throw new MessageException(Catalog.getCatalog().getString("em.security.orgAdmin.identityPermissionDenied"));
         }
   }

   private boolean checkGroupChildrenSysAdmin(List<IdentityID> deletedGroups) {
      boolean sysAdminFound = false;

      for(IdentityID groupName : deletedGroups) {
         Group group = getSecurityProvider().getGroup(groupName);
         List<IdentityID> childUsers = Arrays.stream(group.getGroups())
            .map(u -> new IdentityID(u, group.getOrganizationID()))
            .filter(u -> getSecurityProvider().getUser(u) != null).toList();
         List<IdentityID> childGroups = Arrays.stream(group.getGroups())
            .map(u -> new IdentityID(u, group.getOrganizationID()))
            .filter(u -> getSecurityProvider().getUser(u) != null).toList();

         sysAdminFound = sysAdminFound || childUsers.stream().anyMatch(userID -> OrganizationManager.getInstance().isSiteAdmin(userID)) ||
            Arrays.stream(group.getRoles()).anyMatch(getSecurityProvider()::isSystemAdministratorRole) ||
            checkGroupChildrenSysAdmin(childGroups);

         if(sysAdminFound) {
            return true;
         }
      }
      return false;
   }

   /**
    * Updates the VPM hidden columns that reference a renamed role. The VPMs of the role's
    * organization are updated, or the VPMs of every organization for a global role. A VPM stores
    * bare role names, so in each organization the new name is only added if no other role visible
    * there has that name, and the old name is only removed if no role visible there still has it.
    * A failure in one organization does not stop the other organizations from being updated; the
    * first failure is rethrown after all of them were attempted.
    *
    * @param oldRoleID the old role ID, which also gives the organization to update. A global role
    *                  has a null organization or the global organization key.
    * @param newRoleID the new role ID.
    */
   public void migrateRoleRename(IdentityID oldRoleID, IdentityID newRoleID) throws Exception {
      // the key round trip maps the global organization key to the null organization of a global
      // role
      IdentityID oldID = IdentityID.getIdentityIDFromKey(oldRoleID.convertToKey());
      IdentityID newID = IdentityID.getIdentityIDFromKey(newRoleID.convertToKey());

      if(newID.equals(oldID)) {
         return;
      }

      String[] orgIDs = oldID.getOrgID() != null ?
         new String[] { oldID.getOrgID() } : getSecurityProvider().getOrganizationIDs();
      Exception failure = null;

      for(String orgID : orgIDs) {
         try {
            boolean addNew = !isOtherRoleVisible(newID.getName(), orgID, oldID, newID);
            boolean removeOld = !isOtherRoleVisible(oldID.getName(), orgID, oldID, newID);

            // the data source registry resolves the current org, which is not the role's org when
            // a site admin edits a role of another org or a global role
            OrganizationManager.runInOrgScope(orgID, () -> {
               renameVPMRole(orgID, oldID.getName(), newID.getName(), addNew, removeOld);
               return null;
            });
         }
         catch(Exception ex) {
            LOG.warn("Failed to update the VPMs of organization {} for the role renamed from {} " +
                     "to {}", orgID, oldID.getName(), newID.getName(), ex);

            if(failure == null) {
               failure = ex;
            }
            else {
               failure.addSuppressed(ex);
            }
         }
      }

      if(failure != null) {
         throw failure;
      }
   }

   /**
    * Checks if a role other than the renamed role has the specified name in an organization.
    */
   private boolean isOtherRoleVisible(String name, String orgID, IdentityID oldID,
                                      IdentityID newID)
   {
      SecurityProvider provider = getSecurityProvider();

      return Stream.of(new IdentityID(name, orgID), new IdentityID(name, null))
         .filter(id -> !id.equals(oldID) && !id.equals(newID))
         .anyMatch(id -> provider.getRole(id) != null);
   }

   private void renameVPMRole(String orgID, String oldName, String newName, boolean addNew,
                              boolean removeOld) throws RemoteException
   {
      String[] dataSources = xRepository.getDataSourceFullNames(new IdentityID(orgID, orgID));
      boolean skipped = false;

      for(String dataSource : dataSources) {
         XDataModel dataModel = xRepository.getDataModel(dataSource);

         if(dataModel == null) {
            continue;
         }

         String[] vpms = dataModel.getVirtualPrivateModelNames();

         for(String vpm : vpms) {
            VirtualPrivateModel vm = dataModel.getVirtualPrivateModel(vpm);
            HiddenColumns hiddenColumns = vm == null ? null : vm.getHiddenColumns();
            List<String> roles = hiddenColumns == null ?
               List.of() : Collections.list(hiddenColumns.getRoles());

            if(!roles.contains(oldName)) {
               continue;
            }

            boolean changed = false;

            if(removeOld) {
               hiddenColumns.removeRole(oldName);
               changed = true;
            }

            if(addNew) {
               if(!roles.contains(newName)) {
                  hiddenColumns.addRole(newName);
                  changed = true;
               }
            }
            else if(!roles.contains(newName)) {
               skipped = true;
            }

            if(changed) {
               dataModel.addVirtualPrivateModel(vm, true);
            }
         }
      }

      if(skipped) {
         LOG.warn(
            "The hidden columns of the VPMs in organization {} were not granted to the renamed " +
            "role {}, because another role in the organization is named {}", orgID, newName,
            newName);
      }
   }

   /**
    * Updates the stored data that references a renamed user: the user's private assets, schedule
    * tasks, materialized views, dependencies, recycle bin entries, favorites and data cycle
    * notifications. The data of a same-named group is left untouched.
    *
    * @param oldID the old user ID, which also gives the organization to update.
    * @param newID the new user ID.
    */
   public void migrateUserRename(IdentityID oldID, IdentityID newID) throws Exception {
      if(newID.equals(oldID)) {
         return;
      }

      IndexedStorage storage = indexedStorage;
      MVManager mvManager = this.mvManager;
      DataCycleManager cycleManager = this.dataCycleManager;

      // the storage, MV and data cycle migrations resolve the current org, which is not the
      // user's org when a site admin edits a user of another org
      try {
         OrganizationManager.runInOrgScope(oldID.getOrgID(), () -> {
            if(oldID != null && newID != null) {
               // Move em favorites to the renamed user
               favoritesService.moveFavorites(oldID.convertToKey(), newID.convertToKey());
            }

            storage.migrateStorageData(oldID, newID, Identity.USER);
            mvManager.migrateUserAssetsMV(oldID, newID);
            mvManager.updateMVUser(oldID, newID);
            // the user is already renamed, so a data cycle store failure must not skip the
            // remaining migration steps
            try {
               cycleManager.updateCycleInfoNotify(oldID.getName(), newID.getName(), true);
            }
            catch(Exception e) {
               LOG.error("Failed to update data cycle notification for renamed user {}", oldID, e);
            }

            this.dependencyStorageService.migrateStorageData(oldID, newID);
            recycleBin.renameUser(oldID, newID);
            return null;
         });
      }
      finally {
         removeRefusedDashboardViewsheets(oldID, newID);
      }
   }

   /**
    * Removes the viewsheets of the dashboard creates of the old name that were refused while
    * the user was renamed, once the user's assets are moved, so that the removal doesn't race the
    * move (Bug #78101, see DashboardManager.addRefusedViewsheet()). A create refused after this
    * removes its viewsheet itself.
    */
   private void removeRefusedDashboardViewsheets(IdentityID oldID, IdentityID newID) {
      try {
         // the injected manager, or the Spring bean if the setter wasn't applied: a stale Spring
         // AOT bean definition of this class (another jar's copy comes first on the classpath)
         // skips it, and the refused creates' viewsheets were then left under the new name
         DashboardManager manager = dashboardManager != null ?
            dashboardManager.getIfAvailable() : DashboardManager.getManager();

         if(manager == null) {
            LOG.warn("No dashboard manager, the viewsheets of the dashboards refused while " +
                        "renaming user {} are not removed", oldID);
            return;
         }

         // the dashboard lock and the record of the user's org, as the rename and the create use
         OrganizationManager.runInOrgScope(oldID.getOrgID(), () -> {
            List<String> refused = new ArrayList<>();
            manager.runLocked(() -> refused.addAll(manager.takeRefusedViewsheets(oldID)));

            for(String identifier : refused) {
               manager.removeRefusedViewsheet(AssetEntry.createAssetEntry(identifier), newID,
                                              ThreadContext.getContextPrincipal());
            }

            return null;
         });
      }
      catch(Exception ex) {
         LOG.warn("Failed to remove the viewsheets of the dashboards refused while renaming " +
                     "user {}", oldID, ex);
      }
   }

   private SecurityProvider getSecurityProvider() {
      return securityEngine.getSecurityProvider();
   }

   private List<IdentityModel> getOrganizationMembers(List<IdentityModel> members,
                                                      Principal principal)
   {
      if(members == null || members.isEmpty() ||
         OrganizationManager.getInstance().isSiteAdmin(principal))
      {
         return members;
      }

      ExecutorService executor =
         Executors.newFixedThreadPool(DependencyTool.getThreadNumber(members.size()), r -> {
            Thread t = new Thread(r, "UserTreeServiceFilter");
            t.setDaemon(true);
            return t;
         });

      // the permission check resolves the current organization from the thread context, so the
      // worker threads must run with the request's principal to agree with the save path
      Principal contextPrincipal = ThreadContext.getContextPrincipal();

      List<CompletableFuture<IdentityModel>> futures = members.stream()
         .map(identityModel -> CompletableFuture.supplyAsync(() -> {
            Principal oldPrincipal = ThreadContext.getContextPrincipal();
            ThreadContext.setContextPrincipal(contextPrincipal);

            try {
               if(identityModel.type() != Identity.USER ||
                  !identityService.isOrgMemberHiddenFrom(identityModel.identityID(), principal))
               {
                  return identityModel;
               }

               return null;
            }
            finally {
               ThreadContext.setContextPrincipal(oldPrincipal);
            }
         }, executor))
         .toList();

      List<IdentityModel> orgMembers = futures.stream()
         .map(CompletableFuture::join)
         .filter(Objects::nonNull)
         .collect(Collectors.toList());

      executor.shutdown();

      return orgMembers;
   }

   private List<PropertyModel> sortProperties(List<PropertyModel> properties) {
      if(properties == null || properties.isEmpty()) {
         return properties;
      }

      properties.sort(new Comparator<PropertyModel>() {
         @Override
         public int compare(PropertyModel o1, PropertyModel o2) {
            boolean foundO1 = propertyNames.contains(o1.name());
            boolean foundO2 = propertyNames.contains(o2.name());

            if(foundO1 && !foundO2) {
               return -1;
            }
            else if(!foundO1 && foundO2) {
               return 1;
            }

            return o1.name().compareTo(o2.name());
         }
      });

      return properties;
   }

   @SubscribeMapping("/create-org-status-changed")
   public void subscribeToTopic() {
   }

   public void fireCreateOrganizationEvent(int status, String fromOrgID, String toOrgID, Principal principal) {
      if(fromOrgID == null) {
         return;
      }

      EditOrganizationEvent event = new EditOrganizationEvent(status, fromOrgID, toOrgID);
      String destination = SUtil.getUserDestination(principal);
      editOrganizationListener.statusChanged(destination, event);
   }

   private final AuthenticationProviderService authenticationProviderService;
   private final SystemAdminService systemAdminService;
   private final IdentityService identityService;
   private final LocalizationSettingsService localizationSettingsService;
   private final SecurityEngine securityEngine;
   private final IdentityThemeService themeService;
   private final SimpMessagingTemplate messagingTemplate;
   private final EditOrganizationListener editOrganizationListener;
   private final FavoritesService favoritesService;
   private final DataCycleManager dataCycleManager;
   private final LicenseManager licenseManager;
   private final MVManager mvManager;
   private final IndexedStorage indexedStorage;
   private final CustomThemesManager customThemesManager;
   private final DashboardRegistryManager dashboardRegistryManager;
   private final XRepository xRepository;
   private final DependencyStorageService dependencyStorageService;
   private final RecycleBin recycleBin;
   private final Set<String> propertyNames = Set.of("max.row.count", "max.col.count", "max.cell.size", "max.user.count");
   private ObjectProvider<DashboardManager> dashboardManager;
   private static final Logger LOG = LoggerFactory.getLogger(UserTreeService.class);
}
