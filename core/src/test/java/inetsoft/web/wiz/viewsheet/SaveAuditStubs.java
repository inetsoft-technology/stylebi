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

import inetsoft.sree.internal.SUtil;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.mockito.MockedStatic;

import java.security.Principal;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

/**
 * Bug #83286: the agent save endpoint audits, and the real audit plumbing needs the Spring
 * context. Tests that exercise {@code save} without caring about the audit use this extension to
 * replace the audit record factory and the audit sink with plain objects.
 */
public class SaveAuditStubs implements BeforeEachCallback, AfterEachCallback {
   private MockedStatic<Audit> audit;
   private MockedStatic<SUtil> sutil;

   @Override
   public void beforeEach(ExtensionContext context) {
      Audit sink = mock(Audit.class);
      audit = mockStatic(Audit.class);
      audit.when(Audit::getInstance).thenReturn(sink);
      sutil = mockStatic(SUtil.class);
      sutil.when(() -> SUtil.getActionRecord(any(Principal.class), anyString(), anyString(),
                                             anyString()))
         .thenAnswer(inv -> record(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2),
                                   inv.getArgument(3)));
   }

   @Override
   public void afterEach(ExtensionContext context) {
      sutil.close();
      audit.close();
   }

   static ActionRecord record(Principal user, String action, String objectName, String type) {
      ActionRecord r = new ActionRecord();
      r.setUserName(user.getName());
      r.setActionName(action);
      r.setObjectName(objectName);
      r.setObjectType(type);
      r.setActionStatus(ActionRecord.ACTION_STATUS_SUCCESS);
      return r;
   }
}
