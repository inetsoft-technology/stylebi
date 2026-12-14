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
package inetsoft.web.admin.general;

/*
 * Test strategy
 *
 * DataSpaceSettingsService.doBackup exports the storage contents to a temp file via
 * StorageTransfer, writes that file to external storage under a computed path, and returns a
 * BackupResult carrying both the status message and the path. The behaviors covered here:
 *
 * [G1] Success returns a non-null path, and that path is exactly what was written to external
 *      storage.
 * [G2] A failure during the write returns a BackupResult with path() == null, so a caller can
 *      detect failure without parsing the localized status string.
 * [G3] backupTo(name, target) writes the backup under the folder of the target instead of
 *      "backup", so deleteRedundantBackupFiles (which only lists "backup") can never prune it.
 * [G4] A request without extra properties preserves the pre-existing "backup" folder layout
 *      exactly.
 * [G5] deleteRedundantBackupFiles() prunes "backup/" to asset.backup.count on the assumption
 *      that the file it is about to write lands back in that same folder. A backup to another
 *      folder does not, so pruning must be skipped for it - otherwise it would delete an
 *      operator's backup and replace it with nothing. A regular backup must still prune as
 *      before.
 * [G6] Nothing else prunes the folder of a target, so a successful backupTo prunes that folder
 *      to the count of the target (< 1 disables), keeping exactly that many files. This never
 *      touches "backup/".
 * [G7] Redmine #77159: the delete key must use "/" (the same separator getBackFile() writes
 *      with and cloud stores such as S3/GCS require), never the host File.separator. On a
 *      Windows host the old code produced "backup\x.zip", a different key, so the delete
 *      was a silent no-op. (On a "/" host the old and new code are indistinguishable, so
 *      this guards regressions there and reproduces the defect on Windows.)
 * [G8] That pruning runs AFTER the backup is durably written, so a failure in it must not turn
 *      a successful backup into a reported failure (a null path). The guard is scoped to
 *      pruning only - a failure in the write itself still fails.
 * [G10] listBackups(folder, prefix) lists the backups of a folder whose names start with the
 *       prefix, oldest first.
 *
 * doBackup(model) asks the BackupTargetResolver for a folder only when the request has extra
 * properties.
 */

import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityProvider;
import inetsoft.storage.*;
import inetsoft.storage.BlobEngine;
import inetsoft.storage.ExternalStorageService;
import inetsoft.storage.KeyValueEngine;
import inetsoft.storage.StorageTransfer;
import inetsoft.util.FileSystemService;
import inetsoft.util.Tool;
import inetsoft.util.config.InetsoftConfig;
import inetsoft.util.config.KeyValueConfig;
import inetsoft.web.admin.general.model.BackupDataModel;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@Tag("core")
@ExtendWith(MockitoExtension.class)
class DataSpaceSettingsServiceTest {
   @Mock private SecurityEngine securityEngine;
   @Mock private SecurityProvider securityProvider;
   @Mock private FileSystemService fileSystemService;
   @Mock private KeyValueEngine keyValueEngine;
   @Mock private BlobEngine blobEngine;
   @Mock private ExternalStorageService externalStorageService;
   @Mock private OrganizationManager organizationManager;

   private MockedStatic<SreeEnv> sreeEnvStatic;
   private MockedStatic<InetsoftConfig> configStatic;
   private MockedStatic<SecurityEngine> securityEngineStatic;
   private MockedStatic<OrganizationManager> organizationManagerStatic;
   private MockedStatic<Tool> toolStatic;
   private DataSpaceSettingsService service;

   @BeforeEach
   void setUp() throws IOException {
      sreeEnvStatic = mockStatic(SreeEnv.class, withSettings().lenient());
      configStatic = mockStatic(InetsoftConfig.class, withSettings().lenient());
      securityEngineStatic = mockStatic(SecurityEngine.class, withSettings().lenient());
      organizationManagerStatic = mockStatic(OrganizationManager.class, withSettings().lenient());
      toolStatic = mockStatic(Tool.class, withSettings().lenient());

      // ActionRecord's constructor (built by doBackup for auditing) reaches through these
      // statics; none of it is under test here, so just make it a harmless no-op path.
      securityEngineStatic.when(SecurityEngine::getSecurity).thenReturn(securityEngine);
      lenient().when(securityEngine.getSecurityProvider()).thenReturn(securityProvider);
      organizationManagerStatic.when(OrganizationManager::getInstance).thenReturn(organizationManager);
      lenient().when(organizationManager.getCurrentOrgID()).thenReturn("host-org");
      organizationManagerStatic.when(OrganizationManager::getCurrentOrgName).thenReturn("Host Org");
      toolStatic.when(Tool::getHost).thenReturn("test-host");

      // Force StorageTransfer.create() down the DirectStorageTransfer path so the mocked
      // key-value/blob engines are used instead of the cluster-routed mapdb implementation.
      KeyValueConfig keyValueConfig = mock(KeyValueConfig.class, withSettings().lenient());
      lenient().when(keyValueConfig.getType()).thenReturn("database");
      InetsoftConfig config = mock(InetsoftConfig.class, withSettings().lenient());
      lenient().when(config.getKeyValue()).thenReturn(keyValueConfig);
      configStatic.when(InetsoftConfig::getInstance).thenReturn(config);

      lenient().when(keyValueEngine.idStream()).thenReturn(Stream.empty());
      lenient().when(fileSystemService.getCacheTempFile("backup", ".zip"))
         .thenAnswer(inv -> Files.createTempFile("backup-test", ".zip").toFile());
      lenient().when(externalStorageService.getAvailableFile(anyString(), eq(1)))
         .thenAnswer(inv -> inv.getArgument(0));

      service = new DataSpaceSettingsService(securityEngine, fileSystemService, keyValueEngine,
                                              blobEngine, externalStorageService);
   }

   @AfterEach
   void tearDown() {
      sreeEnvStatic.close();
      configStatic.close();
      securityEngineStatic.close();
      organizationManagerStatic.close();
      toolStatic.close();
   }

   // [G1] success returns the path that was written to external storage
   @Test
   void doBackup_returnsWrittenPath_onSuccess() throws Exception {
      BackupDataModel model = BackupDataModel.builder().dataspace("data").build();

      BackupResult result = service.doBackup(model);

      assertNotNull(result.path());
      verify(externalStorageService).write(eq(result.path()), any(Path.class), isNull());
      // Proves the export actually ran rather than doBackup merely writing an empty/untouched
      // temp file: StorageTransfer.create(keyValueEngine, blobEngine).exportContents(output)
      // reads the key-value store via idStream() to serialize its contents into the zip.
      verify(keyValueEngine, atLeastOnce()).idStream();
   }

   // [G2] failure during the external-storage write returns a null path
   @Test
   void doBackup_returnsNullPath_onFailure() throws Exception {
      doThrow(new IOException("disk full"))
         .when(externalStorageService).write(anyString(), any(Path.class), isNull());
      BackupDataModel model = BackupDataModel.builder().dataspace("data").build();

      BackupResult result = service.doBackup(model);

      assertNull(result.path());
      assertTrue(result.status().contains("Failed"));
   }

   // [G4] a request without extra properties preserves the pre-existing backup/ layout
   @Test
   void doBackup_withoutExtraProperties_writesUnderBackupFolder() throws Exception {
      BackupDataModel model = BackupDataModel.builder().dataspace("data").build();

      assertTrue(model.extensionProperties().isEmpty());

      BackupResult result = service.doBackup(model);

      assertNotNull(result.path());
      assertTrue(result.path().startsWith("backup/"),
                 "expected path under backup/ but was: " + result.path());
   }

   // [G5] the counterpart: the guard must not disable pruning for ordinary backups
   @Test
   void aRealBackupStillPrunes() throws Exception {
      sreeEnvStatic.when(() -> SreeEnv.getProperty("asset.backup.count")).thenReturn("2");
      when(externalStorageService.listFiles("backup")).thenReturn(List.of(
         "data-20260101000000.zip", "data-20260102000000.zip", "data-20260103000000.zip"));

      service.doBackup(BackupDataModel.builder().dataspace("data").build());

      verify(externalStorageService, atLeastOnce()).delete(anyString());
   }

   // a successful regular backup converges on exactly the configured count: the prune before
   // the write clears only genuine surplus, and the prune after the write trims the new file
   @Test
   void doBackupPrunesAgainAfterASuccessfulWrite() throws Exception {
      DataSpaceSettingsService spyService = spy(service);
      doNothing().when(spyService).deleteRedundantBackupFiles();

      spyService.doBackup(BackupDataModel.builder().dataspace("data").build());

      verify(spyService, times(2)).deleteRedundantBackupFiles();
   }

   // a failed write must not trigger the second prune
   @Test
   void doBackupDoesNotPruneAgainAfterAFailedWrite() throws Exception {
      DataSpaceSettingsService spyService = spy(service);
      doNothing().when(spyService).deleteRedundantBackupFiles();
      doThrow(new IOException("simulated write failure"))
         .when(externalStorageService).write(any(), any(), any());

      BackupResult result = spyService.doBackup(BackupDataModel.builder().dataspace("data").build());

      assertTrue(result.status().contains("Failed"));
      verify(spyService, times(1)).deleteRedundantBackupFiles();
   }

   // a post-write prune failure must not discard a backup that was already written
   @Test
   void doBackupPostWritePruneFailure_doesNotDiscardTheWrittenPath() throws Exception {
      DataSpaceSettingsService spyService = spy(service);
      doNothing().doThrow(new RuntimeException("transient storage error"))
         .when(spyService).deleteRedundantBackupFiles();

      BackupResult result = spyService.doBackup(BackupDataModel.builder().dataspace("data").build());

      assertNotNull(result.path());
      assertTrue(result.path().startsWith("backup/"));
      assertFalse(result.status().contains("Failed"));
      verify(spyService, times(2)).deleteRedundantBackupFiles();
      verify(externalStorageService).write(eq(result.path()), any(Path.class), isNull());
   }

   // [G1] at exactly the retention limit, no file may be deleted
   @Test
   void retainsAllFilesWhenAtTheLimit() throws Exception {
      stubBackupCount(3);
      stubZips("data-20260101000000.zip", "data-20260102000000.zip", "data-20260103000000.zip");

      service.deleteRedundantBackupFiles();

      verify(externalStorageService, never()).delete(anyString());
   }

   // [G2] over the limit, only the surplus is deleted, and it is the oldest files
   @Test
   void deletesOnlyTheOldestSurplusFiles() throws Exception {
      stubBackupCount(2);
      stubZips("data-20260103000000.zip", "data-20260101000000.zip", "data-20260102000000.zip");

      service.deleteRedundantBackupFiles();

      verify(externalStorageService, times(1)).delete("backup/data-20260101000000.zip");
      verify(externalStorageService, never())
         .delete("backup/data-20260102000000.zip");
      verify(externalStorageService, never())
         .delete("backup/data-20260103000000.zip");
   }

   // [G3] a pair of timestamps whose long difference overflows int must not invert the sort
   @Test
   void deletesTheOldestEvenWhenTimestampsAreYearsApart() throws Exception {
      stubBackupCount(1);
      // difference between these two timestamps overflows int and flips sign under the
      // narrowing (int) cast, which used to sort the newer file first
      stubZips("data-20260101000000.zip", "data-20230101000000.zip");

      service.deleteRedundantBackupFiles();

      verify(externalStorageService, times(1))
         .delete("backup/data-20230101000000.zip");
      verify(externalStorageService, never())
         .delete("backup/data-20260101000000.zip");
   }

   // [G4] pruning is disabled unless asset.backup.count is a positive integer
   @Test
   void doesNotDeleteWhenBackupCountIsNotConfigured() throws Exception {
      sreeEnvStatic.when(() -> SreeEnv.getProperty("asset.backup.count")).thenReturn(null);

      service.deleteRedundantBackupFiles();

      verify(externalStorageService, never()).listFiles(anyString());
      verify(externalStorageService, never()).delete(anyString());
   }

   // [G7] delete keys are joined with "/" regardless of the host File.separator
   @Test
   void deleteKeysUseForwardSlashRegardlessOfHostSeparator() throws Exception {
      stubBackupCount(1);
      stubZips("data-20260101000000.zip", "data-20260102000000.zip");

      service.deleteRedundantBackupFiles();

      verify(externalStorageService, times(1)).delete("backup/data-20260101000000.zip");
      verify(externalStorageService, never()).delete(contains("\\"));
   }

   // Bug #77160: files in backup/ that are not named as a backup (a tenant file, a manual
   // copy) were counted, so they were deleted or pushed genuine backups out of the retention
   @Test
   void filesNotNamedAsBackupsAreNeitherCountedNorDeleted() throws Exception {
      stubBackupCount(2);
      stubZips("data-20260101000000.zip", "my-assets.zip", "notes-x.zip",
               "report-20991231000000.pdf", "data-20260102000000.zip");

      service.deleteRedundantBackupFiles();

      verify(externalStorageService, never()).delete(anyString());
   }

   @Test
   void fileNotNamedAsBackupDoesNotDisplaceGenuineBackups() throws Exception {
      stubBackupCount(2);
      stubZips("data-20260101000000.zip", "data-20260102000000.zip", "data-20260103000000.zip",
               "my-assets.zip");

      service.deleteRedundantBackupFiles();

      verify(externalStorageService, times(1))
         .delete(backupKey("data-20260101000000.zip"));
      verify(externalStorageService, times(1)).delete(anyString());
   }

   // Bug #77160: a backup renamed "(n)" by getAvailableFile() is dated by its base name and sorts after
   // its twin without the suffix, so the newest backup survives
   @Test
   void duplicateBackupIsDatedByItsBaseName() throws Exception {
      stubBackupCount(2);
      stubZips("data-20260103000000(1).zip", "data-20260101000000.zip",
               "data-20260103000000.zip", "data-20260102000000.zip");

      service.deleteRedundantBackupFiles();

      verify(externalStorageService, times(1))
         .delete(backupKey("data-20260101000000.zip"));
      verify(externalStorageService, times(1))
         .delete(backupKey("data-20260102000000.zip"));
      verify(externalStorageService, times(2)).delete(anyString());
   }

   @Test
   void duplicateBackupSortsAfterItsTwin() throws Exception {
      stubBackupCount(1);
      stubZips("data-20260103000000(2).zip", "data-20260103000000(1).zip",
               "data-20260103000000.zip");

      service.deleteRedundantBackupFiles();

      verify(externalStorageService, times(1))
         .delete(backupKey("data-20260103000000.zip"));
      verify(externalStorageService, times(1))
         .delete(backupKey("data-20260103000000(1).zip"));
      verify(externalStorageService, times(2)).delete(anyString());
   }

   // a backup made on a th_TH server before #77605 has a Buddhist year, which is older than
   // the Gregorian stamp of a new backup, so the new backup must not be deleted
   @Test
   void legacyBuddhistBackupsSortBeforeNewGregorianBackups() throws Exception {
      stubBackupCount(2);
      stubZips("data-25690101000000.zip", "data-20261002000000.zip", "data-25690102000000.zip");

      service.deleteRedundantBackupFiles();

      verify(externalStorageService, times(1)).delete("backup/data-25690101000000.zip");
      verify(externalStorageService, never()).delete("backup/data-25690102000000.zip");
      verify(externalStorageService, never()).delete("backup/data-20261002000000.zip");
   }

   // -------------------------------------------------------------------------
   // backupTo, pruneBackups and listBackups -- backups in a folder other than backup/
   // -------------------------------------------------------------------------

   // [G3] backupTo writes the backup under the folder of the target instead of backup/
   @Test
   void backupTo_writesUnderTheTargetFolder() throws Exception {
      BackupResult result = service.backupTo("data", target(5));

      assertNotNull(result.path());
      assertTrue(result.path().startsWith("archive/data-"),
                 "expected path under archive/ but was: " + result.path());
      verify(externalStorageService).write(eq(result.path()), any(Path.class), isNull());
   }

   // [G5] a backup to another folder must not prune the operator's backup/ folder
   @Test
   void backupToDoesNotPruneTheBackupFolder() throws Exception {
      sreeEnvStatic.when(() -> SreeEnv.getProperty("asset.backup.count")).thenReturn("2");
      lenient().when(externalStorageService.listFiles("backup"))
         .thenReturn(List.of("data-20260101.zip", "data-20260102.zip", "data-20260103.zip"));

      service.backupTo("name-1", target(5));

      verify(externalStorageService, never()).delete(anyString());
   }

   // a backup to another folder never runs the regular backup prune, before or after the write
   @Test
   void backupToNeverCallsTheRegularPrune() throws Exception {
      DataSpaceSettingsService spyService = spy(service);

      spyService.backupTo("name-14", target(5));

      verify(spyService, never()).deleteRedundantBackupFiles();
   }

   // [G6] over the limit: prunes the target folder down to exactly the count, oldest first
   @Test
   void backupToPrunesTheTargetFolderDownToTheCount() throws Exception {
      when(externalStorageService.listFiles("archive")).thenReturn(List.of(
         "name-1-20260101.zip", "name-2-20260102.zip", "name-3-20260103.zip"));

      service.backupTo("name-4", target(2));

      // 3 files, keep 2 -> delete exactly 1, the oldest.
      verify(externalStorageService, times(1)).delete(anyString());
      verify(externalStorageService).delete("archive/name-1-20260101.zip");
   }

   // the count is read once, after the write
   @Test
   void backupToReadsTheCountAfterTheWrite() throws Exception {
      IntSupplier count = mock(IntSupplier.class);
      when(count.getAsInt()).thenReturn(5);
      when(externalStorageService.listFiles("archive")).thenReturn(List.of());

      service.backupTo("name-1", new BackupTarget("archive", count));

      InOrder order = inOrder(externalStorageService, count);
      order.verify(externalStorageService).write(anyString(), any(Path.class), isNull());
      order.verify(count).getAsInt();
      verify(count, times(1)).getAsInt();
   }

   // [G6] at or under the limit: nothing is deleted
   @Test
   void pruneBackups_doesNothingWhenAtOrUnderTheLimit() throws Exception {
      when(externalStorageService.listFiles("archive"))
         .thenReturn(List.of("name-1-20260101.zip", "name-2-20260102.zip"));

      service.pruneBackups("archive", 2);

      verify(externalStorageService, never()).delete(anyString());
   }

   // [G6] a count below 1 disables pruning
   @Test
   void pruneBackups_disabledWhenCountIsBelowOne() throws Exception {
      lenient().when(externalStorageService.listFiles("archive")).thenReturn(List.of(
         "name-1-20260101.zip", "name-2-20260102.zip", "name-3-20260103.zip"));

      service.pruneBackups("archive", 0);
      service.pruneBackups("archive", -1);

      verify(externalStorageService, never()).delete(anyString());
   }

   // [G6] only .zip files whose names contain "-" are counted and deleted
   @Test
   void pruneBackups_countsOnlyZipFilesWithAHyphen() throws Exception {
      when(externalStorageService.listFiles("archive")).thenReturn(List.of(
         "name-1-20260101.zip", "notes.zip", "name-2-20260102.txt", "name-3-20260103.zip"));

      service.pruneBackups("archive", 1);

      verify(externalStorageService, times(1)).delete(anyString());
      verify(externalStorageService).delete("archive/name-1-20260101.zip");
   }

   // [G6] pruning another folder must never list or delete anything under backup/
   @Test
   void pruneBackups_neverTouchesTheBackupFolder() throws Exception {
      when(externalStorageService.listFiles("archive"))
         .thenReturn(List.of("name-1-20260101.zip", "name-2-20260102.zip"));

      service.backupTo("name-7", target(1));

      verify(externalStorageService, never()).listFiles("backup");
      verify(externalStorageService, never()).delete(startsWith("backup"));
   }

   // [G7] the comparator must use Long.compare, not (int) (z1Time - z2Time): three years apart at
   // the same time of day, the difference is 3*10^10, and (int) 30_000_000_000L is negative
   @Test
   void pruneBackups_deletesTheOldestEvenWhenTimestampsAreYearsApart() throws Exception {
      when(externalStorageService.listFiles("archive")).thenReturn(List.of(
         "name-old-20230101000000.zip", "name-new-20260101000000.zip"));

      service.pruneBackups("archive", 1);

      verify(externalStorageService, times(1)).delete(anyString());
      verify(externalStorageService).delete("archive/name-old-20230101000000.zip");
      verify(externalStorageService, never()).delete("archive/name-new-20260101000000.zip");
   }

   // [G7] the delete key is joined with "/", never the host File.separator
   @Test
   void pruneBackups_deleteKeysUseForwardSlashRegardlessOfHostSeparator() throws Exception {
      when(externalStorageService.listFiles("archive")).thenReturn(List.of(
         "name-a-20261016100000.zip", "name-b-20261016110000.zip"));

      service.pruneBackups("archive", 1);

      verify(externalStorageService, times(1)).delete("archive/name-a-20261016100000.zip");
      verify(externalStorageService, times(1)).delete(anyString());
      verify(externalStorageService, never()).delete(contains("\\"));
   }

   // two backups of one name in the same second tie on the timestamp, and getAvailableFile()
   // names the later one x(1).zip, which storage lists before x.zip ("(" < ".")
   @Test
   void pruneBackups_sameSecondCopyIsNewerThanItsTwin() throws Exception {
      when(externalStorageService.listFiles("archive")).thenReturn(List.of(
         "name-t-20261016120000(1).zip", "name-t-20261016120000.zip"));

      service.pruneBackups("archive", 1);

      verify(externalStorageService, times(1)).delete("archive/name-t-20261016120000.zip");
      verify(externalStorageService, times(1)).delete(anyString());
   }

   // the copy number is compared numerically, so (10) is newer than (9) and (2)
   @Test
   void pruneBackups_copyNumbersCompareNumerically() throws Exception {
      when(externalStorageService.listFiles("archive")).thenReturn(List.of(
         "name-t-20261016120000(1).zip", "name-t-20261016120000(10).zip",
         "name-t-20261016120000(2).zip", "name-t-20261016120000(9).zip",
         "name-t-20261016120000.zip"));

      service.pruneBackups("archive", 1);

      verify(externalStorageService, times(4)).delete(anyString());
      verify(externalStorageService).delete("archive/name-t-20261016120000.zip");
      verify(externalStorageService).delete("archive/name-t-20261016120000(1).zip");
      verify(externalStorageService).delete("archive/name-t-20261016120000(2).zip");
      verify(externalStorageService).delete("archive/name-t-20261016120000(9).zip");
   }

   // a failed delete of one file is logged and the others are still deleted
   @Test
   void pruneBackups_continuesAfterAFailedDelete() throws Exception {
      when(externalStorageService.listFiles("archive")).thenReturn(List.of(
         "name-1-20260101.zip", "name-2-20260102.zip", "name-3-20260103.zip"));
      doThrow(new IOException("locked"))
         .when(externalStorageService).delete("archive/name-1-20260101.zip");

      service.pruneBackups("archive", 1);

      verify(externalStorageService).delete("archive/name-2-20260102.zip");
      verify(externalStorageService, times(2)).delete(anyString());
   }

   // [G8] a pruning failure must not discard a backup that was already durably written
   @Test
   void backupToPruningFailure_doesNotDiscardTheWrittenPath() throws Exception {
      when(externalStorageService.listFiles("archive"))
         .thenThrow(new RuntimeException("transient storage error"));

      BackupResult result = service.backupTo("name-9", target(5));

      assertNotNull(result.path());
      assertTrue(result.path().startsWith("archive"));
      assertFalse(result.status().contains("Failed"),
                  "a prune failure must not be reported as a backup failure");
      verify(externalStorageService).write(eq(result.path()), any(Path.class), isNull());
   }

   // [G8] a failure to read the count is guarded the same way
   @Test
   void backupToCountFailure_doesNotDiscardTheWrittenPath() throws Exception {
      BackupResult result = service.backupTo("name-9", new BackupTarget("archive", () -> {
         throw new IllegalStateException("no count");
      }));

      assertNotNull(result.path());
      assertFalse(result.status().contains("Failed"));
      verify(externalStorageService, never()).listFiles(anyString());
   }

   // [G8] the counterpart: the guard is scoped to pruning only, so a failure in the write itself
   // still fails the backup
   @Test
   void backupToWriteFailure_stillReportsFailure() throws Exception {
      doThrow(new IOException("disk full"))
         .when(externalStorageService).write(anyString(), any(Path.class), isNull());

      BackupResult result = service.backupTo("name-10", target(5));

      assertNull(result.path());
      assertTrue(result.status().contains("Failed"));
      verify(externalStorageService, never()).listFiles(anyString());
   }

   @Test
   void backupToRequiresATarget() {
      assertThrows(NullPointerException.class, () -> service.backupTo("data", null));
   }

   // [G10] listBackups lists the .zip files of the folder that start with the prefix
   @Test
   void listBackups_returnsOnlyTheZipFilesWithThePrefix() {
      when(externalStorageService.listFiles("archive")).thenReturn(List.of(
         "name-a-20260101120000.zip",
         "name-b-20260102120000.zip",
         "name-c-20260103120000.txt",
         "other-20260105120000.zip"));

      List<BackupFileInfo> actual = service.listBackups("archive", "name-");

      assertEquals(List.of(
         new BackupFileInfo("archive/name-a-20260101120000.zip", 20260101120000L),
         new BackupFileInfo("archive/name-b-20260102120000.zip", 20260102120000L)), actual);
   }

   // oldest first, independent of the listing order
   @Test
   void listBackups_ordersOldestFirst() {
      when(externalStorageService.listFiles("archive")).thenReturn(List.of(
         "name-2-20260103120000.zip",
         "name-2-20260101120000.zip",
         "name-2-20260102120000.zip"));

      List<BackupFileInfo> actual = service.listBackups("archive", "name-");

      assertEquals(List.of(20260101120000L, 20260102120000L, 20260103120000L),
                   actual.stream().map(BackupFileInfo::timestamp).toList());
   }

   // the "(n)" of getAvailableFile(), with one or more digits, does not hide the timestamp
   @Test
   void listBackups_parsesCollisionSuffixedTimestamps() {
      when(externalStorageService.listFiles("archive")).thenReturn(List.of(
         "name-1-20260101120000.zip",
         "name-1-20260101120000(1).zip",
         "name-1-20260101120000(10).zip"));

      List<BackupFileInfo> actual = service.listBackups("archive", "name-");

      assertEquals(3, actual.size());
      actual.forEach(f -> assertEquals(20260101120000L, f.timestamp()));
   }

   // same-second copies are listed x.zip, x(1).zip, x(2).zip, x(10).zip
   @Test
   void listBackups_ordersSameSecondCopiesByCopyNumber() {
      when(externalStorageService.listFiles("archive")).thenReturn(List.of(
         "name-1-20260101120000(1).zip",
         "name-1-20260101120000(10).zip",
         "name-1-20260101120000(2).zip",
         "name-1-20260101120000.zip"));

      List<BackupFileInfo> actual = service.listBackups("archive", "name-");

      assertEquals(List.of(
         "archive/name-1-20260101120000.zip",
         "archive/name-1-20260101120000(1).zip",
         "archive/name-1-20260101120000(2).zip",
         "archive/name-1-20260101120000(10).zip"),
         actual.stream().map(BackupFileInfo::path).toList());
   }

   @Test
   void listBackups_returnsEmptyListWhenFolderIsEmpty() {
      when(externalStorageService.listFiles("archive")).thenReturn(List.of());

      assertTrue(service.listBackups("archive", "name-").isEmpty());
   }

   // -------------------------------------------------------------------------
   // doBackup and the BackupTargetResolver
   // -------------------------------------------------------------------------

   // a request without extra properties never consults the resolver
   @Test
   void doBackupWithoutExtraPropertiesDoesNotConsultTheResolver() throws Exception {
      BackupTargetResolver resolver = mock(BackupTargetResolver.class);
      service.setTargetResolver(resolver);

      BackupResult result = service.doBackup(BackupDataModel.builder().dataspace("data").build());

      assertTrue(result.path().startsWith("backup/"));
      verifyNoInteractions(resolver);
   }

   // the folder chosen by the resolver from the extra properties is used, and pruned
   @Test
   void doBackupWritesToTheFolderChosenByTheResolver() throws Exception {
      BackupTarget archive = target(1);
      BackupTargetResolver resolver = mock(BackupTargetResolver.class);
      when(resolver.getTarget(Map.of("extra", true))).thenReturn(archive);
      service.setTargetResolver(resolver);
      when(externalStorageService.listFiles("archive"))
         .thenReturn(List.of("data-20260101000000.zip", "data-20260102000000.zip"));
      DataSpaceSettingsService spyService = spy(service);

      BackupResult result = spyService.doBackup(
         BackupDataModel.builder().dataspace("data").putExtensionProperties("extra", true).build());

      assertTrue(result.path().startsWith("archive/data-"));
      verify(externalStorageService).delete("archive/data-20260101000000.zip");
      verify(spyService, never()).deleteRedundantBackupFiles();
   }

   // a resolver that returns null keeps the default backup folder and its pruning
   @Test
   void doBackupUsesTheBackupFolderWhenTheResolverChoosesNone() throws Exception {
      service.setTargetResolver(properties -> null);
      DataSpaceSettingsService spyService = spy(service);
      doNothing().when(spyService).deleteRedundantBackupFiles();

      BackupResult result = spyService.doBackup(
         BackupDataModel.builder().dataspace("data").putExtensionProperties("extra", "x").build());

      assertTrue(result.path().startsWith("backup/data-"));
      verify(spyService, times(2)).deleteRedundantBackupFiles();
   }

   // without a resolver bean, every request goes to the default backup folder
   @Test
   void theDefaultResolverChoosesNoFolder() {
      assertNull(BackupTargetResolver.DEFAULT.getTarget(Map.of("extra", true)));
   }

   private static BackupTarget target(int keep) {
      return new BackupTarget("archive", () -> keep);
   }

   // the delete key of a backup, with either separator (#77159 changes it to "/")
   private static String backupKey(String name) {
      return argThat(key -> key != null && key.replace('\\', '/').equals("backup/" + name));
   }

   private void stubBackupCount(int count) {
      sreeEnvStatic.when(() -> SreeEnv.getProperty("asset.backup.count"))
         .thenReturn(String.valueOf(count));
   }

   private void stubZips(String... names) {
      when(externalStorageService.listFiles("backup")).thenReturn(List.of(names));
   }

}
