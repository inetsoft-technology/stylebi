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
package inetsoft.web.wiz.controller;

import inetsoft.sree.ClientInfo;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.CheckPermissionStrategy;
import inetsoft.sree.security.IdentityID;
import inetsoft.sree.security.ResourceAction;
import inetsoft.sree.security.ResourceType;
import inetsoft.sree.security.SRPrincipal;
import inetsoft.sree.security.SecurityEngine;
import inetsoft.sree.security.SecurityProvider;
import inetsoft.sree.security.WizDelegatingCheckPermissionStrategy;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.web.admin.content.plugins.PluginsService;
import inetsoft.web.admin.content.plugins.model.PluginsModel;
import inetsoft.web.admin.content.repository.DatabaseDatasourcesService;
import inetsoft.web.admin.upload.UploadService;
import inetsoft.web.portal.data.DatasourcesBaseService;
import inetsoft.web.portal.data.DatasourcesService;
import inetsoft.web.wiz.WizControllerErrorHandler;
import inetsoft.web.wiz.model.WizDependencyCheckResult;
import inetsoft.web.wiz.request.WizCheckDependenciesRequest;
import inetsoft.web.wiz.request.WizDatasourceRef;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/**
 * The driver wizard and the data source dependency check of a plugin (wiz-tagged) request are
 * evaluated for the real user. Uses the real SecurityEngine and the real
 * WizDelegatingCheckPermissionStrategy over a delegate that grants role "roleX" everything, so a
 * wiz-tagged principal without roleX is approved only if a check runs on the tagged principal.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome()
@Tag("core")
class WizDriverRealUserPermissionTest {
   private static final IdentityID ROLE_X = new IdentityID("roleX", "org1");
   private static final String BASE = "/api/wiz/databases/drivers";

   @BeforeEach
   void setUp() {
      ReflectionTestUtils.setField(engine, "vprovider", null);
      ReflectionTestUtils.setField(engine, "vpm_provider", null);
      ReflectionTestUtils.setField(engine, "users", new ConcurrentHashMap<ClientInfo, SRPrincipal>());
      SreeEnv.setProperty("security.enabled", "true");

      CheckPermissionStrategy delegate = mock(CheckPermissionStrategy.class);
      when(delegate.checkPermission(any(), any(), any(), any())).thenAnswer(inv -> {
         SRPrincipal p = inv.getArgument(0);
         return Arrays.asList(p.getRoles()).contains(ROLE_X);
      });
      WizDelegatingCheckPermissionStrategy strategy =
         new WizDelegatingCheckPermissionStrategy(delegate);
      SecurityProvider provider = mock(SecurityProvider.class);
      when(provider.checkPermission(any(), any(), any(), any())).thenAnswer(inv ->
         strategy.checkPermission(inv.getArgument(0), inv.getArgument(1), inv.getArgument(2),
                                  inv.getArgument(3)));
      ReflectionTestUtils.setField(engine, "provider", provider);

      uploadService = mock(UploadService.class);
      pluginsService = mock(PluginsService.class);
      databaseDatasourcesService = mock(DatabaseDatasourcesService.class,
                                        Mockito.CALLS_REAL_METHODS);
      ReflectionTestUtils.setField(databaseDatasourcesService, "securityEngine", engine);
      mvc = standaloneSetup(new WizDriverController(
         uploadService, pluginsService, databaseDatasourcesService, engine))
         .setControllerAdvice(new WizControllerErrorHandler())
         .build();
   }

   @AfterEach
   void tearDown() {
      SreeEnv.setProperty("security.enabled", "false");
   }

   private SRPrincipal wiz(String name, long id, IdentityID... roles) {
      SRPrincipal p = new SRPrincipal(new IdentityID(name, "org1"), roles, new String[0], "org1", id);
      p.setProperty("wiz", "true");
      return p;
   }

   private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, SRPrincipal p) {
      return b.principal(p).accept(MediaType.APPLICATION_JSON);
   }

   @Test
   void everyDriverEndpoint_wizPrincipalWithoutUploadDrivers_isRefused() throws Exception {
      SRPrincipal none = wiz("nogrant", 1L);

      // the bypass: the engine itself approves the tagged principal
      assertTrue(engine.checkPermission(none, ResourceType.UPLOAD_DRIVERS, "*",
                                        ResourceAction.ACCESS));

      mvc.perform(as(get(BASE + "/plugins"), none)).andExpect(status().isForbidden());
      mvc.perform(as(post(BASE + "/upload/maven").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"gav\":\"g:a:1\"}"), none)).andExpect(status().isForbidden());
      mvc.perform(as(get(BASE + "/maven-search").param("q", "ojdbc"), none))
         .andExpect(status().isForbidden());
      mvc.perform(as(get(BASE + "/scan/abc"), none)).andExpect(status().isForbidden());
      mvc.perform(as(post(BASE + "/create").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"uploadId\":\"u\",\"pluginId\":\"p.d\",\"pluginName\":\"n\","
                                 + "\"pluginVersion\":\"1\",\"drivers\":[\"a.D\"]}"), none))
         .andExpect(status().isForbidden());
      mvc.perform(as(multipart(BASE + "/upload").file(
                        new MockMultipartFile("uploadedFiles", "a.jar", null, new byte[] { 1 })),
                     none))
         .andExpect(status().isForbidden());

      verifyNoInteractions(uploadService);
      verifyNoInteractions(pluginsService);
   }

   @Test
   void driverEndpoint_wizPrincipalWithUploadDrivers_isAllowed() throws Exception {
      PluginsModel model = PluginsModel.builder().supportUploadDriver(true).clustered(false)
         .plugins(List.of()).build();
      when(pluginsService.getModel(any())).thenReturn(model);

      mvc.perform(as(get(BASE + "/plugins"), wiz("granted", 2L, ROLE_X)))
         .andExpect(status().isOk());
   }

   @Test
   void capability_reportsTheRealUser() throws Exception {
      mvc.perform(as(get(BASE + "/capability"), wiz("nogrant2", 3L)))
         .andExpect(status().isOk())
         .andExpect(jsonPath("$.uploadEnabled").value(false));
      mvc.perform(as(get(BASE + "/capability"), wiz("granted2", 4L, ROLE_X)))
         .andExpect(status().isOk())
         .andExpect(jsonPath("$.uploadEnabled").value(true));
   }

   @Test
   void folderDependencyCheck_wizPrincipalWithoutDelete_skipsEverySource() throws Exception {
      DatasourcesBaseService service = folderService("dsA", "dsB");

      service.checkDataSourceFolderOuterDependencies("folder", wiz("nogrant3", 5L));
      verify(service, never()).checkDataSourceOuterDependencies(anyString());

      service.checkDataSourceFolderOuterDependencies("folder", wiz("granted3", 6L, ROLE_X));
      verify(service).checkDataSourceOuterDependencies("dsA");
      verify(service).checkDataSourceOuterDependencies("dsB");
   }

   private DatasourcesBaseService folderService(String... sources) throws Exception {
      DatasourcesBaseService service =
         mock(DatasourcesBaseService.class, Mockito.CALLS_REAL_METHODS);
      DataSourceRegistry registry = mock(DataSourceRegistry.class);
      when(registry.getFolderTreeDataSourceNames("folder")).thenReturn(List.of(sources));
      ReflectionTestUtils.setField(service, "securityEngine", engine);
      ReflectionTestUtils.setField(service, "dataSourceRegistry", registry);
      doNothing().when(service).checkDataSourceOuterDependencies(anyString());
      return service;
   }

   @Test
   void checkOuterDependencies_omitsItemsTheRealUserMayNotDelete() throws Exception {
      DatasourcesService datasources = mock(DatasourcesService.class);
      WizDatabaseController controller = new WizDatabaseController(
         null, null, databaseDatasourcesService, null, engine, null, null, null, datasources);
      WizCheckDependenciesRequest request = new WizCheckDependenciesRequest(List.of(
         new WizDatasourceRef("dsA", "dsA", false), new WizDatasourceRef("fld", "fld", true)));

      WizDependencyCheckResult denied = controller.checkOuterDependencies(request, wiz("n4", 7L));
      assertTrue(denied.messagesByPath().isEmpty());
      verifyNoInteractions(datasources);

      doThrow(new RuntimeException("in use")).when(datasources)
         .checkDataSourceOuterDependencies("dsA");
      SRPrincipal granted = wiz("g4", 8L, ROLE_X);
      WizDependencyCheckResult result = controller.checkOuterDependencies(request, granted);
      assertEquals(Map.of("dsA", "in use"), result.messagesByPath());
      verify(datasources).checkDataSourceFolderOuterDependencies("fld", granted);
   }

   @Autowired
   private SecurityEngine engine;
   private UploadService uploadService;
   private PluginsService pluginsService;
   private DatabaseDatasourcesService databaseDatasourcesService;
   private MockMvc mvc;
}
