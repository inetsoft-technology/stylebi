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

import java.lang.reflect.*;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.Mockito.*;

/**
 * Bug #83690: a background MV build handed to a scheduler runs on the scheduler's own copy of the
 * def and writes the def back only when it succeeds. The def registered when the task is
 * scheduled must therefore not be successful, or a failed build reads "Successful" with no data.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  MVBackgroundCreateRegistrationTest.StorageConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVBackgroundCreateRegistrationTest {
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
   void setUp() {
      oldPrincipal = ThreadContext.getPrincipal();
      oldContextPrincipal = ThreadContext.getContextPrincipal();
      ThreadContext.setPrincipal(null);
      ThreadContext.setContextPrincipal(null);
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
   void aBackgroundCreateRegistersTheDefAsNotSuccessful() throws Exception {
      MVDef def = newDef("REGULAR", "REGULAR");
      assertTrue(def.isSuccess(), "a new def is successful by default");
      assertFalse(def.isAssociationMV());

      scheduleInBackground(def);

      assertFalse(MVManager.getManager().get(def.getName()).isSuccess(),
                  "the registered def must not be successful before the scheduler has built it");
   }

   @Test
   void aBackgroundCreateOfAnAssociationMVRegistersItAsNotSuccessful() throws Exception {
      MVDef def = newDef("ASSOC", "ASSOCIATION_ASSOC");
      assertTrue(def.isAssociationMV());

      scheduleInBackground(def);

      assertFalse(MVManager.getManager().get(def.getName()).isSuccess(),
                  "the association MV is registered in the same loop and must not be successful");
   }

   @Test
   void theWriteBackOfASuccessfulBuildMakesTheRegisteredDefSuccessfulAgain() throws Exception {
      MVDef def = newDef("FLIP", "FLIP");
      scheduleInBackground(def);
      MVManager mgr = MVManager.getManager();
      assertFalse(mgr.get(def.getName()).isSuccess());

      // what MVAction.postCreate does after the scheduler built the MV
      MVDef built = mgr.get(def.getName());
      built.setSuccess(true);
      mgr.add(built, false);

      assertTrue(mgr.get(def.getName()).isSuccess());
   }

   /** Bug #85328: nothing runs to remove "Pending" when the tasks could not be scheduled. */
   @Test
   void aBackgroundCreateWhichCannotBeScheduledLeavesNoPendingStatus() throws Exception {
      MVDef def = newDef("UNSCHEDULED", "UNSCHEDULED");
      Map<Object, Object> statusMap = new HashMap<>();
      Cluster cluster = mock(Cluster.class);
      when(cluster.isSchedulerRunning()).thenReturn(true);
      DistributedMap<Object, Object> distributed =
         mock(DistributedMap.class, delegatesTo(statusMap));
      doReturn(distributed).when(cluster).getMap("inetsoft.mv.status.map");
      ScheduleManager scheduleManager = mock(ScheduleManager.class);
      doThrow(new IllegalStateException("no scheduler")).when(scheduleManager)
         .setScheduleTask(anyString(), any(), any());
      MVSupportService service = new MVSupportService(
         MVManager.getManager(), mock(SecurityEngine.class), scheduleManager, cluster);
      Principal principal = new SRPrincipal(new IdentityID("tester", "host-org"));
      MVStatus status = newStatus(def);

      assertThrows(IllegalStateException.class, () -> service.createMV(
         List.of(def.getName()), new ArrayList<>(List.of(status)), true, false, principal));

      assertTrue(statusMap.isEmpty(), statusMap.toString());
   }

   private MVStatus newStatus(MVDef def) throws Exception {
      Constructor<MVStatus> constructor =
         MVStatus.class.getDeclaredConstructor(MVDef.class, String.class);
      constructor.setAccessible(true);
      names.add(def.getName());
      return constructor.newInstance(def, "");
   }

   /**
    * Run the registration of a background create that goes to a scheduler, as MVSupportService
    * does after createMV0 found a scheduler node (Cluster.isSchedulerRunning()).
    */
   private void scheduleInBackground(MVDef def) throws Exception {
      Cluster cluster = mock(Cluster.class);
      when(cluster.isSchedulerRunning()).thenReturn(true);
      SecurityEngine security = mock(SecurityEngine.class);
      when(security.isSecurityEnabled()).thenReturn(false);
      ScheduleManager scheduleManager = mock(ScheduleManager.class);
      MVSupportService service = new MVSupportService(MVManager.getManager(), security,
                                                      scheduleManager, cluster);

      MVStatus status = newStatus(def);

      Method method = MVSupportService.class.getDeclaredMethod(
         "createMVBackground0", List.class, Principal.class);
      method.setAccessible(true);
      Principal principal = new SRPrincipal(new IdentityID("tester", "host-org"));
      method.invoke(service, new ArrayList<>(List.of(status)), principal);

      verify(scheduleManager, atLeastOnce()).setScheduleTask(
         anyString(), any(inetsoft.sree.schedule.ScheduleTask.class), eq(principal));
   }

   private static MVDef newDef(String table, String mvTable) throws Exception {
      ColumnRef col = new ColumnRef(new AttributeRef(null, "BIG"));
      col.setDataType(XSchema.LONG);
      List<MVColumn> cols = new ArrayList<>();
      cols.add(new MVColumn(col));

      Worksheet ws = new Worksheet();
      ws.addAssembly(new EmbeddedTableAssembly(ws, mvTable));

      MVDef def = new MVDef();
      def.setMVName("vs1_" + table + "_1_0_host-org");
      def.setVsId(VS_ID);
      def.setWsId(WS_ID);
      set(def, "tname", mvTable);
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

   private static final String VS_ID = "1^128^__NULL__^vs1^host-org";
   private static final String WS_ID = "1^2^__NULL__^ws1^host-org";
   private final List<String> names = new ArrayList<>();
   private Principal oldPrincipal;
   private Principal oldContextPrincipal;
}
