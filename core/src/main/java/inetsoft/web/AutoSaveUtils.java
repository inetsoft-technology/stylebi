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
package inetsoft.web;

import inetsoft.report.composition.RuntimeSheet;
import inetsoft.report.composition.WorksheetEngine;
import inetsoft.sree.RepositoryEntry;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.*;
import inetsoft.storage.BlobStorage;
import inetsoft.storage.BlobStorageManager;
import inetsoft.storage.BlobTransaction;
import inetsoft.uql.asset.*;
import inetsoft.uql.asset.internal.AssetUtil;
import inetsoft.util.*;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.util.migrate.MigrateViewsheetTask;
import inetsoft.util.migrate.MigrateWorksheetTask;
import inetsoft.web.admin.deploy.XAssetExportPermission;
import inetsoft.web.viewsheet.service.ComposerClientService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.*;
import org.xml.sax.InputSource;

import javax.xml.parsers.*;
import java.io.*;
import java.nio.file.NoSuchFileException;
import java.security.Principal;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Utility methods operating for recycle bin auto save files.
 *
 * @author InetSoft Technology Corp
 * @version 13.4
 */
public final class AutoSaveUtils {
   /**
    * The entry properties that make {@code AbstractAssetEngine.getSheet} read an auto save file
    * instead of the sheet, without the permission check of the sheet. Removed from an entry that
    * must be a saved sheet (Bug #77549, {@code BatchAction.removeAutoSaveProperties}).
    */
   public static final String OPEN_AUTO_SAVED = "openAutoSaved";
   public static final String AUTO_FILE_NAME = "autoFileName";
   public static final String IS_RECYCLE = "isRecycle";
   public static final List<String> AUTO_SAVE_PROPERTIES =
      List.of(OPEN_AUTO_SAVED, AUTO_FILE_NAME, IS_RECYCLE);

   // Create asset entry according to auto save file's file name
   // property file name will get right file to open
   // isCycle means get auto save file from recycle bin.
   public static AssetEntry createAssetEntry(String autoFile) {
      String[] paths = Tool.split(autoFile, '^');

      if(paths.length < 3) {
         return null;
      }

      String scope = paths[0];
      String type = paths[1];
      String ouser = paths[2];
      String name = paths[3];
      String ip = paths.length > 4 ? paths[4] : null;

      String typeStr = "VIEWSHEET".equals(type) ? "^128^" : "^2^";
      // the last field of an auto save file name is the ip address, not the organization id, so
      // the entry must be created for the current organization. otherwise, for any scope other
      // than the temporary scope, the ip address would be parsed as the organization id.
      AssetEntry entry = AssetEntry.createAssetEntryForCurrentOrg(
         scope + typeStr + ouser + "^" + name + "^" + ip);
      entry.setProperty(OPEN_AUTO_SAVED, "true");
      entry.setProperty(AUTO_FILE_NAME, autoFile);
      entry.setProperty(IS_RECYCLE, "true");

      return entry;
   }

   // If the entry carries the name of an existing auto save file, e.g. an entry created by
   // createAssetEntry() for the recycle bin, use that name as is. The name of an auto save file
   // contains the user and ip address of the session that created it, so it can not be recreated
   // from the entry and the current user.
   // Otherwise, create the file name from the entry and the current user.
   public static String getAutoSavedFile(AssetEntry entry, Principal user) {
      String fileName = entry.getProperty(AUTO_FILE_NAME);
      boolean isRecycle = "true".equals(entry.getProperty(IS_RECYCLE));

      if(fileName != null) {
         fileName = SUtil.addAutoSaveOrganization(fileName);
         return getAutoSavedByName(fileName, isRecycle);
      }

      return getAutoSavedFile(entry, user, false);
   }

   public static List<String> getUserAutoSaveFiles(Principal principal) {
      return getUserAutoSaveFiles(principal, Collections.emptySet());
   }

   /**
    * Gets the auto save files of the user that can be offered for restore.
    *
    * @param principal     the user.
    * @param ownRuntimeIds the runtime sheets that the requesting composer tab had open before it
    *                      was reloaded. The tab is the one asking, so those sheets are not
    *                      open in "another" window, even though their runtime sheets are still
    *                      beating until the server sees the old page go.
    */
   public static List<String> getUserAutoSaveFiles(Principal principal,
                                                   Collection<String> ownRuntimeIds)
   {
      return getUserAutoSaveFiles(principal, ownRuntimeIds, null);
   }

   /**
    * Gets the auto save files of the user that can be offered for restore.
    *
    * @param principal     the user.
    * @param ownRuntimeIds see {@link #getUserAutoSaveFiles(Principal, Collection)}.
    * @param httpSessionId the HTTP session id of the request, which is how the composer
    *                      clients of a user are registered. Without it no sheet can be
    *                      known to be open in another window.
    */
   public static List<String> getUserAutoSaveFiles(Principal principal,
                                                   Collection<String> ownRuntimeIds,
                                                   String httpSessionId)
   {
      List<String> autoSaveFiles = new ArrayList<>();
      String userName = getUserName(principal);
      List<String> list = getAutoSavedFiles(principal, false);
      String ipAddress = getIPAddress(principal);
      String ipString = Tool.replaceAll(ipAddress, ":", "_") + "~";
      Set<String> live = getLiveAutoSaveFiles(principal, ownRuntimeIds, httpSessionId);

      if(list != null) {
         for(String file : list) {
            String asset = getName(file);
            String[] attrs = Tool.split(asset, '^');

            if(attrs.length > 3) {
               String user = attrs[2];

               // the sheet is open in a live composer tab, its auto save file is not an orphan
               if(live.contains(asset)) {
                  continue;
               }

               if(!Tool.equals(AssetRepository.TEMPORARY_SCOPE + "", attrs[0])) {
                  continue;
               }

               if(Tool.equals(userName, user) && Tool.equals(ipString, attrs[4])) {
                  try {
                     if("WORKSHEET".equals(attrs[1])) {
                        IdentityID realUser = "_NULL_".equals(attrs[2]) ? null : new IdentityID(attrs[2], OrganizationManager.getInstance().getCurrentOrgID());
                        AssetEntry entry = new AssetEntry(
                           Integer.parseInt(attrs[0]), AssetEntry.Type.WORKSHEET, attrs[3], realUser);

                        if(!isUndoable(entry, principal)) {
                           continue;
                        }
                     }
                  }
                  catch(Exception ex) {
                     // ignore
                  }

                  autoSaveFiles.add(asset);
               }
            }
         }
      }

      return autoSaveFiles;
   }

   public static boolean isUndoable(AssetEntry entry, Principal user) {
      if(!entry.isWorksheet()) {
         return true;
      }

      AssetRepository assetRepository = AssetUtil.getAssetRepository(false);
      Worksheet sheet = null;

      try {
         sheet = (Worksheet)
            assetRepository.getSheet(entry, user, false, AssetContent.NO_DATA);

         if(sheet == null) {
            IndexedStorage storage =  assetRepository.getStorage(entry);
            XMLSerializable obj = ((AbstractIndexedStorage) storage).getAutoSavedSheet(entry, user);

            if(obj == null) {
               return false;
            }

            sheet = (Worksheet)obj;
         }
      }
      catch(Exception e) {
         // ignore
      }

      for(Assembly assembly : sheet.getAssemblies()) {
         if(!assembly.isUndoable()) {
            return false;
         }
      }

      return true;
   }

   /**
    * Gets the names of the auto save files that belong to an editable sheet of the user that is
    * open in another live composer tab. Such a file is not a leftover of a crash, so it must
    * neither be offered for restore nor recycled by a second composer tab of the same user.
    * <p>
    * The files are only reported when another composer tab is registered for the HTTP session of
    * the user. After a page reload or a crash no other tab is registered (the disconnect has been
    * seen), the runtime sheet of the lost tab is only waiting for its heartbeat timeout, and its
    * file must still be offered for restore.
    * <p>
    * A runtime sheet only counts as live while its tab is still sending heartbeats (see
    * {@link SheetBaseline#LIVE_WINDOW}), which drops the sheets left behind by a crashed tab. A
    * reloaded tab is different: its old sheets keep beating for a few seconds, so the tab says
    * which sheets are its own and those never hide their auto save file from its restore prompt.
    * <p>
    * When the files are recycled (the user declined the restore) the requesting tab has registered
    * itself, so a sheet that is still beating is kept even after a reload. That only leaves a
    * file for the next restore prompt; it never destroys one.
    */
   private static Set<String> getLiveAutoSaveFiles(Principal user, Collection<String> ownRuntimeIds,
                                                   String httpSessionId)
   {
      Set<String> names = new HashSet<>();

      try {
         // the composer clients are registered by HTTP session id, not by the XPrincipal
         // session id, which is a different identifier
         if(httpSessionId == null) {
            return names;
         }

         ComposerClientService composerClients = ConfigurationContext.getContext()
            .getSpringBean(ComposerClientService.class);

         if(composerClients.getFirstSimpSessionId(httpSessionId) == null) {
            return names;
         }

         names.addAll(liveAutoSaveNames(
            WorksheetEngine.getWorksheetService().getRuntimeSheets(user), ownRuntimeIds));
      }
      catch(Exception ex) {
         // no spring context or engine, treat every auto save file as a leftover
         LOG.debug("Failed to determine the auto save files of open sheets", ex);
      }

      return names;
   }

   /**
    * Gets the auto save file names of the editable runtime sheets that are still open in a live
    * composer tab: not a viewer or preview sheet, not timed out, with a recent heartbeat, and not
    * one of the sheets of the requesting tab itself.
    */
   static Set<String> liveAutoSaveNames(RuntimeSheet[] sheets, Collection<String> ownRuntimeIds) {
      Set<String> names = new HashSet<>();

      for(RuntimeSheet rs : sheets) {
         if(rs == null || rs.isRuntime() || rs.isPreview() || rs.isTimeout() ||
            !rs.isBeating(SheetBaseline.LIVE_WINDOW) || rs.getEntry() == null ||
            ownRuntimeIds != null && ownRuntimeIds.contains(rs.getID()))
         {
            continue;
         }

         names.add(getAutoSavedFile(rs.getEntry(), rs.getUser(), false));
      }

      return names;
   }

   public static void recycleUserAutoSave(Principal user) {
      recycleUserAutoSave(user, null);
   }

   public static void recycleUserAutoSave(Principal user, String httpSessionId) {
      String userName = getUserName(user);
      List<String> list = getAutoSavedFiles(user, false);
      String ipAddress = getIPAddress(user);
      String ipString = Tool.replaceAll(ipAddress, ":", "_") + "~";
      Set<String> live = getLiveAutoSaveFiles(user, Collections.emptySet(), httpSessionId);

      if(list != null) {
         for(String file : list) {
            String asset = getName(file);
            String[] attrs = Tool.split(asset, '^');

            if(attrs.length > 3) {
               String fileUser = attrs[2];

               // never recycle the auto save file of a sheet that is open in a live composer tab
               if(live.contains(asset)) {
                  continue;
               }

               if(!Tool.equals(AssetRepository.TEMPORARY_SCOPE + "", attrs[0])) {
                  continue;
               }

               if(Tool.equals(userName, fileUser) && Tool.equals(ipString, attrs[4])) {
                  String recycleFile = getAutoSavedByName(asset, true);
                  renameAutoSaveFile(file, recycleFile, user);
               }
            }
         }
      }
   }

   private static String getUserName(Principal user) {
      return user != null ? user.getName() :
         new IdentityID("_NULL_",Organization.getDefaultOrganizationID()).convertToKey();
   }

   public static List<String> getAutoSavedFiles(Principal principal, boolean recycle) {
      BlobStorage<Metadata> blobStorage = getStorage(principal);
      return blobStorage.paths().filter(path -> {
         boolean isRecyclePath = path.startsWith(RECYCLE_PREFIX);
         return (recycle && isRecyclePath) || (!recycle && !isRecyclePath);
      }).collect(Collectors.toList());
   }

   private static List<String> getAutoSavedFiles(Principal principal) {
      BlobStorage<Metadata> blobStorage = getStorage(principal);
      return blobStorage.paths().collect(Collectors.toList());
   }

   public static void renameAutoSaveFile(String source, String target, Principal principal) {
      try {
         BlobStorage<Metadata> blobStorage = getStorage(principal);
         blobStorage.rename(source, target);
      }
      catch(Exception e) {
         LOG.debug("Failed to write auto save file to recycle bin {}", source, e);
      }
   }

   // Delete auto save file not in recycle bin
   public static void deleteAutoSaveFile(AssetEntry entry, Principal user) {
      try {
         String file = getAutoSavedFile(entry, user, false);

         if(!exists(file, user)) {
            return;
         }

         deleteFileFromStorage(file, user);
      }
      catch(FileNotFoundException ignore){
      }
      catch(Exception e) {
         LOG.debug("Failed to delete auto save file {}", entry, e);
      }
   }

   public static void deleteAutoSaveFile(String id, Principal principal) {
      deleteAutoSaveFile(id, principal, true);
   }

   public static void deleteAutoSaveFile(String id, Principal principal, boolean recycle) {
      try {
         String file = getAutoSavedByName(id, recycle);

         if(!exists(file, principal)) {
            return;
         }

         deleteFileFromStorage(file, principal);
      }
      catch(Exception e) {
         LOG.debug("Failed to delete auto save file to recycle bin {}", id, e);
      }
   }

   /**
    * Deletes an auto-save file to the recycle bin on behalf of a user who asked for it and records
    * the delete in Modification History, the same record for every caller (EM Remove and the
    * admin plugin). Restore cleanups and housekeeping purges keep using
    * {@link #deleteAutoSaveFile(String, Principal)}, which records nothing.
    *
    * @param id        the auto-save file id.
    * @param principal the acting user.
    *
    * @return true if the file is gone after the delete.
    */
   public static boolean deleteAutoSaveFileWithAudit(String id, Principal principal) {
      deleteAutoSaveFile(id, principal);
      boolean deleted;

      try {
         deleted = !exists(getAutoSavedByName(id, true), principal);
      }
      catch(Exception e) {
         LOG.debug("Failed to verify the delete of auto save file {}", id, e);
         deleted = false;
      }

      // the scope of an auto save file is not necessarily the temporary scope, so match the type
      // field of the file name instead of the whole prefix
      int type = id.contains("^WORKSHEET^") ? RepositoryEntry.AUTO_SAVE_WS :
         RepositoryEntry.AUTO_SAVE_VS;
      String objectName =
         inetsoft.report.internal.Util.getObjectFullPath(type, id, principal, null);
      ActionRecord actionRecord = SUtil.getActionRecord(
         principal, ActionRecord.ACTION_NAME_DELETE, objectName, ActionRecord.OBJECT_TYPE_ASSET);

      if(!deleted) {
         actionRecord.setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
         actionRecord.setActionError("The auto save file was not deleted");
      }

      Audit.getInstance().auditAction(actionRecord, principal);
      return deleted;
   }

   /**
    * Bug #77947, checks that a principal may act on every named auto-save file, before any of them
    * is acted on. The owner is taken from the file name as stored
    * ({@link XAssetExportPermission#isStoredAutoSavePermitted}): the owner, a user with ADMIN
    * permission on the owner, or for a file without an owner or with an owner of another
    * organization a site or organization administrator.
    *
    * @param names     the names of the auto-save files, without the recycle bin prefix.
    * @param principal the principal.
    *
    * @throws MessageException if the principal may not act on one of the files.
    */
   public static void checkAutoSavePermission(Collection<String> names, Principal principal) {
      for(String name : names) {
         if(!XAssetExportPermission.isStoredAutoSavePermitted(name, principal)) {
            String[] fields = name == null ? new String[0] : Tool.split(name, '^');
            throw new MessageException(Catalog.getCatalog().getString(
               "em.common.security.no.permission", fields.length > 3 ? fields[3] : name));
         }
      }
   }

   /**
    * Delete all auto save files (active and recycle bin) owned by the given user.
    * Used when a user is deleted so their drafts are not left orphaned.
    */
   public static void deleteUserAutoSaveFiles(IdentityID user) {
      if(user == null) {
         return;
      }

      try {
         // resolve the bucket from the deleted user's org, not the caller's,
         // so a site admin deleting a cross-org user still finds their drafts
         BlobStorage<Metadata> blobStorage = getStorageForOrg(user.getOrgID());

         for(String file : blobStorage.paths().collect(Collectors.toList())) {
            String[] attrs = Tool.split(getName(file), '^');

            if(attrs.length > 3) {
               String fileUser = attrs[2];

               if(fileUser == null || "anonymous".equals(fileUser) ||
                  Tool.equals(fileUser, "_NULL_"))
               {
                  continue;
               }

               if(user.equals(IdentityID.getIdentityIDFromKey(fileUser))) {
                  try {
                     blobStorage.delete(file);
                  }
                  catch(Exception e) {
                     LOG.warn("Failed to delete auto save file {} for user {}", file, user, e);
                  }
               }
            }
         }
      }
      catch(Exception e) {
         LOG.warn("Failed to delete auto save files for user {}", user, e);
      }
   }

   public static void deleteRecycledAutoSaveFiles(Principal principal) {
      try {
         BlobStorage<Metadata> blobStorage = getStorage(principal);
         List<String> files = getAutoSavedFiles(principal, true);

         for(String file : files) {
            blobStorage.delete(file);
         }
      }
      catch(Exception e) {
         LOG.debug("Failed to delete auto save file to recycle bin");
      }
   }

   private static String getIPAddress(Principal user) {
      String ipAddress = null;

      if(user instanceof SRPrincipal) {
         SRPrincipal srprincipal = (SRPrincipal) user;
         ipAddress = srprincipal.getUser().getIPAddress();
      }

      return ipAddress;
   }

   /**
    * Get the path of auto saved file.
    */
   public static String getAutoSavedFile(AssetEntry entry, Principal user, boolean recycle) {
      String userName = user != null ? user.getName() : null;
      String ipAddress = getIPAddress(user);
      String nullUser = new IdentityID("_NULL_",Organization.getDefaultOrganizationID()).convertToKey();

      String name = entry.getScope() + "^" + entry.getType() + "^" +
              (userName == null ? nullUser : userName) + "^" +
              Tool.normalizeFileName(entry.getPath()) + "^" +
              Tool.replaceAll(ipAddress, ":", "_") + "~";

      return getAutoSavedByName(name, recycle);
   }

   public static String getAutoSavedTime(String name, Principal principal, String clientTimeZone) {
      String file = getAutoSavedByName(name, true);
      BlobStorage<Metadata> blobStorage = getStorage(principal);
      long time = 0;

      try {
         time = blobStorage.getLastModified(file).toEpochMilli();
      }
      catch(FileNotFoundException e) {
         return "";
      }

      Date date = new Date(time);
      // Bug #77566: a locale-less SimpleDateFormat uses the JVM default locale's calendar (e.g.
      // Buddhist for th_TH, Japanese imperial for ja_JP_JP) for a value that is only ever
      // displayed, never parsed back -- force Gregorian so the displayed year is correct.
      SimpleDateFormat format = Tool.createGregorianDateFormat(SreeEnv.getProperty("format.date.time"));
      format.setTimeZone(TimeZone.getTimeZone(clientTimeZone));
      return format.format(date);
   }

   public static String getAutoSavedByName(String name, boolean recycle) {
      return recycle ? RECYCLE_PREFIX + name : name;
   }

   public static BlobStorage<Metadata> getStorage(Principal principal) {
      if(principal == null) {
         principal = ThreadContext.getContextPrincipal();
      }

      return getStorageForOrg(OrganizationManager.getInstance().getCurrentOrgID(principal));
   }

   static BlobStorage<Metadata> getStorageForOrg(String orgId) {
      if(orgId == null) {
         orgId = OrganizationManager.getInstance().getCurrentOrgID();
      }

      return BlobStorageManager.getInstance().getStorage(orgId.toLowerCase() + "__autoSave", true);
   }

   public static long getLastModified(AssetEntry entry, Principal principal) {
      String file = getAutoSavedFile(entry, principal);
      return getLastModified(file, principal);
   }

   public static long getLastModified(String file, Principal principal) {
      BlobStorage<Metadata> blobStorage = getStorage(principal);

      try {
         return blobStorage.getLastModified(file).toEpochMilli();
      }
      catch(FileNotFoundException e) {
         // do nothing
      }

      return 0;
   }

   public static boolean exists(AssetEntry entry, Principal principal) {
      String file = getAutoSavedFile(entry, principal);
      return exists(file, principal);
   }

   public static boolean exists(String file, Principal principal) {
      BlobStorage<Metadata> blobStorage = getStorage(principal);
      return blobStorage.exists(file);
   }

   public static String getName(String file) {
      if(file != null && file.startsWith(RECYCLE_PREFIX)) {
         return file.substring(RECYCLE_PREFIX.length());
      }

      return file;
   }

   public static InputStream getInputStream(AssetEntry entry, Principal principal) throws IOException {
      String file = getAutoSavedFile(entry, principal);
      return getInputStream(file, principal);
   }

   public static InputStream getInputStream(String file, Principal principal) throws IOException {
      return getInputStream(file, getStorage(principal));
   }

   private static InputStream getInputStream(String file, BlobStorage<Metadata> blobStorage)
      throws IOException
   {
      try {
         return blobStorage.getInputStream(file);
      }
      catch(FileNotFoundException | NoSuchFileException ignore) {
         return null;
      }
   }

   public static void writeAutoSaveFile(byte[] data, AssetEntry entry, Principal principal) {
      BlobStorage<Metadata> blobStorage = getStorage(principal);
      String file = getAutoSavedFile(entry, principal);

      try(BlobTransaction<Metadata> tx = blobStorage.beginTransaction();
          OutputStream out = tx.newStream(file, null))
      {
         out.write(data);
         out.flush();
         tx.commit();
      }
      catch(IOException ex) {
         LOG.error("Failed to write to the blob storage: {}", file, ex);
      }
   }

   /**
    * Migrate the auto save files that already reside in the given organization's own blob
    * storage bucket, rewriting each file's embedded user-org key (and, for viewsheets/worksheets,
    * its content) from {@code oorg} to {@code norg}.
    * <p>
    * The bucket operated on is selected explicitly via {@code storageOrgId} rather than derived
    * from the calling thread's ambient principal/org context (as the {@link Principal}-based
    * helpers on this class do via {@link #getStorage(Principal)}), so the caller doesn't have to
    * reason about which org the acting principal is currently scoped to relative to the org
    * copy/rename's own bucket-migration order.
    *
    * @param storageOrgId the id of the organization whose bucket currently holds the files to be
    *                      migrated in place (the source org's bucket when called before the raw
    *                      bucket copy, or the target org's bucket when called after it).
    */
   public static void migrateAutoSaveFiles(Organization oorg, Organization norg, String storageOrgId) {
      if(oorg.getId().equals(norg.getId())) {
         return;
      }

      BlobStorage<Metadata> blobStorage = getStorageForOrg(storageOrgId);
      List<String> list = blobStorage.paths().collect(Collectors.toList());

      if(list.isEmpty()) {
         return;
      }

      for(String file : list) {
         String asset = AutoSaveUtils.getName(file);
         String[] attrs = Tool.split(asset, '^');

         if(attrs.length <= 3) {
            continue;
         }

         String user = attrs[2];
         user = "anonymous".equals(user) ? "_NULL_" : user;

         if(user == null || Tool.equals(user, "_NULL_")) {
            continue;
         }

         IdentityID userID = IdentityID.getIdentityIDFromKey(user);

         if(!oorg.getId().equals(userID.getOrgID())) {
            continue;
         }

         userID.setOrgID(norg.getId());
         attrs[2] = userID.convertToKey();
         // getName() above stripped the recycle prefix to split out the name fields; re-apply it
         // here so a recycled (discarded) draft doesn't turn into an active autosave file after
         // migration -- otherwise it silently drops off the EM "Auto Saved Files" recycle view,
         // which only lists paths still carrying the RECYCLE_PREFIX.
         String newFilePath = file.startsWith(AutoSaveUtils.RECYCLE_PREFIX) ?
            AutoSaveUtils.RECYCLE_PREFIX + String.join("^", attrs) : String.join("^", attrs);

         try {
            blobStorage.rename(file, newFilePath);
         }
         catch(Exception e) {
            LOG.debug("Failed to write auto save file to recycle bin {}", file, e);
            continue;
         }

         Document document = null;

         try(InputStream in = getInputStream(newFilePath, blobStorage)) {
            AssetEntry assetEntry = AutoSaveUtils.createAssetEntry(
               file.startsWith(AutoSaveUtils.RECYCLE_PREFIX) ?
                  file.substring(AutoSaveUtils.RECYCLE_PREFIX.length()) : file);
            document = Tool.parseXML(in);

            if(assetEntry != null) {
               if(assetEntry.isViewsheet()) {
                  new MigrateViewsheetTask(assetEntry, oorg, norg, document).process();
               }
               else if(assetEntry.isWorksheet()) {
                  new MigrateWorksheetTask(assetEntry, oorg, norg, document).process();
               }
            }
         }
         catch(Exception e) {
            LOG.error("Failed to migrate the auto save sheet", e);
         }

         if(document != null) {
            migrateProcessingInstructionAndWrite(blobStorage, document, norg, newFilePath);
         }
      }
   }

   private static void migrateProcessingInstructionAndWrite(BlobStorage<Metadata> blobStorage,
                                                            Document document, Organization norg,
                                                            String newFilePath)
   {
      if(document == null) {
         return;
      }

      ByteArrayOutputStream bout = new ByteArrayOutputStream();

      NodeList childNodes = document.getChildNodes();
      String identifier = null;
      String className = null;

      for(int i = 0; i < childNodes.getLength(); i++) {
         Node childNode = childNodes.item(i);

         if(childNode.getNodeType() == Node.PROCESSING_INSTRUCTION_NODE) {
            String nodeValue = childNode.getNodeValue();
            StringBuilder builder = new StringBuilder();
            builder.append("<");
            builder.append(childNode.getNodeName());
            builder.append(" ");
            builder.append(nodeValue);
            builder.append("/>");
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            DocumentBuilder docBuilder;

            try {
               factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
               docBuilder = factory.newDocumentBuilder();
               Document newDocument = docBuilder.parse(new InputSource(new StringReader(builder.toString())));
               Element documentElement = newDocument.getDocumentElement();
               NamedNodeMap attributes = documentElement.getAttributes();

               for(int j = 0; j < attributes.getLength(); j++) {
                  Node attr = attributes.item(j);
                  String attrName = attr.getNodeName();

                  if(Tool.equals(attrName, "identifier")) {
                     AssetEntry assetEntry = AssetEntry.createAssetEntry(attr.getNodeValue());
                     identifier = assetEntry.cloneAssetEntry(norg).toIdentifier();
                  }
                  else if(Tool.equals(attrName, "classname")) {
                     className = attr.getNodeValue();
                  }
               }

               if(identifier != null && className != null) {
                  break;
               }
            }
            catch(Exception e) {
               LOG.error("Failed to migrate the processing instruction", e);
            }
         }
      }

      XMLTool.writeAssets(document, bout, className, identifier);
      writeAutoSaveFile(bout.toByteArray(), newFilePath, blobStorage);
   }

   public static void writeAutoSaveFile(byte[] data, String file, Principal principal) {
      writeAutoSaveFile(data, file, getStorage(principal));
   }

   private static void writeAutoSaveFile(byte[] data, String file, BlobStorage<Metadata> blobStorage) {
      try(BlobTransaction<Metadata> tx = blobStorage.beginTransaction();
          OutputStream out = tx.newStream(file, null))
      {
         out.write(data);
         out.flush();
         tx.commit();
      }
      catch(IOException ex) {
         LOG.error("Failed to write to the blob storage: {}", file, ex);
      }
   }

   public static void writeAutoSaveFile(InputStream in, String file, Principal principal) {
      BlobStorage<Metadata> blobStorage = getStorage(principal);

      try(BlobTransaction<Metadata> tx = blobStorage.beginTransaction();
          OutputStream out = tx.newStream(file, null))
      {
         Tool.copyTo(in, out);
         tx.commit();
      }
      catch(IOException ex) {
         LOG.error("Failed to write to the blob storage: {}", file, ex);
      }
   }

   private static void deleteFileFromStorage(String file, Principal principal) throws Exception {
      BlobStorage<Metadata> blobStorage = getStorage(principal);
      blobStorage.delete(file);
   }

   public static final String RECYCLE_PREFIX = "recycle/";
   private static final Logger LOG = LoggerFactory.getLogger(AutoSaveUtils.class);

   public static final class Metadata implements Serializable {
   }
}
