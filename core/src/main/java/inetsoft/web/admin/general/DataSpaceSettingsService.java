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
package inetsoft.web.admin.general;

import inetsoft.sree.SreeEnv;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.schedule.InternalScheduledTaskService;
import inetsoft.sree.security.*;
import inetsoft.storage.*;
import inetsoft.uql.*;
import inetsoft.uql.jdbc.DriverService;
import inetsoft.uql.jdbc.JDBCDataSource;
import inetsoft.uql.tabular.TabularDataSource;
import inetsoft.uql.tabular.TabularService;
import inetsoft.util.*;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.util.config.InetsoftConfig;
import inetsoft.web.admin.general.model.BackupDataModel;
import inetsoft.web.admin.general.model.DataSpaceSettingsModel;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.*;
import java.rmi.RemoteException;
import java.security.Principal;
import java.sql.Timestamp;
import java.util.*;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class DataSpaceSettingsService extends BackupSupport {
   @Autowired
   public DataSpaceSettingsService(SecurityEngine securityEngine,
                                   FileSystemService fileSystemService,
                                   KeyValueEngine keyValueEngine,
                                   BlobEngine blobEngine,
                                   ExternalStorageService externalStorageService)
   {
      this.securityEngine = securityEngine;
      this.fileSystemService = fileSystemService;
      this.keyValueEngine = keyValueEngine;
      this.blobEngine = blobEngine;
      this.externalStorageService = externalStorageService;
   }

   public DataSpaceSettingsModel getModel(Principal principal) throws Exception {
      InetsoftConfig config = InetsoftConfig.getInstance();

      boolean assetWritePermission = securityEngine.checkPermission(
         principal, ResourceType.SCHEDULE_TASK, InternalScheduledTaskService.ASSET_FILE_BACKUP,
         ResourceAction.WRITE) && securityEngine.checkPermission(
         principal, ResourceType.EM_COMPONENT, "settings/schedule/tasks",
         ResourceAction.ACCESS);
      String assetName = assetWritePermission ? InternalScheduledTaskService.ASSET_FILE_BACKUP : "";

      return DataSpaceSettingsModel.builder()
         .keyValueType(config.getKeyValue().getType())
         .blobType(config.getBlob().getType())
         .assetBackupTaskName(assetName)
         .build();
   }

   public static String backup(BackupDataModel model) {
      return ConfigurationContext.getContext().getSpringBean(DataSpaceSettingsService.class)
         .doBackup(model).status();
   }

   /**
    * Backs up the storage. The backup is written to the default backup folder, unless the extra
    * properties of the request choose another folder through the {@link BackupTargetResolver}.
    */
   public BackupResult doBackup(BackupDataModel model) {
      return backup(model != null ? model.dataspace() : null, getTarget(model));
   }

   /**
    * Backs up the storage to the folder of the target, then deletes the oldest backups of that
    * folder down to the count of the target. The default backup folder is not pruned.
    *
    * @param name   the name of the backup file, without the timestamp, or null for "data".
    * @param target the folder to write to.
    */
   public BackupResult backupTo(String name, BackupTarget target) {
      return backup(name, Objects.requireNonNull(target, "target"));
   }

   private BackupResult backup(String name, BackupTarget target) {
      String status;
      Catalog catalog = Catalog.getCatalog();
      File file = null;
      backupLock.lock();
      Timestamp actionTimestamp = new Timestamp(System.currentTimeMillis());
      Principal principal = ThreadContext.getContextPrincipal();
      ActionRecord record = new ActionRecord(SUtil.getUserName(principal), ActionRecord.ACTION_NAME_BACKUP,
         "Storage", ActionRecord.OBJECT_TYPE_STORAGE, actionTimestamp,
         ActionRecord.ACTION_STATUS_FAILURE, "");
      String path;

      try {
         // Pruning trims `backup/` to asset.backup.count on the assumption that this call is about
         // to add a file back to that same folder. A backup to another folder does not, so pruning
         // here would delete an operator's backup and replace it with nothing.
         if(target == null) {
            deleteRedundantBackupFiles();
         }

         // For the same backup, use the same timestamp
         String stamp = createBackupTimestamp();
         file = this.fileSystemService.getCacheTempFile("backup", ".zip");

         try(OutputStream output = new FileOutputStream(file)) {
            StorageTransfer.create(this.keyValueEngine, this.blobEngine).exportContents(output);
         }

         path = getBackFile(name, stamp, target != null ? target.folder() : BACKUP_FOLDER);
         this.externalStorageService.write(path, file.toPath(), null);

         if(target != null) {
            // Pruning is housekeeping that runs AFTER the backup is already durably written, so
            // it gets its own catch: letting it reach the outer catch would report a successful
            // backup as failed (BackupResult with a null path, plus a FAILURE audit record). A
            // pruning failure must never discard a backup that exists. This catches Exception
            // rather than IOException because ExternalStorageService.listFiles declares no
            // checked exception.
            try {
               pruneBackups(target.folder(), target.retainCount().getAsInt());
            }
            catch(Exception e) {
               LOG.error("Failed to prune old backups in {}; the new backup at {} is unaffected",
                         target.folder(), path, e);
            }
         }
         else {
            // Trims the file just added back down to asset.backup.count (#75898). This post-write
            // call is guarded like the one above: a caller that treats a null path as a failure
            // must not lose a backup that was already written. The pre-write call stays
            // unguarded, where failing is right.
            try {
               deleteRedundantBackupFiles();
            }
            catch(Exception e) {
               LOG.error("Failed to prune old backups; the new backup at {} is unaffected",
                         path, e);
            }
         }

         status = catalog.getString("Success");
         record.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
      }
      catch(Exception e) {
         LOG.error("Failed to back up storage", e);
         status = "Failed to back up storage: " + e.getMessage();
         record.setActionError(status);
         return new BackupResult(status, null);
      }
      finally {
         if(file != null && file.exists()) {
            Tool.deleteFile(file);
         }

         backupLock.unlock();
         Audit.getInstance().auditAction(record, principal);
      }

      return new BackupResult(status, path);
   }

   /**
    * Gets the folder chosen by the extra properties of a backup request, or null for the default
    * backup folder. A request without extra properties never consults the resolver.
    */
   private BackupTarget getTarget(BackupDataModel model) {
      if(model == null || model.extensionProperties().isEmpty()) {
         return null;
      }

      BackupTargetResolver resolver =
         targetResolver != null ? targetResolver : BackupTargetResolver.get();
      return resolver.getTarget(model.extensionProperties());
   }

   /**
    * Sets the resolver used instead of looking one up, for tests.
    */
   void setTargetResolver(BackupTargetResolver targetResolver) {
      this.targetResolver = targetResolver;
   }

   /**
    * Deletes the oldest backup files down to the count of "asset.backup.count", if surplus
    * files exist. Called both before a new backup is written, to clear any pre-existing
    * surplus, and again after a successful write, to trim the file just added back down to
    * the configured count.
    */
   void deleteRedundantBackupFiles() {
      String backupCountProp = SreeEnv.getProperty("asset.backup.count");
      int backupCount = -1;

      try {
         backupCount = Integer.parseInt(backupCountProp);
      }
      catch(Exception ignore) {
      }

      if(backupCount < 1) {
         return;
      }

      // only the files named as getBackFile() names them, any other file in the folder is not a
      // backup and must neither be counted nor deleted
      List<String> zips = this.externalStorageService.listFiles(BACKUP_FOLDER).stream()
         .filter(f -> BACKUP_FILE_NAME.matcher(f).matches())
         .sorted(BACKUP_ORDER)
         .toList();


      if(zips.size() < backupCount) {
         return;
      }

      int deleteCount = zips.size() - backupCount;

      for(int i = 0; i < deleteCount; i++) {
         try {
            // external storage keys always use "/" (as getBackFile() writes them); File.separator
            // is "\\" on Windows, which S3/GCS treat as a different key
            this.externalStorageService.delete(BACKUP_FOLDER + "/" + zips.get(i));
         }
         catch(IOException e) {
            LOG.error("Failed to delete backup file {}", zips.get(i), e);
         }
      }
   }

   /**
    * Deletes the oldest backups of a folder written by {@link #backupTo}, keeping exactly the
    * given count. Only the {@code .zip} files whose names contain a {@code "-"} are counted.
    *
    * <p>Deliberately separate from {@link #deleteRedundantBackupFiles}, which reads its count from
    * {@code asset.backup.count} and only counts the files named as {@link #getBackFile} names
    * them.
    *
    * @param folder the folder to prune.
    * @param keep   the number of backups to keep; a value below 1 keeps every backup.
    */
   public void pruneBackups(String folder, int keep) {
      if(keep < 1) {
         return;
      }

      List<String> zips = this.externalStorageService.listFiles(folder).stream()
         .filter(f -> f.endsWith(".zip") && f.contains(BACKUP_PATH_SPLIT))
         .sorted(BACKUP_ORDER)
         .toList();

      if(zips.size() <= keep) {
         return;
      }

      int deleteCount = zips.size() - keep;

      for(int i = 0; i < deleteCount; i++) {
         try {
            // external storage keys always use "/" (as getBackFile() writes them); File.separator
            // is "\\" on Windows, which S3/GCS/Azure treat as a different, missing key
            this.externalStorageService.delete(folder + "/" + zips.get(i));
         }
         catch(IOException e) {
            LOG.error("Failed to delete backup file {}", zips.get(i), e);
         }
      }
   }

   /**
    * Lists the backups of a folder whose file names start with the given prefix, oldest first.
    * Only {@code .zip} files are listed.
    *
    * @param folder the folder to list.
    * @param prefix the start of the file names, e.g. the backup name followed by {@code "-"}.
    *
    * @return the backups, oldest first; empty if there are none.
    */
   public List<BackupFileInfo> listBackups(String folder, String prefix) {
      return this.externalStorageService.listFiles(folder).stream()
         .filter(f -> f.endsWith(".zip") && f.startsWith(prefix))
         .sorted(BACKUP_ORDER)
         .map(f -> new BackupFileInfo(folder + "/" + f, getTimestamp(f)))
         .toList();
   }

   private static long getTimestamp(String fileName) {
      // getAvailableFile() adds "(n)" to a name that is already taken
      fileName = fileName.replaceFirst("\\(\\d+\\)(\\.zip)$", "$1");
      int index = fileName.lastIndexOf(".");

      if(index >= 0 && fileName.substring(0, index).contains(BACKUP_PATH_SPLIT)) {
         fileName = fileName.substring(0, index);
      }

      String[] pathParts = fileName.split(BACKUP_PATH_SPLIT);

      if(pathParts.length < 1) {
         return -1;
      }

      String timestamp = pathParts[pathParts.length - 1];
      // FilesystemExternalStorageService.getAvailableFile appends a "(" + counter + ")"
      // disambiguator (counter starting at 1, incrementing per further collision - can be
      // multi-digit) immediately before the extension on a filename collision. Strip it before
      // parsing so a collision-suffixed file still resolves to its real creation timestamp
      // instead of -1.
      timestamp = timestamp.replaceAll("\\(\\d+\\)$", "");

      try {
         long value = Long.parseLong(timestamp);

         // a backup made before #77605 on a th_TH server has a Buddhist year (Gregorian + 543).
         // a Gregorian year is never 2400 or later, so it is converted for the ordering only,
         // otherwise every new backup is older than them and is deleted right after the write
         if(timestamp.length() == 14 && value / 10_000_000_000L >= 2400) {
            value -= 543 * 10_000_000_000L;
         }

         return value;
      }
      catch(Exception ignore) {
      }

      return -1;
   }

   // the "(n)" getAvailableFile() adds to a name, 0 without it
   private static int getCopyNumber(String fileName) {
      Matcher matcher = BACKUP_FILE_NAME.matcher(fileName);

      try {
         return matcher.matches() && matcher.group(1) != null ?
            Integer.parseInt(matcher.group(1)) : 0;
      }
      catch(NumberFormatException e) {
         return Integer.MAX_VALUE;
      }
   }

   private String getBackFile(String name, String timestamp, String folder) {
      name = name == null ? "data" : name;
      int idx = name.indexOf(".zip");

      if(StringUtils.isEmpty(timestamp)) {
         timestamp = createBackupTimestamp();
      }

      if(idx < 0) {
         name += BACKUP_PATH_SPLIT + timestamp + ".zip";
      }
      else {
         String prefix = name.substring(0, idx);
         name = prefix + BACKUP_PATH_SPLIT + timestamp + ".zip";
      }

      name = folder + "/" + name;
      name = this.externalStorageService.getAvailableFile(name, 1);
      return name;
   }

   // Backups are in a fixed folder to ensure that we exclude backup files on our second backup.
   private final SecurityEngine securityEngine;
   private final FileSystemService fileSystemService;
   private final KeyValueEngine keyValueEngine;
   private final BlobEngine blobEngine;
   private final ExternalStorageService externalStorageService;
   private BackupTargetResolver targetResolver;

   private static final String BACKUP_FOLDER = "backup";

   private static final String BACKUP_PATH_SPLIT = "-";
   // name-yyyyMMddHHmmss.zip, as written by getBackFile(), with the "(n)" of getAvailableFile()
   private static final Pattern BACKUP_FILE_NAME =
      Pattern.compile("^.+-\\d{14}(?:\\((\\d+)\\))?\\.zip$");

   /**
    * Oldest first. The timestamp has second resolution, so two backups of one name written in
    * the same second tie, and {@link ExternalStorageService#getAvailableFile} names the later one
    * {@code x(1).zip}; the copy number breaks that tie (numerically, so {@code (10)} follows
    * {@code (9)}). Without it the order is the listing order, which puts {@code x(1).zip} before
    * {@code x.zip} ("(" sorts before "."). comparingLong, not a subtracted difference: these
    * 14-digit timestamps overflow int for any pair more than about a year apart.
    */
   private static final Comparator<String> BACKUP_ORDER =
      Comparator.comparingLong(DataSpaceSettingsService::getTimestamp)
         .thenComparingInt(DataSpaceSettingsService::getCopyNumber);

   private static final Lock backupLock = new ReentrantLock();
   private static final Logger LOG = LoggerFactory.getLogger(DataSpaceSettingsService.class);
}
