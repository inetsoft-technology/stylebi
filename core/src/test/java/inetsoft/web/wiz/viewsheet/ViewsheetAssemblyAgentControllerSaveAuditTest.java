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
package inetsoft.web.wiz.viewsheet;

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.internal.SUtil;
import inetsoft.uql.asset.AssetEntry;
import inetsoft.uql.asset.AssetRepository;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.web.wiz.WizUtil;
import inetsoft.web.wiz.pairing.PairingException;
import inetsoft.web.wiz.pairing.SheetAgentFeature;
import inetsoft.web.wiz.pairing.TestPrincipals;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.lang.reflect.Constructor;
import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #83286: the agent save endpoint audits like the Composer UI. A named save writes a
 * create record (success, or failure after it starts); an in-place save writes an edit record
 * only on success; the duplicate-name prompt, the write-permission denial and a failed in-place
 * save write nothing.
 */
@Tag("core")
class ViewsheetAssemblyAgentControllerSaveAuditTest {
   private MockedStatic<Audit> auditStatic;
   private MockedStatic<SUtil> sutilStatic;
   private Audit audit;
   private ViewsheetService vsService;
   private AssetRepository repository;
   private RuntimeViewsheet rvs;
   private ViewsheetAssemblyAgentController controller;
   private Principal user;

   @BeforeEach
   void setUp() throws Exception {
      // ActionRecord's constructor reads the Spring-backed environment; build the same record
      // from the plain constructor so the test sees what the controller asks SUtil for.
      sutilStatic = mockStatic(SUtil.class);
      sutilStatic.when(() -> SUtil.getActionRecord(any(Principal.class), anyString(), anyString(),
                                                   anyString()))
         .thenAnswer(inv -> {
            ActionRecord r = new ActionRecord();
            r.setUserName(((Principal) inv.getArgument(0)).getName());
            r.setActionName(inv.getArgument(1));
            r.setObjectName(inv.getArgument(2));
            r.setObjectType(inv.getArgument(3));
            r.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
            return r;
         });
      audit = mock(Audit.class);
      auditStatic = mockStatic(Audit.class);
      auditStatic.when(Audit::getInstance).thenReturn(audit);

      user = TestPrincipals.user("alice", "host-org");
      vsService = mock(ViewsheetService.class);
      repository = mock(AssetRepository.class);
      when(vsService.getAssetRepository()).thenReturn(repository);
      rvs = mock(RuntimeViewsheet.class);
      when(rvs.getID()).thenReturn("rt1");
      when(rvs.getViewsheet()).thenReturn(mock(Viewsheet.class));

      ViewsheetSessionService sessions = mock(ViewsheetSessionService.class);
      when(sessions.resolve(any(), any())).thenReturn(rvs);
      controller = controller(sessions);
   }

   @AfterEach
   void tearDown() {
      auditStatic.close();
      sutilStatic.close();
   }

   private static AssetEntry saved(String path) {
      return new AssetEntry(AssetRepository.GLOBAL_SCOPE, AssetEntry.Type.VIEWSHEET, path, null);
   }

   private ActionRecord singleRecord() {
      ArgumentCaptor<ActionRecord> c = ArgumentCaptor.forClass(ActionRecord.class);
      verify(audit).auditAction(c.capture(), any());
      return c.getValue();
   }

   @Test
   void inPlaceSaveWritesOneEditRecord() throws Exception {
      when(rvs.getEntry()).thenReturn(saved("MyVS"));

      controller.save("tok", null, user);

      ActionRecord r = singleRecord();
      assertEquals(ActionRecord.ACTION_NAME_EDIT, r.getActionName());
      assertEquals(ActionRecord.ACTION_STATUS_SUCCESS, r.getActionStatus());
      assertEquals(ActionRecord.OBJECT_TYPE_DASHBOARD, r.getObjectType());
      assertTrue(r.getObjectName().endsWith("/MyVS"), r.getObjectName());
      assertEquals(user.getName(), r.getUserName());
   }

   @Test
   void namedSaveWritesOneCreateRecord() throws Exception {
      when(rvs.getEntry()).thenReturn(saved("MyVS"));

      controller.save("tok", new ViewsheetAssemblyAgentController.SaveRequest("MyVS-SA", null),
                      user);

      ActionRecord r = singleRecord();
      assertEquals(ActionRecord.ACTION_NAME_CREATE, r.getActionName());
      assertEquals(ActionRecord.ACTION_STATUS_SUCCESS, r.getActionStatus());
      assertTrue(r.getObjectName().endsWith("/MyVS-SA"), r.getObjectName());
   }

   @Test
   void duplicateNameWithoutConfirmWritesNoRecord() throws Exception {
      when(rvs.getEntry()).thenReturn(saved("MyVS"));
      when(vsService.isDuplicatedEntry(any(), any())).thenReturn(true);

      assertThrows(PairingException.class, () -> controller.save(
         "tok", new ViewsheetAssemblyAgentController.SaveRequest("Other", null), user));

      verifyNoInteractions(audit);
   }

   @Test
   void writePermissionDenialWritesNoRecord() throws Exception {
      when(rvs.getEntry()).thenReturn(saved("MyVS"));

      try(MockedStatic<WizUtil> wiz = mockStatic(WizUtil.class, CALLS_REAL_METHODS)) {
         wiz.when(() -> WizUtil.requireSaveWritePermission(any(), any(), any(), any()))
            .thenThrow(new PairingException("denied"));

         assertThrows(PairingException.class, () -> controller.save(
            "tok", new ViewsheetAssemblyAgentController.SaveRequest("New", null), user));
      }

      verifyNoInteractions(audit);
   }

   @Test
   void failedInPlaceSaveWritesNoRecord() throws Exception {
      when(rvs.getEntry()).thenReturn(saved("MyVS"));
      doThrow(new RuntimeException("boom")).when(vsService)
         .setViewsheet(any(), any(), any(), anyBoolean(), anyBoolean());

      assertThrows(PairingException.class, () -> controller.save("tok", null, user));

      verifyNoInteractions(audit);
   }

   @Test
   void failedNamedSaveWritesCreateFailureWithMessage() throws Exception {
      when(rvs.getEntry()).thenReturn(saved("MyVS"));
      doThrow(new RuntimeException("boom")).when(vsService)
         .setViewsheet(any(), any(), any(), anyBoolean(), anyBoolean());

      assertThrows(PairingException.class, () -> controller.save(
         "tok", new ViewsheetAssemblyAgentController.SaveRequest("New", null), user));

      ActionRecord r = singleRecord();
      assertEquals(ActionRecord.ACTION_NAME_CREATE, r.getActionName());
      assertEquals(ActionRecord.ACTION_STATUS_FAILURE, r.getActionStatus());
      assertTrue(r.getActionError().contains("boom"), r.getActionError());
   }

   private ViewsheetAssemblyAgentController controller(ViewsheetSessionService sessions) {
      try {
         Constructor<?> constructor =
            ViewsheetAssemblyAgentController.class.getConstructors()[0];
         Class<?>[] types = constructor.getParameterTypes();
         Object[] args = new Object[types.length];

         for(int i = 0; i < types.length; i++) {
            if(types[i] == ViewsheetSessionService.class) {
               args[i] = sessions;
            }
            else if(types[i] == ViewsheetService.class) {
               args[i] = vsService;
            }
            else {
               args[i] = mock(types[i]);
            }

            if(types[i] == SheetAgentFeature.class) {
               when(((SheetAgentFeature) args[i]).isEnabled()).thenReturn(true);
            }
         }

         return (ViewsheetAssemblyAgentController) constructor.newInstance(args);
      }
      catch(Exception e) {
         throw new IllegalStateException(e);
      }
   }
}
