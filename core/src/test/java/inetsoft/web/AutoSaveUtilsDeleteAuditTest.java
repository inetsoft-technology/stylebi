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
package inetsoft.web;

import inetsoft.report.internal.Util;
import inetsoft.sree.RepositoryEntry;
import inetsoft.sree.internal.SUtil;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import org.junit.jupiter.api.*;
import org.mockito.*;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83347: {@link AutoSaveUtils#deleteAutoSaveFileWithAudit} is the one delete used by EM
 * Remove and the admin plugin, and writes the same asset/delete Modification History record for
 * both. The plain {@code deleteAutoSaveFile} used by restore cleanups and purges records nothing.
 */
@Tag("core")
class AutoSaveUtilsDeleteAuditTest {
   private static final String VS_FILE = "8^VIEWSHEET^owner~;~host-org^Untitled-1^10.1.2.3~";
   private static final String WS_FILE = "8^WORKSHEET^owner~;~host-org^Untitled-2^10.1.2.3~";

   private final Principal user = mock(Principal.class);
   private MockedStatic<AutoSaveUtils> utils;
   private MockedStatic<Util> util;
   private MockedStatic<SUtil> sutil;
   private MockedStatic<Audit> audit;
   private Audit auditInstance;
   private ActionRecord record;

   @BeforeEach
   void setUp() {
      utils = mockStatic(AutoSaveUtils.class, withSettings().lenient()
         .defaultAnswer(Answers.CALLS_REAL_METHODS));
      utils.when(() -> AutoSaveUtils.deleteAutoSaveFile(anyString(), any(Principal.class)))
         .thenAnswer(inv -> null);
      utils.when(() -> AutoSaveUtils.getAutoSavedByName(anyString(), anyBoolean()))
         .thenAnswer(inv -> "recycle/" + inv.getArgument(0));

      util = mockStatic(Util.class, withSettings().lenient());
      util.when(() -> Util.getObjectFullPath(anyInt(), anyString(), any(), any()))
         .thenAnswer(inv -> "Recycle Bin/Auto Saved Files/type" + inv.getArgument(0));

      record = mock(ActionRecord.class);
      sutil = mockStatic(SUtil.class, withSettings().lenient());
      sutil.when(() -> SUtil.getActionRecord(any(Principal.class), anyString(), anyString(),
                                             anyString()))
         .thenReturn(record);

      audit = mockStatic(Audit.class);
      auditInstance = mock(Audit.class);
      audit.when(Audit::getInstance).thenReturn(auditInstance);
   }

   @AfterEach
   void tearDown() {
      audit.close();
      sutil.close();
      util.close();
      utils.close();
   }

   @Test
   void writesOneDeleteAssetRecordWhenTheFileIsGone() {
      utils.when(() -> AutoSaveUtils.exists(anyString(), any(Principal.class))).thenReturn(false);

      assertTrue(AutoSaveUtils.deleteAutoSaveFileWithAudit(VS_FILE, user));

      utils.verify(() -> AutoSaveUtils.deleteAutoSaveFile(VS_FILE, user), times(1));
      sutil.verify(() -> SUtil.getActionRecord(user, ActionRecord.ACTION_NAME_DELETE,
         "Recycle Bin/Auto Saved Files/type" + RepositoryEntry.AUTO_SAVE_VS,
         ActionRecord.OBJECT_TYPE_ASSET), times(1));
      verify(auditInstance, times(1)).auditAction(record, user);
      verify(record, never()).setActionStatus(anyString());
   }

   @Test
   void aWorksheetFileIsNamedAsAWorksheetDraft() {
      utils.when(() -> AutoSaveUtils.exists(anyString(), any(Principal.class))).thenReturn(false);

      AutoSaveUtils.deleteAutoSaveFileWithAudit(WS_FILE, user);

      util.verify(() -> Util.getObjectFullPath(RepositoryEntry.AUTO_SAVE_WS, WS_FILE, user, null));
   }

   @Test
   void recordsAFailureWhenTheFileIsStillThere() {
      utils.when(() -> AutoSaveUtils.exists(anyString(), any(Principal.class))).thenReturn(true);

      assertFalse(AutoSaveUtils.deleteAutoSaveFileWithAudit(VS_FILE, user));

      verify(record).setActionStatus(ActionRecord.ACTION_STATUS_FAILURE);
      verify(auditInstance, times(1)).auditAction(record, user);
   }

   @Test
   void theUnauditedDeleteWritesNoRecord() {
      AutoSaveUtils.deleteAutoSaveFile(VS_FILE, user);

      verifyNoInteractions(auditInstance);
   }
}
