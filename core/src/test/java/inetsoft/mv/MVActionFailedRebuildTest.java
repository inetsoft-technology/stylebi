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
import inetsoft.mv.data.MVStorage;
import inetsoft.report.composition.WorksheetWrapper;
import inetsoft.sree.internal.cluster.Cluster;
import inetsoft.sree.internal.cluster.SimpleMessage;
import inetsoft.sree.schedule.MVAction;
import inetsoft.storage.BlobStorageManager;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.util.CancelledException;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.AdditionalAnswers;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.io.*;
import java.io.Serializable;
import java.lang.reflect.Field;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #85635: a scheduled rebuild of an existing MV that throws must be stored as unsuccessful,
 * so every node and a restart read the MV as failed, but a cancel, a deleted MV and a failure
 * after the build must not.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  MVActionFailedRebuildTest.StorageConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVActionFailedRebuildTest {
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
   void aFailedScheduledRebuildIsStoredUnsuccessful() throws Exception {
      MVDef def = addDef("FAIL");
      long updated = def.getLastUpdateTime();
      MVAction action = nameOnly(def);

      Result result = run(action, () -> {
         throw new RuntimeException("db down");
      });

      assertEquals("db down", result.error.getMessage(), "the original exception is reported");
      MVDef stored = reload(def.getName());
      assertFalse(stored.isSuccess(), "every node and a restart read the MV as failed");
      assertEquals(updated, stored.getLastUpdateTime(), "the data of the last build is kept");
      assertEquals(2, result.messages, "the generating and the failed state are announced");
   }

   @Test
   void aFailedBuildOfAnActionHoldingAStaleDefChangesTheStoredDef() throws Exception {
      MVDef def = addDef("STALE");
      // not the cached instance, as an action created from a task XML holds
      MVAction action = new MVAction((MVDef) def.clone());

      run(action, () -> {
         throw new RuntimeException("db down");
      });

      assertFalse(reload(def.getName()).isSuccess());
   }

   @Test
   void aFailureOfThePersistenceDoesNotReplaceTheBuildException() throws Exception {
      MVDef def = addDef("SAVEFAIL");
      MVAction action = nameOnly(def);

      try(MockedStatic<MVManager> mgrStatic = mockStatic(MVManager.class, CALLS_REAL_METHODS)) {
         MVManager spy = spy(MVManager.getManager());
         doThrow(new RuntimeException("storage down")).when(spy).add(any(MVDef.class));
         mgrStatic.when(MVManager::getManager).thenReturn(spy);

         Result result = run(action, () -> {
            throw new RuntimeException("db down");
         });

         assertEquals("db down", result.error.getMessage());
      }
   }

   @Test
   void aCancelledBuildIsNotAFailure() throws Exception {
      MVDef def = addDef("CANCEL1");
      MVAction action = nameOnly(def);

      Result result = run(action, () -> {
         throw new CancelledException();
      });

      assertNull(result.error, "a cancel is not reported as an error");
      assertTrue(MVManager.getManager().get(def.getName()).isSuccess(),
                 "the cached flag createMV cleared is restored");
      assertTrue(reload(def.getName()).isSuccess());
      assertEquals(1, result.messages);
   }

   @Test
   void aCancellationExceptionIsNotAFailure() throws Exception {
      MVDef def = addDef("CANCEL2");
      MVAction action = nameOnly(def);

      // what the future of a separate scheduler throws after cancel
      run(action, () -> {
         throw new CancellationException();
      });

      assertTrue(MVManager.getManager().get(def.getName()).isSuccess(),
                 "the cached flag createMV cleared is restored");
      assertTrue(reload(def.getName()).isSuccess());
   }

   @Test
   void anExceptionAfterCancelIsNotAFailure() throws Exception {
      MVDef def = addDef("CANCEL3");
      MVAction action = nameOnly(def);

      // the scheduler answers an interrupt with a message that becomes a plain exception
      run(action, () -> {
         action.cancel();
         throw new RuntimeException("MV Creation cancelled: " + def.getName());
      });

      assertTrue(MVManager.getManager().get(def.getName()).isSuccess(),
                 "the cached flag createMV cleared is restored");
      assertTrue(reload(def.getName()).isSuccess());
   }

   @Test
   void aCancelledIncrementalUpdateStaysAFailure() throws Exception {
      MVDef def = addDef("INCR");
      MVAction action = nameOnly(def);

      // the data may be not in sync, so the MV is not used until the next build
      run(action, () -> {
         action.cancel();
         throw new RuntimeException(
            "Materialization of viewsheet 'vs1' failed: MV incremental cancelled, the data " +
            "may be not in sync.");
      });

      assertFalse(reload(def.getName()).isSuccess());
   }

   @Test
   void anMVDeletedDuringAFailedBuildIsNotAddedAgain() throws Exception {
      MVDef def = addDef("DELETED");
      MVAction action = nameOnly(def);

      run(action, () -> {
         MVManager.getManager().remove(MVManager.getManager().get(def.getName()));
         throw new RuntimeException("db down");
      });

      assertNull(MVManager.getManager().get(def.getName()));
   }

   @Test
   void aFailureAfterASuccessfulBuildIsNotAFailedBuild() throws Exception {
      MVDef def = addDef("POST");
      MVAction action = nameOnly(def);

      try(MockedStatic<SharedMVUtil> shared = mockStatic(SharedMVUtil.class)) {
         shared.when(() -> SharedMVUtil.shareCreatedMV(any(MVDef.class)))
            .thenThrow(new RuntimeException("share failed"));

         Result result = run(action, () -> true);

         assertEquals("share failed", result.error.getMessage());
      }

      assertTrue(reload(def.getName()).isSuccess(), "the new MV was built and saved");
   }

   @Test
   void aLaterSuccessfulBuildMakesTheMVSuccessfulAgain() throws Exception {
      MVDef def = addDef("RECOVER");

      run(nameOnly(def), () -> {
         throw new RuntimeException("db down");
      });
      assertFalse(reload(def.getName()).isSuccess());

      Result result = run(nameOnly(def), () -> true);

      assertNull(result.error);
      assertTrue(reload(def.getName()).isSuccess());
   }

   private interface Creation {
      boolean create() throws Exception;
   }

   private static final class Result {
      Exception error;
      int messages;
   }

   /**
    * Run the action with a creator that does what the creation says, and count the change
    * messages the action sent to the cluster.
    */
   private static Result run(MVAction action, Creation creation) throws Exception {
      Result result = new Result();
      Cluster cluster = mock(Cluster.class, AdditionalAnswers.delegatesTo(Cluster.getInstance()));

      try(MockedStatic<MVTool> tool = mockStatic(MVTool.class, CALLS_REAL_METHODS);
          MockedStatic<Cluster> clusterStatic = mockStatic(Cluster.class))
      {
         clusterStatic.when(Cluster::getInstance).thenReturn(cluster);
         tool.when(() -> MVTool.newMVCreator(any(MVDef.class))).thenAnswer(inv -> {
            MVCreator creator = mock(MVCreator.class);
            when(creator.create()).thenAnswer(i -> creation.create());
            return creator;
         });

         try {
            action.run(null);
         }
         catch(Exception ex) {
            result.error = ex;
         }
      }

      ArgumentCaptor<Serializable> captor = ArgumentCaptor.forClass(Serializable.class);
      verify(cluster, atLeast(0)).sendMessage(captor.capture());
      result.messages = (int) captor.getAllValues().stream()
         .filter(m -> m instanceof SimpleMessage).count();
      return result;
   }

   /** An action as the job store gives it: it knows the name of the MV only. */
   private static MVAction nameOnly(MVDef def) throws Exception {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();

      try(ObjectOutputStream out = new ObjectOutputStream(bytes)) {
         out.writeObject(new MVAction(def));
      }

      try(ObjectInputStream in =
             new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray())))
      {
         return (MVAction) in.readObject();
      }
   }

   /** The def as another node or a restart reads it: from the storage, not from the cache. */
   private static MVDef reload(String name) throws Exception {
      MVManager mgr = MVManager.getManager();
      Field mvs = MVManager.class.getDeclaredField("mvs");
      mvs.setAccessible(true);
      Field cache = MVDefMap.class.getDeclaredField("cache");
      cache.setAccessible(true);
      ((Map<?, ?>) cache.get(mvs.get(mgr))).clear();
      return mgr.get(name);
   }

   private MVDef addDef(String table) throws Exception {
      MVDef def = newDef(table);
      def.setSuccess(true);
      def.updateLastUpdateTime(1234L);
      MVManager.getManager().add(def, false);
      names.add(def.getName());
      return def;
   }

   private static MVDef newDef(String table) throws Exception {
      ColumnRef big = new ColumnRef(new AttributeRef(null, "BIG"));
      big.setDataType(XSchema.LONG);
      List<MVColumn> cols = new ArrayList<>();
      cols.add(new MVColumn(big));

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

   private static final String VS_ID = "1^128^__NULL__^vs1^host-org";
   private static final String WS_ID = "1^2^__NULL__^ws1^host-org";
   private final List<String> names = new ArrayList<>();
   private Principal oldPrincipal;
   private Principal oldContextPrincipal;
}
