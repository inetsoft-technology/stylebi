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
import inetsoft.report.lens.DefaultTableLens;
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
import org.mockito.MockedStatic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Bug #82941: the MV stores a measure as a double, so an MV whose long measure reaches 2^53 is
 * not used. An MV built by {@link MVAction} (EM, API, schedule) persists the def it was given,
 * not the copy the build put the column range on, so the check must still find the values in
 * the MV file: after a build, for an MV built before the fix, and after an incremental update
 * appended values of 2^53 or more.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class,
                                  MVActionInexactMVTest.StorageConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class MVActionInexactMVTest {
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
   void tearDown() throws Exception {
      MVManager mgr = MVManager.getManager();

      for(String name : names) {
         MVDef def = mgr.get(name);

         if(def != null) {
            mgr.remove(def);
         }

         try {
            MVStorage.getInstance().remove(MVStorage.getFile(name));
         }
         catch(Exception ignore) {
            // not built
         }
      }

      ThreadContext.setPrincipal(oldPrincipal);
      ThreadContext.setContextPrincipal(oldContextPrincipal);
   }

   @Test
   void anMVBuiltByMVActionWithALongMeasureBeyond2Pow53IsNotUsed() throws Exception {
      MVDef def = createByMVAction("BIG", P53, P53, P53 + 1, P53 + 2, P53 + 3, P53 - 1);
      MVDef stored = MVManager.getManager().get(def.getName());

      // the def MVAction persists has no range, the range is only in the MV file
      assertNull(stored.getColumns().get(0).getOriginalMax());
      assertNull(findMV("BIG"), "an MV with rounded long values is not used");
   }

   @Test
   void anMVBuiltByMVActionWithLongsADoubleHoldsIsUsed() throws Exception {
      // control: the same build and lookup, the MV is used
      MVDef def = createByMVAction("SMALL", 1L, P53 - 1, -(P53 - 1));
      MVDef found = findMV("SMALL");

      assertNotNull(found);
      assertEquals(def.getName(), found.getName());
   }

   @Test
   void anAppendBeyond2Pow53StopsTheUseOfTheMV() throws Exception {
      createByMVAction("APPEND", 1L, 2L, 3L);
      assertNotNull(findMV("APPEND"), "the MV is used before the append");

      append("APPEND", P53 + 3);

      assertNull(findMV("APPEND"), "an MV with appended rounded long values is not used");
   }

   @Test
   void anAppendOfSmallValuesKeepsTheMVUnused() throws Exception {
      // the append resets the range of the file def to the appended rows only
      createByMVAction("APPEND2", P53 + 3, 1L);
      assertNull(findMV("APPEND2"));

      append("APPEND2", 4L, 5L);

      assertNull(findMV("APPEND2"), "the earlier blocks still hold rounded long values");
   }

   @Test
   void aSubMVBuiltByMVActionWithALongMeasureBeyond2Pow53IsNotUsed() throws Exception {
      // getSubMV (sub MV of a mirror or child table) applies the same check
      sub = true;
      MVDef small = createByMVAction("SUBSMALL", 1L, P53 - 1);
      createByMVAction("SUBBIG", P53 - 1, P53 + 1, P53 + 3);
      MVManager mgr = MVManager.getManager();
      AssetEntry entry = AssetEntry.createAssetEntry(VS_ID);

      MVDef found = mgr.getSubMV(entry, "SUBSMALL", null, null);
      assertNotNull(found, "a sub MV with exact long values is used");
      assertEquals(small.getName(), found.getName());
      assertNull(mgr.getSubMV(entry, "SUBBIG", null, null),
                 "a sub MV with rounded long values is not used");
   }

   /** Bug #85328: the source viewsheet of the MV does not exist, so nothing is built. */
   @Test
   void anMVActionWhichBuildsNothingLeavesTheDefUnsuccessful() throws Exception {
      MVDef def = newDef("ORPHAN");
      long updated = def.getLastUpdateTime();
      MVManager mgr = MVManager.getManager();
      mgr.add(def, false);
      names.add(def.getName());

      // the real creator returns false, the task does not fail
      new MVAction(def).run(null);

      MVDef stored = mgr.get(def.getName());
      assertFalse(stored.isSuccess());
      assertEquals(updated, stored.getLastUpdateTime());
   }

   @Test
   void aCreatorCancelledBeforeItBuildsIsACancellation() throws Exception {
      MVDef def = newDef("CANCEL");
      MVManager mgr = MVManager.getManager();
      mgr.add(def, false);
      names.add(def.getName());

      try(MockedStatic<MVTool> tool = mockStatic(MVTool.class, CALLS_REAL_METHODS)) {
         MVCreator creator = mock(MVCreator.class);
         when(creator.isCancelled()).thenReturn(true);
         tool.when(() -> MVTool.newMVCreator(any(MVDef.class))).thenReturn(creator);

         Method create = MVAction.class.getDeclaredMethod("createMV", Principal.class,
                                                          MVDef.class);
         create.setAccessible(true);
         InvocationTargetException e = assertThrows(
            InvocationTargetException.class,
            () -> create.invoke(new MVAction(def), null, def));
         assertInstanceOf(CancelledException.class, e.getCause());
      }
   }

   /**
    * Create the MV the way MVAction does it for EM, the API and schedule tasks: the def is
    * added, MVAction clones it, fills the clone from storage and builds it, then persists the
    * def it was given. The creator builds on the def it gets and saves the MV file after its
    * blocks are built, as MVSingleDispatcher does.
    */
   private MVDef createByMVAction(String table, Long... values) throws Exception {
      MVManager mgr = MVManager.getManager();
      MVDef def = newDef(table);
      set(def, "sub", sub);
      def.setSuccess(false);
      mgr.add(def, false);
      names.add(def.getName());
      runMVAction(def, built -> build(built, null, values));
      return def;
   }

   /**
    * Append rows by an MVAction (an incremental update of a schedule task): the creator gets
    * MVAction's clone of the stored def, LocalMVIncremental shares the MV file def's columns
    * with it (MVIncremental) and appends to the stored MV, then MVAction persists its def.
    */
   private void append(String table, Long... values) throws Exception {
      MVDef def = MVManager.getManager().get(defName(table));

      runMVAction(def, built -> {
         MVIncremental incremental = new MVIncremental(built) {
            @Override
            public void update() {
            }

            @Override
            public void cancel() {
            }
         };

         build(incremental.mvdef, incremental.mv, values);
      });
   }

   private static void runMVAction(MVDef def, Build creation) throws Exception {
      MVAction action = new MVAction(def);

      try(MockedStatic<MVTool> tool = mockStatic(MVTool.class, CALLS_REAL_METHODS)) {
         tool.when(() -> MVTool.newMVCreator(any(MVDef.class))).thenAnswer(inv -> {
            MVDef built = inv.getArgument(0);
            MVCreator creator = mock(MVCreator.class);
            when(creator.create()).thenAnswer(i -> {
               creation.build(built);
               return true;
            });
            return creator;
         });

         Method create = MVAction.class.getDeclaredMethod("createMV", Principal.class,
                                                          MVDef.class);
         create.setAccessible(true);
         long previous = def.getLastUpdateTime();
         create.invoke(action, null, def);
         Method post = MVAction.class.getDeclaredMethod("postCreate", MVDef.class, long.class);
         post.setAccessible(true);
         post.invoke(action, def, previous);
      }
   }

   private interface Build {
      void build(MVDef def) throws Exception;
   }

   private static void build(MVDef def, MV omv, Long... values) throws Exception {
      Object[][] rows = new Object[values.length + 1][];
      rows[0] = new Object[] { "BIG" };

      for(int i = 0; i < values.length; i++) {
         rows[i + 1] = new Object[] { values[i] };
      }

      MVBuilder builder = new MVBuilder(new DefaultTableLens(rows), def, false, omv);
      Iterator<SubMV> subs = builder.getSubMVs();

      while(subs.hasNext()) {
         subs.next().dispose();
      }

      builder.getMV().save(MVStorage.getFile(def.getName()));
   }

   private static MVDef findMV(String table) {
      return MVManager.getManager().findMV(AssetEntry.createAssetEntry(VS_ID), table, null, null);
   }

   private static String defName(String table) {
      return "vs1_" + table + "_1_0_host-org";
   }

   private static MVDef newDef(String table) throws Exception {
      ColumnRef big = new ColumnRef(new AttributeRef(null, "BIG"));
      big.setDataType(XSchema.LONG);
      List<MVColumn> cols = new ArrayList<>();
      cols.add(new MVColumn(big));
      assertFalse(cols.get(0).isDimension(), "a long column is a measure");

      Worksheet ws = new Worksheet();
      ws.addAssembly(new EmbeddedTableAssembly(ws, table));

      MVDef def = new MVDef();
      def.setMVName(defName(table));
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

   private static final long P53 = 9007199254740992L; // 2^53
   private static final String VS_ID = "1^128^__NULL__^vs1^host-org";
   private static final String WS_ID = "1^2^__NULL__^ws1^host-org";
   private final List<String> names = new ArrayList<>();
   private boolean sub;
   private Principal oldPrincipal;
   private Principal oldContextPrincipal;
}
