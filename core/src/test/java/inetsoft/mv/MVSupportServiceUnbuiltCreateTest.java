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
package inetsoft.mv;

import inetsoft.mv.MVDef.MVContainer;
import inetsoft.mv.data.*;
import inetsoft.report.composition.WorksheetWrapper;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.DistributedMap;
import inetsoft.sree.schedule.ScheduleManager;
import inetsoft.sree.security.*;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.ThreadContext;
import inetsoft.web.admin.content.repository.MVSupportService;
import inetsoft.web.admin.content.repository.MVSupportService.MVStatus;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.*;

/**
 * Bug #85441: a foreground create or update of a materialized view that built nothing (the source
 * viewsheet no longer exists) must answer with an error, not with success. The build does not
 * throw in that case, so the answer cannot depend on an exception alone.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  MVSupportServiceUnbuiltCreateTest.StorageConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVSupportServiceUnbuiltCreateTest {
   @Configuration
   static class StorageConfiguration {
      @Bean
      MVStorage mvStorage(BlobStorageManager manager) {
         return new MVStorage(manager);
      }

      @Bean
      MVWorksheetStorage mvWorksheetStorage(BlobStorageManager manager) {
         return new MVWorksheetStorage(manager);
      }
   }

   @BeforeEach
   @SuppressWarnings("unchecked")
   void setUp() {
      oldPrincipal = ThreadContext.getPrincipal();
      oldContextPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setPrincipal(null);
      ThreadContext.setContextPrincipal(null);

      Cluster cluster = mock(Cluster.class);
      when(cluster.isSchedulerRunning()).thenReturn(false);
      DistributedMap<Object, Object> statusMap =
         mock(DistributedMap.class, delegatesTo(new HashMap<>()));
      doReturn(statusMap).when(cluster).getMap(anyString());
      service = new MVSupportService(MVManager.getManager(), mock(SecurityEngine.class),
                                     mock(ScheduleManager.class), cluster);
      principal = new SRPrincipal(new IdentityID("tester", "host-org"));
   }

   @AfterEach
   void tearDown() {
      MVManager mgr = MVManager.getManager();

      for(String name : names) {
         MVDef def = mgr.get(name);

         if(def != null) {
            mgr.remove(def);
         }
      }

      ThreadContext.setPrincipal(oldPrincipal);
      ThreadContext.setContextPrincipal(oldContextPrincipal);
   }

   @Test
   void createOfAnMVWhoseViewsheetIsGoneReportsAnError() throws Throwable {
      MVDef def = newDef("CREATE");
      MVStatus status = newStatus(def);

      String error = service.createMV(List.of(def.getName()), new ArrayList<>(List.of(status)),
                                      false, false, principal);

      assertNotNull(error, "nothing was built, the create must not report success");
      assertTrue(error.contains(def.getName()), error);
      assertTrue(error.contains("no longer exists"), error);
   }

   @Test
   void updateOfAnMVWhoseViewsheetIsGoneReportsAnError() throws Throwable {
      MVDef def = newDef("UPDATE");
      MVManager.getManager().add(def, false);
      names.add(def.getName());

      String error = service.recreateMV(new String[] { def.getName() }, false, principal);

      assertNotNull(error, "nothing was built, the update must not report success");
      assertTrue(error.contains(def.getName()), error);
      assertTrue(error.contains("no longer exists"), error);
   }

   @Test
   void createWithoutDataStillSucceeds() throws Throwable {
      MVDef def = newDef("NODATA");
      MVStatus status = newStatus(def);

      String error = service.createMV(List.of(def.getName()), new ArrayList<>(List.of(status)),
                                      false, true, principal);

      assertNull(error, "nothing is meant to be built, only the definition is registered");
   }

   /**
    * The task runs on its own thread, so the build can't be mocked from here: the message is
    * checked on the definition a finished build leaves in the manager.
    */
   @Test
   void aViewLeftSuccessfulByTheBuildIsNotReported() throws Exception {
      MVDef def = newDef("BUILT");
      MVStatus status = newStatus(def);
      def.setSuccess(true);
      MVManager.getManager().add(def, false);

      assertNull(notBuiltMessage(status));

      def.setSuccess(false);
      MVManager.getManager().add(def, false);

      assertNotNull(notBuiltMessage(status));
   }

   private String notBuiltMessage(MVStatus status) throws Exception {
      Method method = MVSupportService.class.getDeclaredMethod(
         "getNotBuiltMessage", List.class, Principal.class);
      method.setAccessible(true);
      return (String) method.invoke(service, List.of(status), principal);
   }

   private MVStatus newStatus(MVDef def) throws Exception {
      Constructor<MVStatus> constructor =
         MVStatus.class.getDeclaredConstructor(MVDef.class, String.class);
      constructor.setAccessible(true);
      names.add(def.getName());
      return constructor.newInstance(def, "");
   }

   private static MVDef newDef(String table) throws Exception {
      ColumnRef col = new ColumnRef(new AttributeRef(null, "BIG"));
      col.setDataType(XSchema.LONG);
      List<MVColumn> cols = new ArrayList<>();
      cols.add(new MVColumn(col));

      Worksheet ws = new Worksheet();
      ws.addAssembly(new EmbeddedTableAssembly(ws, table));

      MVDef def = new MVDef();
      def.setMVName("vs1_" + table + "_1_0_host-org");
      def.setVsId(VS_ID);
      def.setWsId(WS_ID);
      set(def, "tname", table);
      set(def, "otname", table);
      MVMetaData data = new MVMetaData(WS_ID, table, table);
      data.setBypassVPM(true);
      data.register(AssetEntry.createAssetEntry(VS_ID).toIdentifier());
      set(def, "data", data);
      def.container = new MVContainer(cols, new WorksheetWrapper(ws));
      return def;
   }

   private static void set(MVDef def, String field, Object value) throws Exception {
      Field f = MVDef.class.getDeclaredField(field);
      f.setAccessible(true);
      f.set(def, value);
   }

   // the viewsheet is not stored in the test repository
   private static final String VS_ID = "1^128^__NULL__^vs1^host-org";
   private static final String WS_ID = "1^2^__NULL__^ws1^host-org";
   private final List<String> names = new ArrayList<>();
   private MVSupportService service;
   private Principal principal;
   private Principal oldPrincipal;
   private Principal oldContextPrincipal;
}
