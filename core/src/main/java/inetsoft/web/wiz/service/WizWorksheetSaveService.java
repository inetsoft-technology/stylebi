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

package inetsoft.web.wiz.service;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.Organization;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityException;
import inetsoft.uql.XPrincipal;
import inetsoft.uql.asset.AssetContent;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.Worksheet;
import inetsoft.uql.viewsheet.internal.WizUtil;
import inetsoft.util.Catalog;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.web.wiz.model.WizWorksheetSaveResult;
import inetsoft.web.wiz.request.WizWorksheetSaveRequest;
import org.springframework.stereotype.Service;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Saves a copy of a whole worksheet into the global worksheet tree under a name and folder the
 * caller chooses (POST /api/wiz/ws/save). Unlike the copy {@code /visualization/save} makes, this
 * one is an ordinary worksheet: it lives outside the managed wiz roots, so it is never deleted
 * along with a chart or a chat session.
 */
@Service
public class WizWorksheetSaveService {
   public WizWorksheetSaveService(ViewsheetService viewsheetService,
                                  AssetRepository assetRepository,
                                  SecurityEngine securityEngine)
   {
      this.viewsheetService = viewsheetService;
      this.assetRepository = assetRepository;
      this.securityEngine = securityEngine;
   }

   public WizWorksheetSaveResult saveWorksheet(WizWorksheetSaveRequest request, Principal principal)
      throws Exception
   {
      if(request == null || Tool.isEmptyString(request.worksheetIdentifier())) {
         throw new IllegalArgumentException("worksheetIdentifier is required");
      }

      String requestedName = request.name() == null ? null :
         SUtil.removeControlChars(request.name().trim());

      if(Tool.isEmptyString(requestedName)) {
         throw new IllegalArgumentException("name is required");
      }

      checkSegment(requestedName, "name");
      List<String> folders = parseFolderPath(request.folderPath());
      String folderPath = String.join("/", folders);

      if(isReservedFolder(folders)) {
         throw new IllegalArgumentException(
            "folderPath '" + folderPath + "' is a folder Wiz manages itself; choose another folder");
      }

      // The Visual Composer "Data Worksheet" action every Composer worksheet save requires.
      if(!securityEngine.checkPermission(principal, ResourceType.WORKSHEET, "*",
                                         ResourceAction.ACCESS))
      {
         throw new SecurityException(Catalog.getCatalog().getString(
            "composer.authorization.permissionDenied"));
      }

      AssetEntry sourceEntry = AssetEntry.createAssetEntry(request.worksheetIdentifier());

      if(sourceEntry == null || !sourceEntry.isWorksheet()) {
         throw new IllegalArgumentException(
            "worksheetIdentifier is not a worksheet identifier: " + request.worksheetIdentifier());
      }

      String orgId = orgOf(principal);

      // The organization comes from the caller-supplied identifier, and the READ check below does
      // not compare it with the caller's. A source of another organization is answered exactly
      // like an unknown one (404), so a forged identifier learns nothing about that organization.
      if(!isSourceOrgAllowed(sourceEntry, orgId, principal)) {
         throw new SourceNotFoundException(
            "No worksheet with identifier: " + request.worksheetIdentifier());
      }

      // Permission before existence, so a caller without READ learns nothing about the source.
      checkPermission(principal, sourceEntry, ResourceAction.READ);

      if(!assetRepository.containsEntry(sourceEntry)) {
         throw new SourceNotFoundException(
            "No worksheet with identifier: " + request.worksheetIdentifier());
      }

      Worksheet source = (Worksheet) assetRepository.getSheet(
         sourceEntry, principal, false, AssetContent.ALL);

      if(source == null) {
         throw new SourceNotFoundException(
            "No worksheet with identifier: " + request.worksheetIdentifier());
      }

      String name = requestedName;
      AssetEntry target = worksheetEntry(folderPath, name, orgId);

      for(int i = 1; assetRepository.containsEntry(target); i++) {
         if(i > MAX_NAME_SUFFIX) {
            throw new IllegalArgumentException(
               "Too many worksheets named '" + requestedName + "' in '" + folderPath + "'");
         }

         name = requestedName + i;
         target = worksheetEntry(folderPath, name, orgId);
      }

      // WRITE on the nearest stored ancestor, checked before any missing folder is created.
      AssetEntry writeTarget = target.getParent();

      while(writeTarget != null && !writeTarget.isRoot() &&
            !assetRepository.containsEntry(writeTarget))
      {
         writeTarget = writeTarget.getParent();
      }

      if(writeTarget != null) {
         checkPermission(principal, writeTarget, ResourceAction.WRITE);
      }

      boolean folderCreated = false;
      StringBuilder path = new StringBuilder();

      for(String folder : folders) {
         if(path.length() > 0) {
            path.append('/');
         }

         path.append(folder);
         AssetEntry folderEntry = new AssetEntry(
            AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.FOLDER, path.toString(), null, orgId);

         if(!assetRepository.containsEntry(folderEntry)) {
            assetRepository.addFolder(folderEntry, principal);
            folderCreated = true;
         }
      }

      Worksheet copy = (Worksheet) source.clone();
      target.setAlias(name);
      viewsheetService.setWorksheet(copy, target, principal, true, true);

      return new WizWorksheetSaveResult(
         target.toIdentifier(), target.getPath(), name, folderPath, folderCreated,
         name.equals(requestedName) ? null : requestedName);
   }

   private static AssetEntry worksheetEntry(String folderPath, String name, String orgId) {
      String path = folderPath.isEmpty() ? name : folderPath + "/" + name;
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, path,
                            null, orgId);
   }

   /** The caller's organization; the copy and its folders are always written there. */
   private static String orgOf(Principal principal) {
      IdentityID id = principal == null ? null :
         IdentityID.getIdentityIDFromKey(principal.getName());
      return id != null && !Tool.isEmptyString(id.orgID) ? id.orgID :
         OrganizationManager.getInstance().getCurrentOrgID();
   }

   /**
    * A source is copied only from the caller's own organization, or from the host organization's
    * global tree when that tree is shared with every organization (exposeDefaultOrgToAll). An
    * identifier without an organization resolves in the caller's.
    */
   private static boolean isSourceOrgAllowed(AssetEntry source, String callerOrg,
                                             Principal principal)
   {
      String sourceOrg = source.getOrgID();

      if(Tool.isEmptyString(sourceOrg) || sourceOrg.equalsIgnoreCase(callerOrg)) {
         return true;
      }

      return source.getScope() == AssetRepository.GLOBAL_SCOPE &&
         sourceOrg.equalsIgnoreCase(Organization.getDefaultOrganizationID()) &&
         principal instanceof XPrincipal && SUtil.isDefaultVSGloballyVisible(principal);
   }

   private static List<String> parseFolderPath(String folderPath) {
      List<String> folders = new ArrayList<>();

      if(folderPath == null) {
         return folders;
      }

      for(String segment : folderPath.split("/")) {
         String folder = SUtil.removeControlChars(segment.trim());

         if(!folder.isEmpty()) {
            checkSegment(folder, "folderPath");
            folders.add(folder);
         }
      }

      return folders;
   }

   private static void checkSegment(String segment, String field) {
      if(".".equals(segment) || "..".equals(segment) ||
         BANNED_CHARACTERS.matcher(segment).find())
      {
         throw new IllegalArgumentException(
            field + " '" + segment + "' is not a valid name: it may not be . or .. or contain " +
            "\\ / \" < % ^ ~");
      }
   }

   /**
    * The roots Wiz owns: the chat session areas, the per-chart copy roots (deleted together with
    * their chart) and the board-only "Wiz Sessions" folder.
    */
   private static boolean isReservedFolder(List<String> folders) {
      if(folders.isEmpty()) {
         return false;
      }

      String first = folders.get(0);
      return WizUtil.isSessionAreaPath(String.join("/", folders), false) ||
         first.startsWith(WORKSHEET_COMPONENTS_PREFIX) ||
         first.startsWith(VISUALIZATION_COMPONENTS_PREFIX) ||
         WizUtil.SESSION_SAVED_SUBFOLDER.equals(first);
   }

   private void checkPermission(Principal principal, AssetEntry entry, ResourceAction action)
      throws Exception
   {
      // checkAssetPermission signals a denial via MessageException (an AssetPermissionException);
      // convert it so the controller answers 403, keeping the refusal as the cause.
      try {
         assetRepository.checkAssetPermission(principal, entry, action);
      }
      catch(MessageException e) {
         SecurityException denied = new SecurityException(e.getMessage());
         denied.initCause(e);
         throw denied;
      }
   }

   /** The source worksheet does not exist. */
   public static class SourceNotFoundException extends RuntimeException {
      public SourceNotFoundException(String message) {
         super(message);
      }
   }

   private static final Pattern BANNED_CHARACTERS = Pattern.compile("[\\\\/\"<%^~]");
   private static final String WORKSHEET_COMPONENTS_PREFIX = "worksheet-components-";
   private static final String VISUALIZATION_COMPONENTS_PREFIX = "visualization-components-";
   private static final int MAX_NAME_SUFFIX = 1000;
   private final ViewsheetService viewsheetService;
   private final AssetRepository assetRepository;
   private final SecurityEngine securityEngine;
}
