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

import inetsoft.report.internal.Util;
import inetsoft.sree.RepletRegistryManager;
import inetsoft.sree.RepositoryEntry;
import inetsoft.sree.internal.SUtil;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.admin.content.repository.RepletRegistryService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * A folder alias/description update made through the admin plugin writes the same
 * {@code Folder / edit} record EM's folder Apply writes.
 */
@Tag("core")
class ViewsheetFolderServiceUpdateAuditTest {
   private final RepletRegistryService registryService = mock(RepletRegistryService.class);
   private final ViewsheetFolderService service =
      new ViewsheetFolderService(mock(RepletRegistryManager.class), registryService);
   private final Principal principal = () -> "admin";

   private ActionRecord run(boolean fail) throws Exception {
      Audit audit = mock(Audit.class);

      if(fail) {
         doThrow(new IllegalStateException("boom")).when(registryService).updateRepositoryFolder(
            any(), any(), any(), any(), any(), any(), anyBoolean(), any(), any(), any());
      }

      try(MockedStatic<Audit> auditStatic = mockStatic(Audit.class);
          MockedStatic<SUtil> sutil = mockStatic(SUtil.class);
          MockedStatic<Util> util = mockStatic(Util.class))
      {
         auditStatic.when(Audit::getInstance).thenReturn(audit);
         sutil.when(() -> SUtil.getActionRecord(any(Principal.class), anyString(), anyString(),
                                                anyString()))
            .thenAnswer(i -> {
               ActionRecord r = new ActionRecord();
               r.setActionName(i.getArgument(1));
               r.setObjectName(i.getArgument(2));
               r.setObjectType(i.getArgument(3));
               r.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
               return r;
            });
         util.when(() -> Util.getObjectFullPath(
               RepositoryEntry.REPOSITORY | RepositoryEntry.FOLDER, "F1", principal, null))
            .thenReturn("F1");

         try {
            service.updateFolderMetadata("F1", null, "alias", "desc", principal);
            assertFalse(fail);
         }
         catch(IllegalStateException e) {
            assertTrue(fail);
         }
      }

      ArgumentCaptor<ActionRecord> captor = ArgumentCaptor.forClass(ActionRecord.class);
      verify(audit).auditAction(captor.capture(), eq(principal));
      return captor.getValue();
   }

   @Test
   void successWritesFolderEditRecord() throws Exception {
      ActionRecord r = run(false);
      assertEquals(ActionRecord.ACTION_NAME_EDIT, r.getActionName());
      assertEquals(ActionRecord.OBJECT_TYPE_FOLDER, r.getObjectType());
      assertEquals("F1", r.getObjectName());
      assertEquals(ActionRecord.ACTION_STATUS_SUCCESS, r.getActionStatus());
   }

   @Test
   void failureWritesFailedRecordWithErrorAndRethrows() throws Exception {
      ActionRecord r = run(true);
      assertEquals(ActionRecord.ACTION_STATUS_FAILURE, r.getActionStatus());
      assertEquals("boom", r.getActionError());
   }
}
