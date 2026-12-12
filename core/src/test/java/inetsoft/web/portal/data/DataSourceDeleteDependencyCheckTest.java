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
package inetsoft.web.portal.data;

import inetsoft.analytic.composition.ViewsheetService;
import inetsoft.sree.security.*;
import inetsoft.test.*;
import inetsoft.uql.XRepository;
import inetsoft.uql.asset.sync.DependencyStorageService;
import inetsoft.uql.erm.XDataModel;
import inetsoft.uql.erm.XLogicalModel;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.util.Config;
import inetsoft.util.FileSystemService;
import inetsoft.util.Tool;
import inetsoft.util.audit.ActionRecord;
import inetsoft.util.audit.Audit;
import inetsoft.web.admin.content.repository.DatabaseDatasourcesService;
import inetsoft.web.admin.security.ConnectionStatus;
import inetsoft.web.composer.vs.controller.VSLayoutServiceProxy;
import inetsoft.web.portal.service.datasource.DataSourceStatusService;
import inetsoft.web.viewsheet.EventAspect;
import inetsoft.web.viewsheet.EventAspectServiceProxy;
import inetsoft.web.viewsheet.model.RuntimeViewsheetRef;
import inetsoft.web.viewsheet.service.CoreLifecycleService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Bug #83803: the portal data source delete without force never checked what depends on the data
 * source, so it deleted a data source that worksheets use. Without force it now returns the
 * dependencies as a prompt to confirm, without deleting and without auditing a delete. With force,
 * the confirmed retry, it deletes.
 * <p>
 * The repository is mocked, the controller and {@code DatasourcesService} are the real ones, the
 * service behind a proxy with the real {@code @Audited} advice and the audit records captured from
 * a mocked {@code Audit}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class,
                                  DataSourceDeleteDependencyCheckTest.Beans.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class DataSourceDeleteDependencyCheckTest {
   /**
    * The dependency check reads the dependency storage through its Spring bean, which
    * {@code BaseTestConfiguration} does not provide. An empty storage: the dependencies of the
    * test come from the data model.
    */
   @Configuration
   static class Beans {
      @Bean
      public DependencyStorageService dependencyStorageService() {
         return mock(DependencyStorageService.class);
      }
   }

   private static final String USED = "F/used";
   private static final String FREE = "F/free";

   private final List<ActionRecord> records = new ArrayList<>();
   private XRepository repository;
   private DataSourceController controller;
   private MockedStatic<SecurityEngine> securityStatic;
   private MockedStatic<Audit> auditStatic;
   private Principal principal;

   @BeforeEach
   void setUp() throws Exception {
      records.clear();
      SecurityEngine security = mock(SecurityEngine.class);
      when(security.checkPermission(any(), any(), anyString(), any())).thenReturn(true);
      SecurityProvider provider = mock(SecurityProvider.class);
      when(provider.isVirtual()).thenReturn(false);
      when(provider.checkPermission(any(), any(), anyString(), any())).thenReturn(true);
      when(security.getSecurityProvider()).thenReturn(provider);
      when(security.isSecurityEnabled()).thenReturn(true);
      securityStatic = mockStatic(SecurityEngine.class, CALLS_REAL_METHODS);
      securityStatic.when(SecurityEngine::getSecurity).thenReturn(security);

      Audit audit = mock(Audit.class);
      doAnswer(inv -> records.add(inv.getArgument(0)))
         .when(audit).auditAction(any(ActionRecord.class), any());
      auditStatic = mockStatic(Audit.class);
      auditStatic.when(Audit::getInstance).thenReturn(audit);

      repository = mock(XRepository.class);
      XDataModel model = dataModel("Hidden/Worksheet");
      when(repository.getDataModel(USED)).thenReturn(model);
      when(repository.getDataModel(FREE)).thenReturn(null);

      EventAspect aspect = new EventAspect(
         mock(RuntimeViewsheetRef.class), mock(CoreLifecycleService.class),
         mock(ViewsheetService.class), mock(VSLayoutServiceProxy.class),
         mock(EventAspectServiceProxy.class));
      DatasourcesService datasourcesService = audited(new DatasourcesService(
         repository, security, mock(DataSourceStatusService.class),
         mock(DataSourceRegistry.class), mock(Config.class)), aspect);
      DatabaseDatasourcesService dbService = mock(DatabaseDatasourcesService.class);
      when(dbService.getDataSourceAuditPath(anyString(), any(), any())).thenAnswer(
         inv -> "Data Source/" + inv.getArgument(0));
      controller = new DataSourceController(
         datasourcesService, mock(DataSourceBrowserService.class), dbService, security,
         mock(DataSourceStatusService.class), mock(FileSystemService.class));
      principal = new SRPrincipal(new IdentityID("admin", Organization.getDefaultOrganizationID()),
                                  new IdentityID[0], new String[0],
                                  Organization.getDefaultOrganizationID(),
                                  Tool.getSecureRandom().nextLong());
   }

   @AfterEach
   void tearDown() {
      try {
         auditStatic.close();
      }
      finally {
         securityStatic.close();
      }
   }

   @Test
   void withoutForce_withDependencies_promptsWithoutDeletingOrAuditing() throws Exception {
      ConnectionStatus status = controller.deleteDataSource(USED, "used", false, principal);

      assertNotNull(status, "the user is asked to confirm");
      assertTrue(status.getStatus().contains("Hidden/Worksheet"), status.getStatus());
      verify(repository, never()).removeDataSource(anyString(), anyBoolean());
      assertTrue(records.isEmpty(), "a prompt is not audited: " + records);
   }

   @Test
   void withoutForce_withoutDependencies_deletes() throws Exception {
      assertNull(controller.deleteDataSource(FREE, "free", false, principal));

      verify(repository).removeDataSource(FREE, false);
      assertEquals(1, records.size());
      assertEquals(ActionRecord.ACTION_STATUS_SUCCESS, records.get(0).getActionStatus());
   }

   @Test
   void withForce_withDependencies_deletes() throws Exception {
      assertNull(controller.deleteDataSource(USED, "used", true, principal));

      verify(repository).removeDataSource(USED, true);
      assertEquals(1, records.size());
      assertEquals(ActionRecord.ACTION_STATUS_SUCCESS, records.get(0).getActionStatus());
   }

   @SuppressWarnings("unchecked")
   private static <T> T audited(T target, EventAspect aspect) {
      AspectJProxyFactory factory = new AspectJProxyFactory(target);
      factory.setProxyTargetClass(true);
      factory.addAspect(aspect);
      return (T) factory.getProxy();
   }

   private static XDataModel dataModel(Object dependency) {
      XLogicalModel lm = mock(XLogicalModel.class);
      when(lm.getName()).thenReturn("LM");
      when(lm.getOuterDependencies()).thenReturn(new Object[] { dependency });
      XDataModel model = mock(XDataModel.class);
      when(model.getLogicalModelNames()).thenReturn(new String[] { "LM" });
      when(model.getLogicalModel("LM")).thenReturn(lm);
      return model;
   }
}
