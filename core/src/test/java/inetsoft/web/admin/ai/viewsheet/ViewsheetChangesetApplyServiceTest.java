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
package inetsoft.web.admin.ai.viewsheet;

import inetsoft.web.admin.sheet.Sheet;
import inetsoft.web.admin.sheet.SheetList;
import inetsoft.web.admin.sheet.vs.ViewsheetService;
import inetsoft.web.admin.sheet.ws.WorksheetService;
import inetsoft.sree.internal.SUtil;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.asset.sync.DependenciesInfo;
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.uql.asset.sync.DependencyTool;
import inetsoft.util.MessageException;
import inetsoft.util.Tool;
import inetsoft.util.audit.AdminChangeRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.RecycleBin;
import inetsoft.web.RecycleUtils;
import inetsoft.sree.RepositoryEntry;
import inetsoft.web.admin.ai.AdminBackupService;
import inetsoft.web.admin.ai.AdminChangesetApplyService;
import inetsoft.web.admin.ai.ResolvedPlan;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;

import java.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 01-spec.md section 13. Uses a tiny in-memory fake ("the store", keyed the same way the real
 * server keys each unit) behind the mocked {@link ViewsheetService}/{@link
 * ViewsheetFolderService}, matching {@code former DataSourceChangesetApplyServiceTest}'s own precedent --
 * a fake that actually mutates gives each test's intent a direct assertion instead of a brittle
 * call-count derivation, and is essential here specifically because a successful viewsheet rename
 * changes the unit's own identifier (section 2/4/6), so a positional stub cannot express "the next
 * read must use the NEW id" the way a real, mutating fake naturally does.
 */
@Tag("core")
@ExtendWith(MockitoExtension.class)
class ViewsheetChangesetApplyServiceTest {
   @Mock private ViewsheetService viewsheetApiService;
   @Mock private ViewsheetFolderService folderService;
   @Mock private AssetRepository assetRepository;
   @Mock private AdminBackupService backupService;
   @Mock private WorksheetService worksheetApiService;
   @Mock private RecycleBin recycleBin;
   @Mock private Principal user;
   @Mock private OrganizationManager orgManager;
   private ViewsheetChangePlanService planService;
   private ViewsheetChangesetApplyService service;
   private MockedStatic<OrganizationManager> orgManagerStatic;
   private MockedStatic<DependencyTool> dependencyToolStatic;
   private MockedStatic<RecycleUtils> recycleUtilsStatic;
   @Mock private DependencyStorageService dependencyStorageService;
   private MockedStatic<DependencyStorageService> dependencyStorageServiceStatic;
   private MockedStatic<Tool> tool;
   private MockedStatic<SUtil> sutil;

   private static final String VS_ASSET_ID =
      new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                     "Examples/Census", null, "host-org").toIdentifier();

   /** Keyed by current assetId -- a rename removes the old key and adds a new one under the
    * (deterministic) new identifier, exactly like the real AssetRepository. */
   private final Map<String, Sheet> viewsheetStore = new LinkedHashMap<>();
   /** Keyed by {@code normalizedPath + "|" + ownerKey} -- {@code true} means the folder exists. */
   private final Map<String, Boolean> folderStore = new LinkedHashMap<>();
   /** Keyed by assetId, used only by the update-verb tests (bug #76669) -- no existing test
    * exercised the worksheet unit's find/list path before this. */
   private final Map<String, Sheet> worksheetStore = new LinkedHashMap<>();

   @BeforeEach void setUp() throws Exception {
      planService = new ViewsheetChangePlanService(
         viewsheetApiService, folderService, assetRepository, worksheetApiService);
      service = new ViewsheetChangesetApplyService(
         planService, viewsheetApiService, folderService, backupService, worksheetApiService,
         recycleBin);

      orgManagerStatic = mockStatic(OrganizationManager.class, withSettings().lenient());
      orgManagerStatic.when(OrganizationManager::getInstance).thenReturn(orgManager);
      lenient().when(orgManager.getCurrentOrgID()).thenReturn("host-org");

      // Bug #82281: a viewsheet delete asks the server's scheduled-task guard (resolve and apply);
      // default is "no task uses it"
      recycleUtilsStatic = mockStatic(RecycleUtils.class, withSettings().lenient());
      wireFakeRecycleBin();

      dependencyToolStatic = mockStatic(DependencyTool.class, withSettings().lenient());
      dependencyToolStatic.when(() -> DependencyTool.getDependencies(anyString()))
         .thenReturn(List.of());

      // Bug #76728: the apply-time delete advisory now bypasses DependencyTool.getDependencies and
      // calls DependencyStorageService directly (findDependenciesForAdvisory), so it needs its own
      // mock independent of dependencyToolStatic above -- default: no dependencies found.
      dependencyStorageServiceStatic = mockStatic(DependencyStorageService.class, withSettings().lenient());
      dependencyStorageServiceStatic.when(DependencyStorageService::getInstance)
         .thenReturn(dependencyStorageService);
      lenient().when(dependencyStorageService.getWithOrg(anyString(), anyString())).thenReturn(null);

      tool = mockStatic(Tool.class, withSettings().strictness(Strictness.LENIENT)
         .defaultAnswer(Answers.CALLS_REAL_METHODS));
      tool.when(() -> Tool.encryptPassword(anyString()))
         .thenAnswer(inv -> "TKN:" + inv.getArgument(0));
      tool.when(() -> Tool.decryptPassword(anyString()))
         .thenAnswer(inv -> {
            String s = inv.getArgument(0);

            if(!s.startsWith("TKN:")) {
               throw new IllegalArgumentException("not a token");
            }

            return s.substring(4);
         });

      lenient().when(backupService.backup(anyString())).thenReturn("backup-ref-1");

      // getFilteredWorksheets (used by findWorksheetById/findWorksheetByLocation) calls
      // SUtil.isDefaultVSGloballyVisible(user), which casts its Principal argument to XPrincipal --
      // the plain Principal mock above is not one, so left real this throws ClassCastException the
      // first time any worksheet-unit test resolves a worksheet. Defaulted static (returns false for
      // every method, including this one) avoids the cast entirely; only the worksheet update tests
      // below actually exercise this path today.
      sutil = mockStatic(SUtil.class, withSettings().lenient());

      worksheetStore.clear();
      lenient().when(worksheetApiService.getWorksheets(eq(user))).thenAnswer(inv -> {
         SheetList list = new SheetList();
         list.getSheets().addAll(worksheetStore.values());
         return list;
      });

      viewsheetStore.clear();
      viewsheetStore.put(VS_ASSET_ID,
         new Sheet(VS_ASSET_ID, "Examples/Census", "Examples/Census", true, null, null));
      folderStore.clear();

      lenient().when(viewsheetApiService.getViewsheets(eq(user))).thenAnswer(inv -> {
         SheetList list = new SheetList();
         list.getSheets().addAll(viewsheetStore.values());
         return list;
      });

      lenient().doAnswer(inv -> {
         String id = inv.getArgument(0);
         String path = inv.getArgument(1);
         boolean global = inv.getArgument(2);
         IdentityID owner = inv.getArgument(3);
         Sheet current = viewsheetStore.remove(id);

         if(current == null) {
            throw new IllegalStateException("no such viewsheet: " + id);
         }

         String orgId = AssetEntry.createAssetEntry(id).getOrgID();
         int scope = global ? AssetRepository.GLOBAL_SCOPE : AssetRepository.USER_SCOPE;
         AssetEntry newEntry =
            new AssetEntry(scope, AssetEntry.Type.VIEWSHEET, path, global ? null : owner, orgId);
         String newId = newEntry.toIdentifier();
         viewsheetStore.put(newId, new Sheet(newId, path, path, global, global ? null : owner, null));
         return null;
      }).when(viewsheetApiService)
        .renameViewsheet(anyString(), anyString(), anyBoolean(), any(), eq(user));

      lenient().doAnswer(inv -> {
         String id = inv.getArgument(0);
         viewsheetStore.remove(id);
         return null;
      }).when(viewsheetApiService).deleteViewsheet(anyString(), eq(user));

      lenient().doAnswer(inv -> {
         String parentFolder = inv.getArgument(0);
         String folderName = inv.getArgument(1);
         IdentityID owner = inv.getArgument(4);
         String fullPath = ViewsheetFolderService.computeFolderFullPath(parentFolder, folderName, owner);
         folderStore.put(folderKey(fullPath, owner), true);
         return null;
      }).when(viewsheetApiService).addFolder(any(), anyString(), any(), any(), any(), eq(user));

      // rollbackFolderDelete() still calls the original 4-arg addFolder overload (no
      // alias/description to restore -- Track A folder-delete rollback predates Track B).
      lenient().doAnswer(inv -> {
         String parentFolder = inv.getArgument(0);
         String folderName = inv.getArgument(1);
         IdentityID owner = inv.getArgument(2);
         String fullPath = ViewsheetFolderService.computeFolderFullPath(parentFolder, folderName, owner);
         folderStore.put(folderKey(fullPath, owner), true);
         return null;
      }).when(viewsheetApiService).addFolder(any(), anyString(), any(), eq(user));

      lenient().doAnswer(inv -> {
         String path = inv.getArgument(0);
         IdentityID owner = inv.getArgument(1);
         folderStore.remove(folderKey(path, owner));
         return null;
      }).when(viewsheetApiService).removeFolder(anyString(), any(), eq(user));

      lenient().doAnswer(inv -> {
         String oldPath = inv.getArgument(0);
         String newPath = inv.getArgument(1);
         IdentityID owner = inv.getArgument(2);
         folderStore.remove(folderKey(oldPath, owner));
         folderStore.put(folderKey(newPath, owner), true);
         return null;
      }).when(viewsheetApiService).renameFolder(anyString(), anyString(), any(), eq(user));

      lenient().when(folderService.getFolder(anyString(), any())).thenAnswer(inv -> {
         String path = inv.getArgument(0);
         IdentityID owner = inv.getArgument(1);
         boolean found = folderStore.getOrDefault(folderKey(path, owner), false);
         return new GetViewsheetFolderResult(
            found, path, ViewsheetFolderService.ownerKey(owner), null, null);
      });
   }

   /** Bug #82461: an in-memory Recycle Bin. A recycle removes the sheet from its store and (unless
    * {@code registerBinEntries} is off) records a bin entry the way RecycleBin.addEntry would; a
    * restore puts the sheet back. */
   private final List<RecycleBin.Entry> binEntries = new ArrayList<>();
   private final Map<String, Sheet> recycledSheets = new LinkedHashMap<>();
   private boolean registerBinEntries = true;

   private void wireFakeRecycleBin() {
      binEntries.clear();
      recycledSheets.clear();
      registerBinEntries = true;
      lenient().when(recycleBin.getEntries()).thenAnswer(inv -> new ArrayList<>(binEntries));
      lenient().when(recycleBin.getEntry(anyString())).thenAnswer(inv ->
         binEntries.stream().filter(e -> e.getPath().equals(inv.getArgument(0)))
            .findFirst().orElse(null));

      recycleUtilsStatic.when(() -> RecycleUtils.moveSheetToRecycleBin(
         any(AssetEntry.class), any(), any(), anyBoolean())).thenAnswer(inv -> {
            AssetEntry e = inv.getArgument(0);
            String id = e.toIdentifier();
            Sheet sheet = viewsheetStore.remove(id);

            if(sheet == null) {
               sheet = worksheetStore.remove(id);
            }

            if(sheet != null && registerBinEntries) {
               RecycleBin.Entry entry = new RecycleBin.Entry();
               entry.setPath("Recycle Bin/bin" + (binEntries.size() + 1));
               entry.setOriginalPath(e.getPath());
               entry.setName(e.getName());
               entry.setType(e.isViewsheet() ? RepositoryEntry.VIEWSHEET : RepositoryEntry.WORKSHEET);
               entry.setOriginalScope(e.getScope());
               entry.setOriginalUser(e.getUser());
               entry.setTimestamp(new java.util.Date());
               binEntries.add(entry);
               recycledSheets.put(entry.getPath(), sheet);
            }

            return null;
         });

      recycleUtilsStatic.when(() -> RecycleUtils.restoreSheet(
         any(RecycleBin.Entry.class), anyBoolean(), any(), any())).thenAnswer(inv -> {
            RecycleBin.Entry entry = inv.getArgument(0);
            Sheet sheet = recycledSheets.remove(entry.getPath());
            binEntries.remove(entry);

            if(sheet != null) {
               if(entry.getType() == RepositoryEntry.WORKSHEET) {
                  worksheetStore.put(sheet.getAsset(), sheet);
               }
               else {
                  viewsheetStore.put(sheet.getAsset(), sheet);
               }
            }

            return null;
         });
   }

   @AfterEach void tearDown() {
      orgManagerStatic.close();
      dependencyToolStatic.close();
      recycleUtilsStatic.close();
      dependencyStorageServiceStatic.close();
      tool.close();
      sutil.close();
   }

   // -------------------------------------------------------------------------
   // viewsheet rename
   // -------------------------------------------------------------------------

   @Test void appliesAViewsheetRenameAndReportsApplied() throws Exception {
      ViewsheetChangeRequest change = renameViewsheetChange(VS_ASSET_ID, "Examples/Census2", true, null);
      ViewsheetApplyRequest req = applyRequest("rename", false, change);

      var result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertFalse(viewsheetStore.containsKey(VS_ASSET_ID));
      assertTrue(viewsheetStore.values().stream()
         .anyMatch(s -> "Examples/Census2".equals(s.getPath())));
   }

   /** The single most important rollback-correctness case (section 4/6's own framing): a successful
    * rename changes the viewsheet's own asset identifier, so the compensating rename-back must
    * target the NEWLY-resolved identity, never the stale pre-apply assetId. Forced by making a
    * SECOND entry in the same plan throw during apply. */
   @Test void viewsheetRenameRollbackTargetsTheNewlyResolvedIdentityNotTheStaleOne() throws Exception {
      folderStore.put(folderKey("Examples/DoomedFolder", null), true);
      // A no-op (not a throw) that leaves the folder untouched -- verification then fails
      // because the folder is still present, exactly like former DataSourceChangesetApplyServiceTest's
      // own "silently no-ops rather than throws" precedent for forcing a verified: false outcome
      // (as opposed to the unknown-state-on-throw path, a structurally different failure class
      // covered separately below).
      doAnswer(inv -> null).when(viewsheetApiService)
         .removeFolder(eq("Examples/DoomedFolder"), isNull(), eq(user));

      ViewsheetChangeRequest rename = renameViewsheetChange(VS_ASSET_ID, "Examples/Census2", true, null);
      ViewsheetChangeRequest folderDelete = deleteFolderChange("Examples/DoomedFolder", null);
      ViewsheetApplyRequest req = applyRequest("mixed", false, rename, folderDelete);

      var result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      // The deterministic identifier for the original (path, global, owner) is VS_ASSET_ID again --
      // this only holds if rollback targeted the NEW post-rename id when calling renameViewsheet a
      // second time, not the stale one (which would no longer resolve in the store at all).
      assertTrue(viewsheetStore.containsKey(VS_ASSET_ID));
      assertEquals("Examples/Census", viewsheetStore.get(VS_ASSET_ID).getPath());
   }

   @Test void applyThrowsWhenViewsheetNotFoundAtApplyTime() throws Exception {
      viewsheetStore.remove(VS_ASSET_ID);
      // Bypass resolve()'s own preview-time existence check by hashing against a plan built before
      // removal, then removing the unit "concurrently" before apply proper runs its own re-resolve.
      ViewsheetChangeRequest change = renameViewsheetChange(VS_ASSET_ID, "Examples/Census2", true, null);

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> service.apply(applyRequest("rename", false, change), user));
      assertTrue(ex.getMessage().contains("assetId"));
   }

   // Bug #79898: the destination can become occupied after preview (or by an earlier rename in
   // the same plan), so apply must re-check and refuse before touching anything.
   @Test void applyRefusesViewsheetRenameWhenDestinationBecameOccupiedAfterPreview() throws Exception {
      ViewsheetChangeRequest change = renameViewsheetChange(VS_ASSET_ID, "Examples/Other", true, null);
      ViewsheetApplyRequest req = applyRequest("rename", false, change);
      when(viewsheetApiService.isRenameTargetTaken(
         eq(VS_ASSET_ID), eq("Examples/Other"), eq(true), any(), eq(user))).thenReturn(true);

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains(".newPath"));
      verify(viewsheetApiService, never()).renameViewsheet(any(), any(), anyBoolean(), any(), any());
      assertTrue(viewsheetStore.containsKey(VS_ASSET_ID));
   }

   // Bug #79898 / #80355: preview used to see a free destination for both renames and only the
   // apply-time check caught the second one, after the first had taken the path. The plan now
   // claims each rename's landing path, so the plan is refused up front and nothing is renamed.
   @Test void secondRenameToTheSameNewPathInOnePlanIsRefusedAtPlanTime() throws Exception {
      String otherId = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                      "Examples/Other", null, "host-org").toIdentifier();
      viewsheetStore.put(otherId,
         new Sheet(otherId, "Examples/Other", "Examples/Other", true, null, null));

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> applyRequest("rename two", false,
            renameViewsheetChange(VS_ASSET_ID, "Examples/Dest", true, null),
            renameViewsheetChange(otherId, "Examples/Dest", true, null)));
      assertTrue(ex.getMessage().contains("a path may appear once per submission"), ex.getMessage());
      verify(viewsheetApiService, never()).renameViewsheet(any(), any(), anyBoolean(), any(), any());
      assertEquals("Examples/Census", viewsheetStore.get(VS_ASSET_ID).getPath());
      assertEquals("Examples/Other", viewsheetStore.get(otherId).getPath());
   }

   // Bug #79898: the plan claims cannot see a collision created between preview and apply (here a
   // concurrent actor takes the second rename's destination); the apply-time target-free check is
   // the safety net, and the first rename must be undone.
   @Test void applyRollsBackFirstRenameWhenSecondDestinationBecomesTakenAfterPreview()
      throws Exception
   {
      String otherId = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
                                      "Examples/Other", null, "host-org").toIdentifier();
      viewsheetStore.put(otherId,
         new Sheet(otherId, "Examples/Other", "Examples/Other", true, null, null));
      lenient().when(viewsheetApiService.isRenameTargetTaken(
         anyString(), eq("Examples/Dest"), anyBoolean(), any(), eq(user))).thenReturn(false);
      lenient().when(viewsheetApiService.isRenameTargetTaken(
         anyString(), eq("Examples/Dest2"), anyBoolean(), any(), eq(user))).thenReturn(false);

      ViewsheetApplyRequest req = applyRequest("rename two", false,
         renameViewsheetChange(VS_ASSET_ID, "Examples/Dest", true, null),
         renameViewsheetChange(otherId, "Examples/Dest2", true, null));

      // Dest2 was free at preview and at apply's re-resolve (call 1); it is taken when the
      // apply-time guard runs right before the second rename (call 2 on).
      java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
      lenient().when(viewsheetApiService.isRenameTargetTaken(
         anyString(), eq("Examples/Dest2"), anyBoolean(), any(), eq(user)))
         .thenAnswer(inv -> calls.incrementAndGet() >= 2);

      var result = service.apply(req, user);
      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      assertEquals("Examples/Census", viewsheetStore.get(VS_ASSET_ID).getPath());
      assertEquals("Examples/Other", viewsheetStore.get(otherId).getPath());
      verify(viewsheetApiService, never()).renameViewsheet(
         eq(otherId), eq("Examples/Dest2"), anyBoolean(), any(), any());
   }

   @Test void applyRefusesWorksheetRenameWhenDestinationIsOccupied() throws Exception {
      String assetId = worksheetAssetId("Examples/Sales");
      worksheetStore.put(assetId,
         new Sheet(assetId, "Examples/Sales", "Examples/Sales", true, null, null));
      ViewsheetChangeRequest change = new ViewsheetChangeRequest();
      change.setUnitType(ViewsheetChangeRequest.UNIT_WORKSHEET);
      change.setVerb(ViewsheetChangeRequest.VERB_RENAME);
      change.setAssetId(assetId);
      change.setNewPath("Examples/Other");
      change.setGlobal(true);
      ViewsheetApplyRequest req = applyRequest("rename ws", false, change);
      when(worksheetApiService.isRenameTargetTaken(
         eq(assetId), eq("Examples/Other"), eq(true), any(), eq(user))).thenReturn(true);

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains(".newPath"));
      verify(worksheetApiService, never()).renameWorksheet(any(), any(), anyBoolean(), any(), any());
   }

   // -------------------------------------------------------------------------
   // viewsheet delete + section 0.2 dependency preflight re-run at apply time
   // -------------------------------------------------------------------------

   @Test void appliesAViewsheetDeleteAndReportsApplied() throws Exception {
      ViewsheetApplyRequest req = applyRequest("delete", true, deleteViewsheetChange(VS_ASSET_ID));

      var result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertFalse(viewsheetStore.containsKey(VS_ASSET_ID));
   }

   @Test void applyRefusesWhenADependencyWasAddedAfterPreviewButBeforeApply() throws Exception {
      ViewsheetChangeRequest change = deleteViewsheetChange(VS_ASSET_ID);
      ViewsheetApplyRequest req = applyRequest("delete", true, change);
      // Simulates a concurrent change adding a dependency between the original preview (whose hash
      // is embedded in `req`) and this apply call -- apply() re-resolves fresh, re-running section
      // 0.2's own preflight, so the addition is caught here too, not only at preview time. This
      // exercises ViewsheetChangePlanService's own findDependencies/DependencyTool path (still
      // unchanged by bug #76728's fix -- that fix only touches the apply-time advisory
      // construction, not this preview-layer re-resolve), so stub DependencyTool, not
      // DependencyStorageService.
      var dep = dependency("Examples/Census Query");
      dependencyToolStatic.when(() -> DependencyTool.getDependencies(anyString()))
         .thenReturn(List.of(dep));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains("force"));
      assertTrue(viewsheetStore.containsKey(VS_ASSET_ID), "delete must not have been attempted");
   }

   @Test void deleteAdvisoryNamesTheDependentsWhenForced() throws Exception {
      var dep = dependency("Examples/Census Query");
      stubDependencyLookup(List.of(dep));
      ViewsheetChangeRequest change = deleteViewsheetChange(VS_ASSET_ID);
      change.setForce(true);

      var result = service.apply(applyRequest("force delete", true, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertNotNull(result.results().get(0).advisory());
      assertTrue(result.results().get(0).advisory().contains("Census Query"));
   }

   /** Bug #76728: when the apply-time dependency lookup itself fails (as opposed to genuinely
    * finding zero dependents), the advisory must say so distinctly rather than silently reading the
    * same as "no dependents" (a null advisory). Uses {@code force: true} since, unchanged from
    * before this fix, a failed lookup is swallowed to an empty dependency array for the force-gate
    * itself (out of scope for this bug -- see 03b-fix-enterprise.md). */
   @Test void deleteAdvisoryDiffersWhenDependencyLookupFails() throws Exception {
      lenient().when(dependencyStorageService.getWithOrg(anyString(), anyString()))
         .thenThrow(new RuntimeException("storage unavailable"));
      ViewsheetChangeRequest change = deleteViewsheetChange(VS_ASSET_ID);
      change.setForce(true);

      var result = service.apply(applyRequest("force delete", true, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      String advisory = result.results().get(0).advisory();
      assertNotNull(advisory, "a failed lookup must not read the same as a confirmed-zero result");
      assertTrue(advisory.contains("dependency check failed"));
      assertFalse(advisory.contains("dependent asset(s)"),
         "must not claim a dependent count it never actually confirmed");
   }

   // -------------------------------------------------------------------------
   // Bug #82461: toRecycleBin on a viewsheet/worksheet delete
   // -------------------------------------------------------------------------

   private static ViewsheetChangeRequest recycleViewsheetChange(String assetId) {
      ViewsheetChangeRequest change = deleteViewsheetChange(assetId);
      change.setToRecycleBin(true);
      return change;
   }

   private ViewsheetChangeRequest recycleWorksheetChange(String assetId) {
      ViewsheetChangeRequest change = new ViewsheetChangeRequest();
      change.setUnitType(ViewsheetChangeRequest.UNIT_WORKSHEET);
      change.setVerb(ViewsheetChangeRequest.VERB_DELETE);
      change.setAssetId(assetId);
      change.setToRecycleBin(true);
      return change;
   }

   private String putWorksheet(String path) {
      String assetId = worksheetAssetId(path);
      worksheetStore.put(assetId, new Sheet(assetId, path, path, true, null, null));
      return assetId;
   }

   @Test void recycleDeleteOfAViewsheetMovesItToTheBinAndNeverHardDeletes() throws Exception {
      ViewsheetApplyRequest req = applyRequest("recycle", false, recycleViewsheetChange(VS_ASSET_ID));

      var result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status(),
         String.valueOf(result.results()));
      assertEquals(AdminChangeRecord.STATUS_VERIFIED, result.results().get(0).status());
      assertFalse(viewsheetStore.containsKey(VS_ASSET_ID));
      assertEquals(1, binEntries.size());
      assertEquals("Examples/Census", binEntries.get(0).getOriginalPath());
      assertEquals(RepositoryEntry.VIEWSHEET, binEntries.get(0).getType());
      assertTrue(result.results().get(0).after().contains(binEntries.get(0).getPath()),
         result.results().get(0).after());
      // force is always true to the util: the plan layer owns the dependents gate
      recycleUtilsStatic.verify(() -> RecycleUtils.moveSheetToRecycleBin(
         argThat((AssetEntry e) -> e != null && VS_ASSET_ID.equals(e.toIdentifier())),
         eq(user), eq(recycleBin), eq(true)));
      verify(viewsheetApiService, never()).deleteViewsheet(anyString(), any());
      verify(backupService).backup(anyString());
   }

   @Test void recycleDeleteOfAWorksheetMovesItToTheBinAndNeverHardDeletes() throws Exception {
      String wsId = putWorksheet("Examples/Sales");

      var result = service.apply(
         applyRequest("recycle ws", false, recycleWorksheetChange(wsId)), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertFalse(worksheetStore.containsKey(wsId));
      assertEquals(1, binEntries.size());
      assertEquals(RepositoryEntry.WORKSHEET, binEntries.get(0).getType());
      assertEquals("Examples/Sales", binEntries.get(0).getOriginalPath());
      verify(worksheetApiService, never()).deleteWorksheet(anyString(), any());
   }

   @Test void recycleOnlyPlanNeedsNoIrreversibleAckButStillNeedsAReviewOutcome() throws Exception {
      ViewsheetApplyRequest noAck =
         applyRequest("recycle", false, recycleViewsheetChange(VS_ASSET_ID));
      noAck.setReviewOutcome("  ");

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.apply(noAck, user));

      assertTrue(ex.getMessage().contains("reviewOutcome"), ex.getMessage());
      assertTrue(viewsheetStore.containsKey(VS_ASSET_ID));
   }

   @Test void aPlanMixingARecycleAndAPermanentDeleteStillNeedsTheAck() throws Exception {
      String wsId = putWorksheet("Examples/Sales");
      ViewsheetChangeRequest hardWorksheetDelete = new ViewsheetChangeRequest();
      hardWorksheetDelete.setUnitType(ViewsheetChangeRequest.UNIT_WORKSHEET);
      hardWorksheetDelete.setVerb(ViewsheetChangeRequest.VERB_DELETE);
      hardWorksheetDelete.setAssetId(wsId);
      ViewsheetApplyRequest req =
         applyRequest("mixed", false, recycleViewsheetChange(VS_ASSET_ID), hardWorksheetDelete);

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.apply(req, user));

      assertTrue(ex.getMessage().contains("acknowledgeIrreversibleDelete"), ex.getMessage());
      assertTrue(viewsheetStore.containsKey(VS_ASSET_ID), "nothing may have been applied");
      assertTrue(worksheetStore.containsKey(wsId));
   }

   @Test void flippingToRecycleBinAfterPreviewIsAHashConflict() throws Exception {
      ViewsheetApplyRequest req = applyRequest("recycle", false, deleteViewsheetChange(VS_ASSET_ID));
      req.setChanges(List.of(recycleViewsheetChange(VS_ASSET_ID)));

      assertThrows(AdminChangesetApplyService.PlanHashMismatchException.class,
         () -> service.apply(req, user));
      assertTrue(viewsheetStore.containsKey(VS_ASSET_ID));
   }

   /** The sheet left its original path but no bin entry exists (bug #78230 path, or addEntry
    * swallowed a storage failure): it must be reported as state changed, not as a clean rollback,
    * and must not promise a restore. */
   @Test void recycleThatLeavesNoBinEntryIsReportedAsStateChanged() throws Exception {
      registerBinEntries = false;

      var result = service.apply(
         applyRequest("recycle", false, recycleViewsheetChange(VS_ASSET_ID)), user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      assertEquals(AdminChangeRecord.STATUS_FAILED, result.results().get(0).status());
      String error = result.results().get(0).error();
      assertTrue(error.contains("not registered in the Recycle Bin"), error);
      assertTrue(error.contains("cannot restore it"), error);
      assertFalse(viewsheetStore.containsKey(VS_ASSET_ID));
   }

   @Test void aLaterFailingEntryRestoresTheRecycledViewsheet() throws Exception {
      // the folder create is a no-op, so its verification fails and the plan rolls back
      lenient().doAnswer(inv -> null).when(viewsheetApiService)
         .addFolder(any(), anyString(), any(), any(), any(), eq(user));
      ViewsheetApplyRequest req = applyRequest("recycle then fail", false,
         recycleViewsheetChange(VS_ASSET_ID), createFolderChange("Examples", "Nope", null));

      var result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      assertTrue(viewsheetStore.containsKey(VS_ASSET_ID), "the recycled sheet must be restored");
      assertTrue(binEntries.isEmpty());
      recycleUtilsStatic.verify(() -> RecycleUtils.restoreSheet(
         any(RecycleBin.Entry.class), eq(false), eq(user), eq(recycleBin)));
   }

   @Test void aRecycleRollbackThatDoesNotRestoreTheSheetIsRollbackFailed() throws Exception {
      lenient().doAnswer(inv -> null).when(viewsheetApiService)
         .addFolder(any(), anyString(), any(), any(), any(), eq(user));
      // restoreSheet returns without moving anything (the original path is taken)
      recycleUtilsStatic.when(() -> RecycleUtils.restoreSheet(
         any(RecycleBin.Entry.class), anyBoolean(), any(), any())).thenAnswer(inv -> null);
      ViewsheetApplyRequest req = applyRequest("recycle then fail", false,
         recycleViewsheetChange(VS_ASSET_ID), createFolderChange("Examples", "Nope", null));

      var result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      assertEquals(1, result.rollbackFailures().stream()
         .filter(f -> f.error().contains("did not restore the sheet")).count());
   }

   @Test void recycleOfADashboardAScheduledTaskStartedUsingAfterResolveIsRolledBackCleanly()
      throws Exception
   {
      java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
      recycleUtilsStatic.when(() -> RecycleUtils.checkScheduledTasks(any(AssetEntry.class)))
         .thenAnswer(inv -> {
            if(calls.incrementAndGet() >= 2) {
               throw new MessageException("used in the following scheduled task(s): [QA-V02-task]");
            }

            return null;
         });
      ViewsheetApplyRequest req = applyRequest("recycle", false, recycleViewsheetChange(VS_ASSET_ID));
      calls.set(0);

      var result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      assertTrue(binEntries.isEmpty());
      assertTrue(viewsheetStore.containsKey(VS_ASSET_ID));
   }

   @Test void recycleWithForceAdvisesTheDependentsAreRepointed() throws Exception {
      stubDependencyLookup(List.of(dependency("Examples/Census Query")));
      ViewsheetChangeRequest change = recycleViewsheetChange(VS_ASSET_ID);
      change.setForce(true);

      var result = service.apply(applyRequest("force recycle", false, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      String advisory = result.results().get(0).advisory();
      assertNotNull(advisory);
      assertTrue(advisory.contains("Census Query"), advisory);
      assertTrue(advisory.contains("Recycle Bin"), advisory);
   }

   @Test void recycleOfAUserScopeDashboardRecordsItsScopeAndOwner() throws Exception {
      IdentityID owner = new IdentityID("alice", "host-org");
      String userVsId = new AssetEntry(AssetRepository.USER_SCOPE, AssetEntry.Type.VIEWSHEET,
                                       "Mine/Board", owner, "host-org").toIdentifier();
      viewsheetStore.put(userVsId, new Sheet(userVsId, "Mine/Board", "Mine/Board", false, owner, null));

      var result = service.apply(
         applyRequest("recycle", false, recycleViewsheetChange(userVsId)), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertEquals(AssetRepository.USER_SCOPE, binEntries.get(0).getOriginalScope());
      assertEquals(owner, binEntries.get(0).getOriginalUser());
      assertEquals("Mine/Board", binEntries.get(0).getOriginalPath());
   }

   @Test void recycleWritesTheProductDeleteAuditRecordAHardDeleteWould() throws Exception {
      sutil.when(() -> SUtil.getUserName(any())).thenReturn("bob");
      ViewsheetApplyRequest req = applyRequest("recycle", false, recycleViewsheetChange(VS_ASSET_ID));
      Audit auditInstance = mock(Audit.class);
      List<List<?>> ctorArgs = new ArrayList<>();

      try(MockedStatic<Audit> audit = mockStatic(Audit.class);
          var records = mockConstruction(inetsoft.util.audit.ActionRecord.class,
                                         (mock, ctx) -> ctorArgs.add(ctx.arguments())))
      {
         audit.when(Audit::getInstance).thenReturn(auditInstance);
         var result = service.apply(req, user);

         assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
         assertEquals(1, records.constructed().size());
         assertEquals(inetsoft.util.audit.ActionRecord.ACTION_NAME_DELETE,
                      ctorArgs.get(0).get(1));
         // Bug #83295: the Dashboard/<path> form Composer writes, not the bare entry name.
         assertEquals("Dashboard/Examples/Census", ctorArgs.get(0).get(2));
         assertEquals(inetsoft.util.audit.ActionRecord.OBJECT_TYPE_DASHBOARD,
                      ctorArgs.get(0).get(3));
         var record = records.constructed().get(0);
         verify(record).setActionStatus(inetsoft.util.audit.ActionRecord.ACTION_STATUS_SUCCESS);
         verify(auditInstance).auditAction(record, user);
      }
   }

   private void stubDependencyLookup(List<AssetEntry> dependencies) throws Exception {
      DependenciesInfo info = new DependenciesInfo();
      info.setDependencies(new ArrayList<>(dependencies));
      lenient().when(dependencyStorageService.getWithOrg(anyString(), anyString())).thenReturn(info);
   }

   @Test void deleteIsNeverRolledBackWhenAnotherChangeInTheSamePlanFails() throws Exception {
      folderStore.put(folderKey("Examples/DoomedFolder", null), true);
      // A no-op (not a throw) that leaves the folder untouched -- verification then fails
      // because the folder is still present, exactly like former DataSourceChangesetApplyServiceTest's
      // own "silently no-ops rather than throws" precedent for forcing a verified: false outcome
      // (as opposed to the unknown-state-on-throw path, a structurally different failure class
      // covered separately below).
      doAnswer(inv -> null).when(viewsheetApiService)
         .removeFolder(eq("Examples/DoomedFolder"), isNull(), eq(user));

      ViewsheetChangeRequest delete = deleteViewsheetChange(VS_ASSET_ID);
      ViewsheetChangeRequest folderDelete = deleteFolderChange("Examples/DoomedFolder", null);
      ViewsheetApplyRequest req = applyRequest("mixed", true, delete, folderDelete);

      var result = service.apply(req, user);

      // The delete's own outcome is applied/failed, never individually rolled back -- the viewsheet
      // stays deleted even though the plan overall reports rolled-back for the OTHER entry.
      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      assertFalse(viewsheetStore.containsKey(VS_ASSET_ID));
      verify(viewsheetApiService, never()).renameViewsheet(any(), any(), anyBoolean(), any(), any());
   }

   // -------------------------------------------------------------------------
   // folder create / delete / rename -- apply + rollback
   // -------------------------------------------------------------------------

   @Test void appliesAFolderCreateAndReportsApplied() throws Exception {
      ViewsheetChangeRequest change = createFolderChange("Examples", "New Folder", null);

      var result = service.apply(applyRequest("create folder", false, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertTrue(folderStore.getOrDefault(folderKey("Examples/New Folder", null), false));
   }

   @Test void folderCreateRollbackRemovesTheCreatedFolder() throws Exception {
      folderStore.put(folderKey("Examples/DoomedFolder", null), true);
      // A no-op (not a throw) that leaves the folder untouched -- verification then fails
      // because the folder is still present, exactly like former DataSourceChangesetApplyServiceTest's
      // own "silently no-ops rather than throws" precedent for forcing a verified: false outcome
      // (as opposed to the unknown-state-on-throw path, a structurally different failure class
      // covered separately below).
      doAnswer(inv -> null).when(viewsheetApiService)
         .removeFolder(eq("Examples/DoomedFolder"), isNull(), eq(user));

      ViewsheetChangeRequest create = createFolderChange("Examples", "New Folder", null);
      ViewsheetChangeRequest doomedDelete = deleteFolderChange("Examples/DoomedFolder", null);
      var result = service.apply(applyRequest("mixed", false, create, doomedDelete), user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      assertFalse(folderStore.getOrDefault(folderKey("Examples/New Folder", null), false),
                 "rollback must remove the folder create just applied");
   }

   @Test void appliesAFolderDeleteAndReportsApplied() throws Exception {
      folderStore.put(folderKey("Examples/Old Folder", null), true);

      var result = service.apply(
         applyRequest("delete folder", false, deleteFolderChange("Examples/Old Folder", null)), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertFalse(folderStore.getOrDefault(folderKey("Examples/Old Folder", null), false));
   }

   // -------------------------------------------------------------------------
   // folder delete + bug #76469 content preflight, re-run at apply time
   // -------------------------------------------------------------------------

   @Test void applyThrowsWhenFolderDeleteIsNonEmptyAndForceFalse() throws Exception {
      folderStore.put(folderKey("Examples/Old Folder", null), true);
      ViewsheetChangeRequest change = deleteFolderChange("Examples/Old Folder", null);
      // Built while the folder still resolves as empty (default unstubbed getAllEntries), so
      // resolve() succeeds and a plan hash is obtained -- mirrors
      // applyRefusesWhenADependencyWasAddedAfterPreviewButBeforeApply's own precedent for why the
      // content-preflight check, not construction of `req` itself, must be what throws.
      ViewsheetApplyRequest req = applyRequest("delete folder", true, change);
      AssetEntry containedEntry = containedViewsheet("Examples/Old Folder/Census");
      when(assetRepository.getAllEntries(any(), any(), any(), any()))
         .thenReturn(new AssetEntry[]{ containedEntry });

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains("force"));
      assertTrue(folderStore.getOrDefault(folderKey("Examples/Old Folder", null), false),
                "delete must not have been attempted");
   }

   /** Even with {@code force: true} already set defensively (so the content preflight itself would
    * pass), a folder that gains content between preview and apply produces a DIFFERENT plan hash
    * (bug #76469's content count/list folds into the hash the same way section 0.2's dependency
    * list already does for viewsheet delete) -- the stale {@code planHash} embedded in `req` no
    * longer matches, so apply refuses via the pre-existing hash-staleness gate before ever reaching
    * {@code viewsheetApiService.removeFolder}. */
   @Test void applyThrowsStalePlanHashWhenContentWasAddedAfterPreviewButBeforeApply()
      throws Exception
   {
      folderStore.put(folderKey("Examples/Old Folder", null), true);
      ViewsheetChangeRequest change = deleteFolderChange("Examples/Old Folder", null);
      change.setForce(true);
      ViewsheetApplyRequest req = applyRequest("delete folder", true, change);
      // Simulates a concurrent save into the folder between preview (whose hash is embedded in
      // `req`, taken while the folder was still empty) and this apply call.
      AssetEntry containedEntry = containedViewsheet("Examples/Old Folder/Census");
      when(assetRepository.getAllEntries(any(), any(), any(), any()))
         .thenReturn(new AssetEntry[]{ containedEntry });

      assertThrows(AdminChangesetApplyService.PlanHashMismatchException.class,
                  () -> service.apply(req, user));
      assertTrue(folderStore.getOrDefault(folderKey("Examples/Old Folder", null), false),
                "delete must not have been attempted");
   }

   @Test void applyThrowsWhenFolderDeleteIsNonEmptyWithoutAcknowledgeIrreversibleDelete()
      throws Exception
   {
      folderStore.put(folderKey("Examples/Old Folder", null), true);
      AssetEntry containedEntry = containedViewsheet("Examples/Old Folder/Census");
      when(assetRepository.getAllEntries(any(), any(), any(), any()))
         .thenReturn(new AssetEntry[]{ containedEntry });
      ViewsheetChangeRequest change = deleteFolderChange("Examples/Old Folder", null);
      change.setForce(true);
      ViewsheetApplyRequest req = applyRequest("delete folder", false, change);

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains("acknowledgeIrreversibleDelete"));
      assertTrue(folderStore.getOrDefault(folderKey("Examples/Old Folder", null), false),
                "delete must not have been attempted before the gate check");
   }

   @Test void appliesANonEmptyFolderDeleteWhenForcedAndAcknowledged() throws Exception {
      folderStore.put(folderKey("Examples/Old Folder", null), true);
      AssetEntry containedEntry = containedViewsheet("Examples/Old Folder/Census");
      // The contents disappear together with the folder, as the real delete does; the post-delete
      // re-check must then see an empty folder.
      when(assetRepository.getAllEntries(any(), any(), any(), any())).thenAnswer(inv ->
         folderStore.getOrDefault(folderKey("Examples/Old Folder", null), false)
            ? new AssetEntry[]{ containedEntry } : new AssetEntry[0]);
      ViewsheetChangeRequest change = deleteFolderChange("Examples/Old Folder", null);
      change.setForce(true);

      var result = service.apply(applyRequest("delete folder", true, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertFalse(folderStore.getOrDefault(folderKey("Examples/Old Folder", null), false));
      assertNotNull(result.results().get(0).advisory());
      assertTrue(result.results().get(0).advisory().contains("Census"));
   }

   /** The label is gone but a contained item survived the delete: must not be reported verified. */
   @Test void folderDeleteIsNotVerifiedWhenContainedItemsRemain() throws Exception {
      folderStore.put(folderKey("Examples/Old Folder", null), true);
      AssetEntry containedEntry = containedViewsheet("Examples/Old Folder/Census");
      when(assetRepository.getAllEntries(any(), any(), any(), any()))
         .thenReturn(new AssetEntry[]{ containedEntry });
      ViewsheetChangeRequest change = deleteFolderChange("Examples/Old Folder", null);
      change.setForce(true);

      var result = service.apply(applyRequest("delete folder", true, change), user);

      assertNotEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
   }

   /** Section 0.4: folder delete's rollback is a COMPLETE inverse, unlike every prior area's own
    * partial-restore folder/chain/identity delete-rollbacks. */
   @Test void folderDeleteRollbackFullyRestoresTheFolder() throws Exception {
      folderStore.put(folderKey("Examples/Old Folder", null), true);
      folderStore.put(folderKey("Examples/DoomedFolder", null), true);
      // A no-op (not a throw) that leaves the folder untouched -- verification then fails
      // because the folder is still present, exactly like former DataSourceChangesetApplyServiceTest's
      // own "silently no-ops rather than throws" precedent for forcing a verified: false outcome
      // (as opposed to the unknown-state-on-throw path, a structurally different failure class
      // covered separately below).
      doAnswer(inv -> null).when(viewsheetApiService)
         .removeFolder(eq("Examples/DoomedFolder"), isNull(), eq(user));

      ViewsheetChangeRequest delete = deleteFolderChange("Examples/Old Folder", null);
      ViewsheetChangeRequest doomedDelete = deleteFolderChange("Examples/DoomedFolder", null);
      var result = service.apply(applyRequest("mixed", false, delete, doomedDelete), user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      assertTrue(folderStore.getOrDefault(folderKey("Examples/Old Folder", null), false),
                "rollback must fully restore the deleted folder");
   }

   @Test void appliesAFolderRenameAndReportsApplied() throws Exception {
      folderStore.put(folderKey("Examples/Old Folder", null), true);

      var result = service.apply(applyRequest("rename folder", false,
         renameFolderChange("Examples/Old Folder", "Examples/New Folder", null)), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      assertFalse(folderStore.getOrDefault(folderKey("Examples/Old Folder", null), false));
      assertTrue(folderStore.getOrDefault(folderKey("Examples/New Folder", null), false));
   }

   // Bug #80190: a destination taken after preview (or one the plan cannot see, e.g. a viewsheet)
   // must be refused BEFORE the mutating call; reaching renameFolder and failing there was
   // reported as a false "rollback-failed" (may be partially changed).
   @Test void folderRenameOntoOccupiedFolderIsACleanRefusalNotRollbackFailed() throws Exception {
      folderStore.put(folderKey("Examples/Old Folder", null), true);
      ViewsheetApplyRequest req = applyRequest("rename folder", false,
         renameFolderChange("Examples/Old Folder", "Examples/New Folder", null));
      // Destination appears between preview and apply.
      folderStore.put(folderKey("Examples/New Folder", null), true);

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains("\"Examples/New Folder\" already exists"), ex.getMessage());
      verify(viewsheetApiService, never()).renameFolder(anyString(), anyString(), any(), any());
      assertTrue(folderStore.getOrDefault(folderKey("Examples/Old Folder", null), false));
   }

   @Test void folderRenameOntoOccupiedViewsheetPathIsACleanRefusalNotRollbackFailed()
      throws Exception
   {
      folderStore.put(folderKey("Examples/Old Folder", null), true);
      ViewsheetApplyRequest req = applyRequest("rename folder", false,
         renameFolderChange("Examples/Old Folder", "Examples/New Folder", null));
      when(viewsheetApiService.isFolderRenameTargetTaken(eq("Examples/New Folder"), any()))
         .thenReturn(true);

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains("Examples/New Folder"), ex.getMessage());
      verify(viewsheetApiService, never()).renameFolder(anyString(), anyString(), any(), any());
   }

   @Test void folderCreateOntoOccupiedPathIsACleanRefusalNotRollbackFailed() throws Exception {
      ViewsheetApplyRequest req = applyRequest("create folder", false,
         createFolderChange("Examples", "New Folder", null));
      when(viewsheetApiService.isFolderCreateTargetTaken(eq("Examples/New Folder"), any()))
         .thenReturn(true);

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains("Examples/New Folder"), ex.getMessage());
      verify(viewsheetApiService, never()).addFolder(any(), anyString(), any(), any(), any(), any());
   }

   @Test void folderRenameRollbackSwapsBackToTheOriginalPath() throws Exception {
      folderStore.put(folderKey("Examples/Old Folder", null), true);
      folderStore.put(folderKey("Examples/DoomedFolder", null), true);
      // A no-op (not a throw) that leaves the folder untouched -- verification then fails
      // because the folder is still present, exactly like former DataSourceChangesetApplyServiceTest's
      // own "silently no-ops rather than throws" precedent for forcing a verified: false outcome
      // (as opposed to the unknown-state-on-throw path, a structurally different failure class
      // covered separately below).
      doAnswer(inv -> null).when(viewsheetApiService)
         .removeFolder(eq("Examples/DoomedFolder"), isNull(), eq(user));

      ViewsheetChangeRequest rename =
         renameFolderChange("Examples/Old Folder", "Examples/New Folder", null);
      ViewsheetChangeRequest doomedDelete = deleteFolderChange("Examples/DoomedFolder", null);
      var result = service.apply(applyRequest("mixed", false, rename, doomedDelete), user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      assertTrue(folderStore.getOrDefault(folderKey("Examples/Old Folder", null), false));
      assertFalse(folderStore.getOrDefault(folderKey("Examples/New Folder", null), false));
   }

   // -------------------------------------------------------------------------
   // viewsheet / worksheet / folder update -- alias/description clear-via-empty-string (bug #76669)
   // -------------------------------------------------------------------------

   @Test void appliesAViewsheetDescriptionUpdateAndReportsApplied() throws Exception {
      ViewsheetService.Metadata before =
         new ViewsheetService.Metadata("Existing Alias", "Existing description");
      ViewsheetService.Metadata after =
         new ViewsheetService.Metadata("Existing Alias", "New description");
      when(viewsheetApiService.getViewsheetMetadata(eq(VS_ASSET_ID), eq(user)))
         .thenReturn(before, before, before, after);

      ViewsheetChangeRequest change = updateViewsheetChange(VS_ASSET_ID, null, "New description");
      var result = service.apply(applyRequest("update viewsheet", false, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      verify(viewsheetApiService)
         .updateMetadata(VS_ASSET_ID, "Existing Alias", "New description", user);
      // a sheet update re-saves the whole sheet: the snapshot is still taken
      assertEquals("backup-ref-1", result.backupRef());
      verify(backupService).backup(anyString());
   }

   /** The direct regression test for bug #76669: clearing description via an explicit "" writes
    * mergedDescription = null (not the raw "") so it matches the genuinely-null reread the real
    * server produces (section 2's XML-attribute-collapse mechanism, confirmed by the refuter), and
    * `verified` reports true instead of misreporting a rollback. */
   @Test void clearingAViewsheetDescriptionWithAnEmptyStringVerifiesAppliedNotRolledBack()
      throws Exception
   {
      ViewsheetService.Metadata before =
         new ViewsheetService.Metadata("Existing Alias", "Existing description");
      ViewsheetService.Metadata after = new ViewsheetService.Metadata("Existing Alias", null);
      when(viewsheetApiService.getViewsheetMetadata(eq(VS_ASSET_ID), eq(user)))
         .thenReturn(before, before, before, after);

      ViewsheetChangeRequest change = updateViewsheetChange(VS_ASSET_ID, null, "");
      var result = service.apply(applyRequest("clear viewsheet description", false, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      verify(viewsheetApiService).updateMetadata(VS_ASSET_ID, "Existing Alias", null, user);
   }

   @Test void clearingAViewsheetAliasWithAnEmptyStringVerifiesAppliedNotRolledBack() throws Exception {
      ViewsheetService.Metadata before =
         new ViewsheetService.Metadata("Existing Alias", "Existing description");
      ViewsheetService.Metadata after = new ViewsheetService.Metadata(null, "Existing description");
      when(viewsheetApiService.getViewsheetMetadata(eq(VS_ASSET_ID), eq(user)))
         .thenReturn(before, before, before, after);

      ViewsheetChangeRequest change = updateViewsheetChange(VS_ASSET_ID, "", null);
      var result = service.apply(applyRequest("clear viewsheet alias", false, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      verify(viewsheetApiService).updateMetadata(VS_ASSET_ID, null, "Existing description", user);
   }

   /** Guards against a normalization bug wiping the field the caller never touched: only
    * description is set on the wire, so the caller's existing alias must survive unchanged into
    * the write call. */
   @Test void updatingOnlyViewsheetDescriptionLeavesTheExistingAliasUnchanged() throws Exception {
      ViewsheetService.Metadata before =
         new ViewsheetService.Metadata("Existing Alias", "Existing description");
      ViewsheetService.Metadata after =
         new ViewsheetService.Metadata("Existing Alias", "New description");
      when(viewsheetApiService.getViewsheetMetadata(eq(VS_ASSET_ID), eq(user)))
         .thenReturn(before, before, before, after);

      ViewsheetChangeRequest change = updateViewsheetChange(VS_ASSET_ID, null, "New description");
      service.apply(applyRequest("update viewsheet", false, change), user);

      verify(viewsheetApiService)
         .updateMetadata(VS_ASSET_ID, "Existing Alias", "New description", user);
   }

   @Test void appliesAWorksheetDescriptionUpdateAndReportsApplied() throws Exception {
      String assetId = worksheetAssetId("Examples/Sales");
      worksheetStore.put(assetId,
         new Sheet(assetId, "Examples/Sales", "Examples/Sales", true, null, null));
      WorksheetService.Metadata before =
         new WorksheetService.Metadata("Existing Alias", "Existing description");
      WorksheetService.Metadata after =
         new WorksheetService.Metadata("Existing Alias", "New description");
      when(worksheetApiService.getWorksheetSettingsMetadata(eq(assetId), eq(user)))
         .thenReturn(before, before, before, after);

      ViewsheetChangeRequest change = updateWorksheetChange(assetId, null, "New description");
      var result = service.apply(applyRequest("update worksheet", false, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      verify(worksheetApiService)
         .updateMetadata(assetId, "Existing Alias", "New description", user);
   }

   /** Direct regression test for bug #76669, worksheet unit -- same merge/compare normalization
    * fix, applied for consistency even though section 3b's separate (out-of-scope) AssetEntry
    * defect currently masks this live for real worksheet metadata reads. */
   @Test void clearingAWorksheetDescriptionWithAnEmptyStringVerifiesAppliedNotRolledBack()
      throws Exception
   {
      String assetId = worksheetAssetId("Examples/Sales");
      worksheetStore.put(assetId,
         new Sheet(assetId, "Examples/Sales", "Examples/Sales", true, null, null));
      WorksheetService.Metadata before =
         new WorksheetService.Metadata("Existing Alias", "Existing description");
      WorksheetService.Metadata after = new WorksheetService.Metadata("Existing Alias", null);
      when(worksheetApiService.getWorksheetSettingsMetadata(eq(assetId), eq(user)))
         .thenReturn(before, before, before, after);

      ViewsheetChangeRequest change = updateWorksheetChange(assetId, null, "");
      var result = service.apply(applyRequest("clear worksheet description", false, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      verify(worksheetApiService).updateMetadata(assetId, "Existing Alias", null, user);
   }

   @Test void clearingAWorksheetAliasWithAnEmptyStringVerifiesAppliedNotRolledBack() throws Exception {
      String assetId = worksheetAssetId("Examples/Sales");
      worksheetStore.put(assetId,
         new Sheet(assetId, "Examples/Sales", "Examples/Sales", true, null, null));
      WorksheetService.Metadata before =
         new WorksheetService.Metadata("Existing Alias", "Existing description");
      WorksheetService.Metadata after =
         new WorksheetService.Metadata(null, "Existing description");
      when(worksheetApiService.getWorksheetSettingsMetadata(eq(assetId), eq(user)))
         .thenReturn(before, before, before, after);

      ViewsheetChangeRequest change = updateWorksheetChange(assetId, "", null);
      var result = service.apply(applyRequest("clear worksheet alias", false, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      verify(worksheetApiService).updateMetadata(assetId, null, "Existing description", user);
   }

   @Test void updatingOnlyWorksheetDescriptionLeavesTheExistingAliasUnchanged() throws Exception {
      String assetId = worksheetAssetId("Examples/Sales");
      worksheetStore.put(assetId,
         new Sheet(assetId, "Examples/Sales", "Examples/Sales", true, null, null));
      WorksheetService.Metadata before =
         new WorksheetService.Metadata("Existing Alias", "Existing description");
      WorksheetService.Metadata after =
         new WorksheetService.Metadata("Existing Alias", "New description");
      when(worksheetApiService.getWorksheetSettingsMetadata(eq(assetId), eq(user)))
         .thenReturn(before, before, before, after);

      ViewsheetChangeRequest change = updateWorksheetChange(assetId, null, "New description");
      service.apply(applyRequest("update worksheet", false, change), user);

      verify(worksheetApiService)
         .updateMetadata(assetId, "Existing Alias", "New description", user);
   }

   @Test void appliesAFolderDescriptionUpdateAndReportsApplied() throws Exception {
      GetViewsheetFolderResult before = new GetViewsheetFolderResult(
         true, "Examples/Old Folder", null, "Existing Alias", "Existing description");
      GetViewsheetFolderResult after = new GetViewsheetFolderResult(
         true, "Examples/Old Folder", null, "Existing Alias", "New description");
      when(folderService.getFolder(eq("Examples/Old Folder"), isNull()))
         .thenReturn(before, before, before, after);

      ViewsheetChangeRequest change =
         updateFolderChange("Examples/Old Folder", null, null, "New description");
      var result = service.apply(applyRequest("update folder", false, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      verify(folderService).updateFolderMetadata(
         "Examples/Old Folder", null, "Existing Alias", "New description", user);
      // Bug #81072: a folder update has an exact undo, so no snapshot is taken
      assertNull(result.backupRef());
      verify(backupService, never()).backup(anyString());
   }

   /** Direct regression test for bug #76669, folder unit -- applied for consistency even though the
    * refuter traced the folder registry read to be a same-process cache hit (never reproduces the
    * symptom live), per section 3a. */
   @Test void clearingAFolderDescriptionWithAnEmptyStringVerifiesAppliedNotRolledBack()
      throws Exception
   {
      GetViewsheetFolderResult before = new GetViewsheetFolderResult(
         true, "Examples/Old Folder", null, "Existing Alias", "Existing description");
      GetViewsheetFolderResult after = new GetViewsheetFolderResult(
         true, "Examples/Old Folder", null, "Existing Alias", null);
      when(folderService.getFolder(eq("Examples/Old Folder"), isNull()))
         .thenReturn(before, before, before, after);

      ViewsheetChangeRequest change = updateFolderChange("Examples/Old Folder", null, null, "");
      var result = service.apply(applyRequest("clear folder description", false, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      verify(folderService).updateFolderMetadata(
         "Examples/Old Folder", null, "Existing Alias", null, user);
   }

   @Test void clearingAFolderAliasWithAnEmptyStringVerifiesAppliedNotRolledBack() throws Exception {
      GetViewsheetFolderResult before = new GetViewsheetFolderResult(
         true, "Examples/Old Folder", null, "Existing Alias", "Existing description");
      GetViewsheetFolderResult after = new GetViewsheetFolderResult(
         true, "Examples/Old Folder", null, null, "Existing description");
      when(folderService.getFolder(eq("Examples/Old Folder"), isNull()))
         .thenReturn(before, before, before, after);

      ViewsheetChangeRequest change = updateFolderChange("Examples/Old Folder", null, "", null);
      var result = service.apply(applyRequest("clear folder alias", false, change), user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      verify(folderService).updateFolderMetadata(
         "Examples/Old Folder", null, null, "Existing description", user);
   }

   @Test void updatingOnlyFolderDescriptionLeavesTheExistingAliasUnchanged() throws Exception {
      GetViewsheetFolderResult before = new GetViewsheetFolderResult(
         true, "Examples/Old Folder", null, "Existing Alias", "Existing description");
      GetViewsheetFolderResult after = new GetViewsheetFolderResult(
         true, "Examples/Old Folder", null, "Existing Alias", "New description");
      when(folderService.getFolder(eq("Examples/Old Folder"), isNull()))
         .thenReturn(before, before, before, after);

      ViewsheetChangeRequest change =
         updateFolderChange("Examples/Old Folder", null, null, "New description");
      service.apply(applyRequest("update folder", false, change), user);

      verify(folderService).updateFolderMetadata(
         "Examples/Old Folder", null, "Existing Alias", "New description", user);
   }

   // -------------------------------------------------------------------------
   // gates, including 03-reconcile.md's per-verb-varying signoff at the apply layer
   // -------------------------------------------------------------------------

   @Test void applyThrowsOnStalePlanHash() throws Exception {
      ViewsheetApplyRequest req =
         applyRequest("rename", false, renameViewsheetChange(VS_ASSET_ID, "Examples/Census2", true, null));
      req.setPlanHash("stale-hash");

      assertThrows(AdminChangesetApplyService.PlanHashMismatchException.class,
                  () -> service.apply(req, user));
      verify(viewsheetApiService, never()).renameViewsheet(any(), any(), anyBoolean(), any(), any());
   }

   @Test void applyThrowsTaskTokenMismatchOnMissingToken() throws Exception {
      ViewsheetApplyRequest req =
         applyRequest("rename", false, renameViewsheetChange(VS_ASSET_ID, "Examples/Census2", true, null));
      req.setTaskToken(null);

      AdminChangesetApplyService.TaskTokenMismatchException ex = assertThrows(
         AdminChangesetApplyService.TaskTokenMismatchException.class,
         () -> service.apply(req, user));
      assertTrue(ex.getMessage().startsWith("taskToken:"));
      assertNotNull(ex.current());
      verify(viewsheetApiService, never()).renameViewsheet(any(), any(), anyBoolean(), any(), any());
   }

   @Test void applyThrowsTaskTokenMismatchOnBlankToken() throws Exception {
      ViewsheetApplyRequest req =
         applyRequest("rename", false, renameViewsheetChange(VS_ASSET_ID, "Examples/Census2", true, null));
      req.setTaskToken("   ");

      assertThrows(AdminChangesetApplyService.TaskTokenMismatchException.class,
                  () -> service.apply(req, user));
   }

   @Test void applyThrowsTaskTokenMismatchOnTokenIssuedForADifferentPlanHash() throws Exception {
      ViewsheetApplyRequest req =
         applyRequest("rename", false, renameViewsheetChange(VS_ASSET_ID, "Examples/Census2", true, null));
      ViewsheetApplyRequest otherPlan = applyRequest("rename",
         false, renameViewsheetChange(VS_ASSET_ID, "Examples/Census3", true, null));
      req.setTaskToken(otherPlan.getTaskToken());

      assertThrows(AdminChangesetApplyService.TaskTokenMismatchException.class,
                  () -> service.apply(req, user));
      verify(viewsheetApiService, never()).renameViewsheet(any(), any(), anyBoolean(), any(), any());
   }

   @Test void applyThrowsWhenReviewOutcomeMissingAndPlanContainsAViewsheetVerb() throws Exception {
      ViewsheetApplyRequest req =
         applyRequest("rename", false, renameViewsheetChange(VS_ASSET_ID, "Examples/Census2", true, null));
      req.setReviewOutcome(null);

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains("reviewOutcome"));
   }

   /** 03-reconcile.md's own required extra scrutiny: a folder-only plan must NOT require
    * reviewOutcome at all, end to end through {@code apply} -- not just at {@code resolve}. */
   @Test void applyDoesNotRequireReviewOutcomeForAFolderOnlyPlan() throws Exception {
      ViewsheetChangeRequest change = createFolderChange("Examples", "New Folder", null);
      ViewsheetApplyRequest req = applyRequest("create folder", false, change);
      req.setReviewOutcome(null);

      var result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
   }

   @Test void applyThrowsWhenViewsheetDeleteWithoutAcknowledgeIrreversibleDelete() throws Exception {
      ViewsheetApplyRequest req = applyRequest("delete", false, deleteViewsheetChange(VS_ASSET_ID));

      IllegalArgumentException ex =
         assertThrows(IllegalArgumentException.class, () -> service.apply(req, user));
      assertTrue(ex.getMessage().contains("acknowledgeIrreversibleDelete"));
      assertTrue(viewsheetStore.containsKey(VS_ASSET_ID),
                "delete must not have been attempted before the gate check");
   }

   @Test void applyDoesNotRequireAcknowledgeIrreversibleDeleteForAFolderDelete() throws Exception {
      folderStore.put(folderKey("Examples/Old Folder", null), true);
      ViewsheetApplyRequest req =
         applyRequest("delete folder", false, deleteFolderChange("Examples/Old Folder", null));

      var result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
   }

   // -------------------------------------------------------------------------
   // rollback-failed
   // -------------------------------------------------------------------------

   @Test void throwMidApplyIsReportedAsUnknownStateAndRollbackFailed() throws Exception {
      doThrow(new IllegalStateException("boom")).when(viewsheetApiService)
         .renameViewsheet(eq(VS_ASSET_ID), anyString(), anyBoolean(), any(), eq(user));

      ViewsheetApplyRequest req =
         applyRequest("rename", false, renameViewsheetChange(VS_ASSET_ID, "Examples/Census2", true, null));

      var result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      assertEquals(1, result.rollbackFailures().size());
      assertTrue(result.rollbackFailures().get(0).property().startsWith("viewsheet:"));
   }

   /** Bug #79897: the rename call returns normally but the asset is no longer visible to the
    * caller-scoped verification lookup (it moved into a tree the caller cannot list). Nothing was
    * recorded to undo, so reporting rolled-back would claim an undo that never happened. */
   @Test void viewsheetRenameThatCannotBeVerifiedIsRollbackFailedNotRolledBack() throws Exception {
      tool.when(Tool::getHost).thenReturn("test-host");
      doAnswer(inv -> {
         viewsheetStore.remove((String) inv.getArgument(0));
         return null;
      }).when(viewsheetApiService)
        .renameViewsheet(eq(VS_ASSET_ID), anyString(), anyBoolean(), any(), eq(user));
      ViewsheetApplyRequest req = applyRequest("rename", false,
         renameViewsheetChange(VS_ASSET_ID, "Examples/Census2", true, null));
      Audit auditInstance = mock(Audit.class);

      ViewsheetApplyResult result;

      try(MockedStatic<Audit> audit = mockStatic(Audit.class)) {
         audit.when(Audit::getInstance).thenReturn(auditInstance);
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      assertEquals(1, result.results().size());
      assertEquals("viewsheet:" + VS_ASSET_ID, result.results().get(0).property());
      assertEquals(AdminChangeRecord.STATUS_FAILED, result.results().get(0).status());
      assertEquals(1, result.rollbackFailures().size());
      assertEquals("viewsheet:" + VS_ASSET_ID, result.rollbackFailures().get(0).property());
      ArgumentCaptor<AdminChangeRecord> captor = ArgumentCaptor.forClass(AdminChangeRecord.class);
      verify(auditInstance).auditAdminChange(captor.capture(), eq(user));
      assertEquals(AdminChangeRecord.STATUS_FAILED, captor.getValue().getStatus());
   }

   @Test void worksheetRenameThatCannotBeVerifiedIsRollbackFailedNotRolledBack() throws Exception {
      tool.when(Tool::getHost).thenReturn("test-host");
      String assetId = worksheetAssetId("Examples/Sales");
      worksheetStore.put(assetId,
         new Sheet(assetId, "Examples/Sales", "Examples/Sales", true, null, null));
      doAnswer(inv -> {
         worksheetStore.remove((String) inv.getArgument(0));
         return null;
      }).when(worksheetApiService)
        .renameWorksheet(eq(assetId), anyString(), anyBoolean(), any(), eq(user));
      ViewsheetChangeRequest change = new ViewsheetChangeRequest();
      change.setUnitType(ViewsheetChangeRequest.UNIT_WORKSHEET);
      change.setVerb(ViewsheetChangeRequest.VERB_RENAME);
      change.setAssetId(assetId);
      change.setNewPath("Examples/Sales2");
      change.setGlobal(true);
      ViewsheetApplyRequest req = applyRequest("rename worksheet", false, change);
      Audit auditInstance = mock(Audit.class);

      ViewsheetApplyResult result;

      try(MockedStatic<Audit> audit = mockStatic(Audit.class)) {
         audit.when(Audit::getInstance).thenReturn(auditInstance);
         result = service.apply(req, user);
      }

      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      assertEquals(1, result.results().size());
      assertEquals(AdminChangeRecord.STATUS_FAILED, result.results().get(0).status());
      assertEquals(1, result.rollbackFailures().size());
      assertEquals("worksheet:" + assetId, result.rollbackFailures().get(0).property());
      ArgumentCaptor<AdminChangeRecord> captor = ArgumentCaptor.forClass(AdminChangeRecord.class);
      verify(auditInstance).auditAdminChange(captor.capture(), eq(user));
      assertEquals(AdminChangeRecord.STATUS_FAILED, captor.getValue().getStatus());
   }

   /** Bug #76856: a throw carrying no verifiable evidence for ITS OWN item was forcing
    * STATUS_ROLLBACK_FAILED unconditionally, even when that item's own mutating call was never
    * entered and every other entry in the plan rolled back cleanly. Reproduced here via a second
    * item's target vanishing "concurrently" (simulated as a side effect of the first item's own
    * mutating call) between apply()'s own resolve() re-check and the delete's own pre-mutation
    * current == null check -- the second item's own deleteViewsheet call is never reached. */
   @Test void preMutationThrowOnDeleteDoesNotForceRollbackFailedWhenNothingWasMutated()
      throws Exception
   {
      String secondVsId = new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET,
         "Examples/Second", null, "host-org").toIdentifier();
      viewsheetStore.put(secondVsId,
         new Sheet(secondVsId, "Examples/Second", "Examples/Second", true, null, null));

      doAnswer(inv -> {
         String parentFolder = inv.getArgument(0);
         String folderName = inv.getArgument(1);
         IdentityID owner = inv.getArgument(4);
         String fullPath = ViewsheetFolderService.computeFolderFullPath(parentFolder, folderName, owner);
         folderStore.put(folderKey(fullPath, owner), true);
         viewsheetStore.remove(secondVsId);
         return null;
      }).when(viewsheetApiService).addFolder(any(), anyString(), any(), any(), any(), eq(user));

      ViewsheetChangeRequest create = createFolderChange("Examples", "New Folder", null);
      ViewsheetChangeRequest delete = deleteViewsheetChange(secondVsId);
      ViewsheetApplyRequest req = applyRequest("mixed", true, create, delete);

      var result = service.apply(req, user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      verify(viewsheetApiService, never()).deleteViewsheet(eq(secondVsId), eq(user));
      assertFalse(folderStore.getOrDefault(folderKey("Examples/New Folder", null), false),
         "item A's folder create must have rolled back cleanly");
   }

   /** Bug #82281: a task starts using the dashboard AFTER apply's own re-resolve (which already
    * asks the server's guard) but before the delete call. The server would refuse before writing
    * anything, so the refusal must be a clean rolled-back with no rollback failure, and the
    * delete call must never be made. */
   @Test void deleteRefusedByAScheduledTaskThatAppearedAfterResolveIsRolledBackNotRollbackFailed()
      throws Exception
   {
      java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
      recycleUtilsStatic.when(() -> RecycleUtils.checkScheduledTasks(any(AssetEntry.class)))
         .thenAnswer(inv -> {
            // 1st call: resolve (no task yet); 2nd call: applyViewsheetDelete (task now exists)
            if(calls.incrementAndGet() >= 2) {
               throw new MessageException("Dashboard \"Census\" is used in the following " +
                  "scheduled task(s): [QA-V02-task]. You must remove it from the scheduled " +
                  "task(s) first.");
            }

            return null;
         });
      ViewsheetChangeRequest change = deleteViewsheetChange(VS_ASSET_ID);
      change.setForce(true);
      // applyRequest() resolves once itself to obtain the plan hash; count only apply()'s own calls
      ViewsheetApplyRequest req = applyRequest("delete", true, change);
      calls.set(0);

      var result = service.apply(req, user);

      assertEquals(2, calls.get(), "resolve and applyViewsheetDelete must each ask the guard");
      assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      assertTrue(result.rollbackFailures() == null || result.rollbackFailures().isEmpty(),
         "nothing was entered, so there is no unknown state: " + result.rollbackFailures());
      assertEquals(1, result.results().size());
      assertEquals(AdminChangeRecord.STATUS_FAILED, result.results().get(0).status());
      assertTrue(result.results().get(0).error().contains("QA-V02-task"),
         result.results().get(0).error());
      verify(viewsheetApiService, never()).deleteViewsheet(anyString(), eq(user));
      assertTrue(viewsheetStore.containsKey(VS_ASSET_ID));
   }

   /** Bug #82281: a task that already uses the dashboard when apply re-resolves is refused there,
    * before the whole-storage snapshot and before any delete call. */
   @Test void deleteOfADashboardAScheduledTaskUsesIsRefusedBeforeTheSnapshot() throws Exception {
      recycleUtilsStatic.when(() -> RecycleUtils.checkScheduledTasks(any(AssetEntry.class)))
         .thenThrow(new MessageException("used in the following scheduled task(s): [QA-V02-task]"));
      ViewsheetChangeRequest change = deleteViewsheetChange(VS_ASSET_ID);
      change.setForce(true);

      IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
         () -> service.apply(applyRequest("delete", true, change), user));

      assertTrue(ex.getMessage().contains("QA-V02-task"), ex.getMessage());
      verify(backupService, never()).backup(anyString());
      verify(viewsheetApiService, never()).deleteViewsheet(anyString(), eq(user));
      assertTrue(viewsheetStore.containsKey(VS_ASSET_ID));
   }

   /** Bug #82281 control: a throw from the delete call itself, AFTER the mutation flag, is still
    * "state unknown" / rollback-failed -- the fix moved the known refusal in front of the flag, it
    * did not make post-flag throws look clean. */
   @Test void throwFromTheDeleteCallAfterTheFlagIsStillRollbackFailed() throws Exception {
      doThrow(new MessageException("boom after the flag")).when(viewsheetApiService)
         .deleteViewsheet(eq(VS_ASSET_ID), eq(user));

      var result = service.apply(
         applyRequest("delete", true, deleteViewsheetChange(VS_ASSET_ID)), user);

      assertEquals(AdminChangesetApplyService.STATUS_ROLLBACK_FAILED, result.status());
      assertEquals(1, result.rollbackFailures().size());
      assertTrue(result.rollbackFailures().get(0).error().contains("state unknown"),
         result.rollbackFailures().get(0).error());
   }

   // -------------------------------------------------------------------------
   // taskToken audit-pinning: the audit record must carry the PREVIEWED task narrative, never the
   // apply call's own (possibly diverged) task field -- covers both source-read points (the main
   // apply pass's applyOne(...) call and the rollback pass's rollback(...) call), and both unit
   // types (viewsheet verb, folder verb) even though the fix only needed to touch two call sites.
   // -------------------------------------------------------------------------

   @Test void auditsThePreviewedTaskNarrativeEvenWhenApplyTaskDiffersForAViewsheetVerb()
      throws Exception
   {
      tool.when(Tool::getHost).thenReturn("test-host");
      ViewsheetApplyRequest req = applyRequestWithDivergentApplyTask(
         "reviewed: rename census", "totally different apply-time text", false,
         renameViewsheetChange(VS_ASSET_ID, "Examples/Census2", true, null));
      Audit auditInstance = mock(Audit.class);

      try(MockedStatic<Audit> audit = mockStatic(Audit.class)) {
         audit.when(Audit::getInstance).thenReturn(auditInstance);
         var result = service.apply(req, user);

         assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      }

      ArgumentCaptor<AdminChangeRecord> captor = ArgumentCaptor.forClass(AdminChangeRecord.class);
      verify(auditInstance).auditAdminChange(captor.capture(), eq(user));
      assertEquals("reviewed: rename census", captor.getValue().getTaskDescription());
   }

   @Test void auditsThePreviewedTaskNarrativeEvenWhenApplyTaskDiffersForAFolderVerb()
      throws Exception
   {
      tool.when(Tool::getHost).thenReturn("test-host");
      ViewsheetApplyRequest req = applyRequestWithDivergentApplyTask(
         "reviewed: create folder", "totally different apply-time text", false,
         createFolderChange("Examples", "New Folder", null));
      Audit auditInstance = mock(Audit.class);

      try(MockedStatic<Audit> audit = mockStatic(Audit.class)) {
         audit.when(Audit::getInstance).thenReturn(auditInstance);
         var result = service.apply(req, user);

         assertEquals(AdminChangesetApplyService.STATUS_APPLIED, result.status());
      }

      ArgumentCaptor<AdminChangeRecord> captor = ArgumentCaptor.forClass(AdminChangeRecord.class);
      verify(auditInstance).auditAdminChange(captor.capture(), eq(user));
      assertEquals("reviewed: create folder", captor.getValue().getTaskDescription());
   }

   /** Exercises the SECOND source-read point (the rollback pass's own {@code rollback(...)} call)
    * -- a mixed plan whose second entry fails verification, forcing the first (a viewsheet rename)
    * to be rolled back, with the apply request's own task diverging from what was reviewed. */
   @Test void auditsThePreviewedTaskNarrativeEvenWhenApplyTaskDiffersOnRollback() throws Exception {
      tool.when(Tool::getHost).thenReturn("test-host");
      folderStore.put(folderKey("Examples/DoomedFolder", null), true);
      // A no-op (not a throw) that leaves the folder untouched -- verification then fails, forcing
      // the whole plan to roll back, exactly like the existing (non-audit-focused) rollback tests
      // above.
      doAnswer(inv -> null).when(viewsheetApiService)
         .removeFolder(eq("Examples/DoomedFolder"), isNull(), eq(user));

      ViewsheetChangeRequest rename = renameViewsheetChange(VS_ASSET_ID, "Examples/Census2", true, null);
      ViewsheetChangeRequest folderDelete = deleteFolderChange("Examples/DoomedFolder", null);
      ViewsheetApplyRequest req = applyRequestWithDivergentApplyTask(
         "reviewed: mixed plan", "totally different apply-time text", false, rename, folderDelete);
      Audit auditInstance = mock(Audit.class);

      try(MockedStatic<Audit> audit = mockStatic(Audit.class)) {
         audit.when(Audit::getInstance).thenReturn(auditInstance);
         var result = service.apply(req, user);

         assertEquals(AdminChangesetApplyService.STATUS_ROLLED_BACK, result.status());
      }

      ArgumentCaptor<AdminChangeRecord> captor = ArgumentCaptor.forClass(AdminChangeRecord.class);
      verify(auditInstance, atLeastOnce()).auditAdminChange(captor.capture(), eq(user));
      List<AdminChangeRecord> rollbackRecords = captor.getAllValues().stream()
         .filter(r -> AdminChangeRecord.ACTION_ROLLBACK.equals(r.getAction()))
         .toList();
      assertFalse(rollbackRecords.isEmpty(), "expected at least one rollback audit record");
      assertTrue(rollbackRecords.stream()
         .allMatch(r -> "reviewed: mixed plan".equals(r.getTaskDescription())));
   }

   // -------------------------------------------------------------------------
   // helpers
   // -------------------------------------------------------------------------

   private static String folderKey(String normalizedPath, IdentityID owner) {
      String ownerKey = ViewsheetFolderService.ownerKey(owner);
      return normalizedPath + "|" + (ownerKey == null ? "" : ownerKey);
   }

   private ViewsheetApplyRequest applyRequest(String task, boolean acknowledgeDelete,
                                              ViewsheetChangeRequest... changes)
      throws Exception
   {
      ViewsheetChangePlanRequest probe = planRequest(task, List.of(changes));
      ResolvedPlan resolved = planService.resolve(probe, user);

      ViewsheetApplyRequest req = new ViewsheetApplyRequest();
      req.setTask(task);
      req.setChanges(List.of(changes));
      req.setPlanHash(resolved.planHash());
      req.setTaskToken(resolved.taskToken());
      req.setReviewOutcome("approved");

      if(acknowledgeDelete) {
         req.setAcknowledgeIrreversibleDelete(true);
      }

      return req;
   }

   /**
    * Builds an apply request whose {@code taskToken} was issued for a DIFFERENT task string than
    * the one this request's own {@code task} field carries -- the shape a caller previewing an
    * honest narrative then applying with a paraphrased/diverged task string produces.
    */
   private ViewsheetApplyRequest applyRequestWithDivergentApplyTask(
      String previewTask, String applyTask, boolean acknowledgeDelete,
      ViewsheetChangeRequest... changes)
      throws Exception
   {
      ViewsheetChangePlanRequest probe = planRequest(previewTask, List.of(changes));
      ResolvedPlan resolved = planService.resolve(probe, user);

      ViewsheetApplyRequest req = new ViewsheetApplyRequest();
      req.setTask(applyTask);
      req.setChanges(List.of(changes));
      req.setPlanHash(resolved.planHash());
      req.setTaskToken(resolved.taskToken());
      req.setReviewOutcome("approved");

      if(acknowledgeDelete) {
         req.setAcknowledgeIrreversibleDelete(true);
      }

      return req;
   }

   private static ViewsheetChangePlanRequest planRequest(String task,
                                                          List<ViewsheetChangeRequest> changes)
   {
      ViewsheetChangePlanRequest req = new ViewsheetChangePlanRequest();
      req.setTask(task);
      req.setChanges(changes);
      return req;
   }

   private static AssetEntry dependency(String path) {
      return new AssetEntry(AssetRepository.QUERY_SCOPE, AssetEntry.Type.QUERY, path, null,
                            "host-org");
   }

   private static AssetEntry containedViewsheet(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, path, null,
                            "host-org");
   }

   private static ViewsheetChangeRequest deleteViewsheetChange(String assetId) {
      ViewsheetChangeRequest change = new ViewsheetChangeRequest();
      change.setUnitType(ViewsheetChangeRequest.UNIT_VIEWSHEET);
      change.setVerb(ViewsheetChangeRequest.VERB_DELETE);
      change.setAssetId(assetId);
      return change;
   }

   private static String worksheetAssetId(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.WORKSHEET, path, null,
                            "host-org").toIdentifier();
   }

   private static ViewsheetChangeRequest updateViewsheetChange(String assetId, String alias,
                                                                String description)
   {
      ViewsheetChangeRequest change = new ViewsheetChangeRequest();
      change.setUnitType(ViewsheetChangeRequest.UNIT_VIEWSHEET);
      change.setVerb(ViewsheetChangeRequest.VERB_UPDATE);
      change.setAssetId(assetId);
      change.setAlias(alias);
      change.setDescription(description);
      return change;
   }

   private static ViewsheetChangeRequest updateWorksheetChange(String assetId, String alias,
                                                                String description)
   {
      ViewsheetChangeRequest change = new ViewsheetChangeRequest();
      change.setUnitType(ViewsheetChangeRequest.UNIT_WORKSHEET);
      change.setVerb(ViewsheetChangeRequest.VERB_UPDATE);
      change.setAssetId(assetId);
      change.setAlias(alias);
      change.setDescription(description);
      return change;
   }

   private static ViewsheetChangeRequest updateFolderChange(String path, String owner, String alias,
                                                             String description)
   {
      ViewsheetChangeRequest change = new ViewsheetChangeRequest();
      change.setUnitType(ViewsheetChangeRequest.UNIT_FOLDER);
      change.setVerb(ViewsheetChangeRequest.VERB_UPDATE);
      change.setPath(path);
      change.setOwner(owner);
      change.setAlias(alias);
      change.setDescription(description);
      return change;
   }

   private static ViewsheetChangeRequest renameViewsheetChange(String assetId, String newPath,
                                                                boolean global, String owner)
   {
      ViewsheetChangeRequest change = new ViewsheetChangeRequest();
      change.setUnitType(ViewsheetChangeRequest.UNIT_VIEWSHEET);
      change.setVerb(ViewsheetChangeRequest.VERB_RENAME);
      change.setAssetId(assetId);
      change.setNewPath(newPath);
      change.setGlobal(global);
      change.setOwner(owner);
      return change;
   }

   private static ViewsheetChangeRequest createFolderChange(String parentFolder, String folderName,
                                                             String owner)
   {
      ViewsheetChangeRequest change = new ViewsheetChangeRequest();
      change.setUnitType(ViewsheetChangeRequest.UNIT_FOLDER);
      change.setVerb(ViewsheetChangeRequest.VERB_CREATE);
      change.setParentFolder(parentFolder);
      change.setFolderName(folderName);
      change.setOwner(owner);
      return change;
   }

   private static ViewsheetChangeRequest deleteFolderChange(String path, String owner) {
      ViewsheetChangeRequest change = new ViewsheetChangeRequest();
      change.setUnitType(ViewsheetChangeRequest.UNIT_FOLDER);
      change.setVerb(ViewsheetChangeRequest.VERB_DELETE);
      change.setPath(path);
      change.setOwner(owner);
      return change;
   }

   private static ViewsheetChangeRequest renameFolderChange(String oldPath, String newPath,
                                                             String owner)
   {
      ViewsheetChangeRequest change = new ViewsheetChangeRequest();
      change.setUnitType(ViewsheetChangeRequest.UNIT_FOLDER);
      change.setVerb(ViewsheetChangeRequest.VERB_RENAME);
      change.setPath(oldPath);
      change.setNewPath(newPath);
      change.setOwner(owner);
      return change;
   }
}
