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
package inetsoft.report.composition.execution;

import inetsoft.report.TableLens;
import inetsoft.report.composition.VSTableLens;
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.report.script.viewsheet.OutputVSAScriptable;
import inetsoft.test.*;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.util.LockRestoreException;
import inetsoft.util.script.ScriptException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A failure of an assembly's update, which runs before its query, is not cached as no data:
 * every read fails the same way until the cause is gone. A failure of the query itself is
 * still cached, see {@link ViewsheetSandboxStallCacheTest} and
 * {@link ViewsheetSandboxStopCacheTest}.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class,
                                  LibManagerTestConfiguration.class,
                                  PluginsTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ViewsheetSandboxUpdateFailureCacheTest {
   /**
    * A text whose data value fails: every read fails, no query runs, and the read after the
    * value is fixed runs the query without a reset.
    */
   @Test
   void getDataFailsEveryReadWhileADataValueFails() throws Exception {
      ViewsheetSandbox box = sandbox();
      TextVSAssembly text = (TextVSAssembly) box.getViewsheet().getAssembly("Text1");
      text.setTextValue(FAILING);
      VSAQuery query = Mockito.mock(VSAQuery.class);
      Mockito.when(query.getData()).thenReturn(42);

      try(MockedStatic<VSAQuery> st = mockQuery(query)) {
         for(int i = 1; i <= 3; i++) {
            assertThrows(ScriptException.class, () -> box.getData("Text1"), "read " + i);
            assertNull(dmap(box).get("Text1", DataMap.NORMAL), "nothing cached after read " + i);
         }

         Mockito.verify(query, Mockito.never()).getData();

         text.setTextValue("ok");
         assertEquals(42, box.getData("Text1"));
         Mockito.verify(query, Mockito.times(1)).getData();
      }
   }

   /**
    * A table whose column refresh fails in the update: every view table read fails with the
    * same exception type, and neither the view table nor the data is cached.
    */
   @Test
   void getVSTableLensFailsEveryReadWhileTheColumnRefreshFails() throws Exception {
      ViewsheetSandbox box = sandbox();
      AtomicBoolean failing = new AtomicBoolean(true);
      DataVSAQuery query = tableQuery();
      Mockito.when(query.getDefaultColumnSelection()).thenAnswer(inv -> {
         if(failing.get()) {
            throw new ColumnNotFoundException("Column not found: gone");
         }

         return new ColumnSelection();
      });

      try(MockedStatic<VSAQuery> st = mockQuery(query)) {
         for(int i = 1; i <= 3; i++) {
            assertThrows(ColumnNotFoundException.class,
                         () -> box.getVSTableLens("Table1", false), "read " + i);
            assertNull(dmap(box).get("Table1", DataMap.VSTABLE), "no view table after read " + i);
            assertNull(dmap(box).get("Table1", DataMap.NORMAL), "no data after read " + i);
         }

         failing.set(false);
         VSTableLens lens = box.getVSTableLens("Table1", false);
         assertNotNull(lens);
         assertEquals(3, lens.getRowCount());
      }
   }

   /**
    * A crosstab whose data value fails: every view table read fails with the script error.
    */
   @Test
   void getVSTableLensFailsEveryReadWhileACrosstabValueFails() throws Exception {
      ViewsheetSandbox box = sandbox();
      CrosstabVSAssembly crosstab =
         (CrosstabVSAssembly) box.getViewsheet().getAssembly("Crosstab1");
      crosstab.getVSCrosstabInfo().setRowTotalVisibleValue(FAILING);
      DataVSAQuery query = tableQuery();

      try(MockedStatic<VSAQuery> st = mockQuery(query)) {
         for(int i = 1; i <= 3; i++) {
            assertThrows(ScriptException.class,
                         () -> box.getVSTableLens("Crosstab1", false), "read " + i);
            assertNull(dmap(box).get("Crosstab1", DataMap.VSTABLE),
                       "no view table after read " + i);
         }

         Mockito.verify(query, Mockito.never()).getData();

         crosstab.getVSCrosstabInfo().setRowTotalVisibleValue("false");
         VSTableLens lens = box.getVSTableLens("Crosstab1", false);
         assertNotNull(lens);
         assertEquals(3, lens.getRowCount());
      }
   }

   /**
    * A table whose column refresh loses the sandbox lock: the read fails with the same
    * exception, nothing is cached, and the next read gets the data.
    */
   @Test
   void getDataDoesNotCacheALockLostInTheColumnRefresh() throws Exception {
      ViewsheetSandbox box = sandbox();
      AtomicBoolean failing = new AtomicBoolean(true);
      DataVSAQuery query = tableQuery();
      Mockito.when(query.getDefaultColumnSelection()).thenAnswer(inv -> {
         if(failing.getAndSet(false)) {
            throw new LockRestoreException("lock lost");
         }

         return new ColumnSelection();
      });

      try(MockedStatic<VSAQuery> st = mockQuery(query)) {
         assertThrows(LockRestoreException.class, () -> box.getData("Table1"));
         assertNull(dmap(box).get("Table1", DataMap.NORMAL), "nothing cached");
         assertNotNull(box.getData("Table1"), "the next read gets the data");
      }
   }

   /**
    * A script reading the value of an output whose data value fails gets null, and gets the
    * data once the value works, without a reset.
    */
   @Test
   void outputValueGetsTheDataOnceItsDataValueWorks() throws Exception {
      ViewsheetSandbox box = sandbox();
      TextVSAssembly text = (TextVSAssembly) box.getViewsheet().getAssembly("Text1");
      text.setTextValue(FAILING);
      VSAQuery query = Mockito.mock(VSAQuery.class);
      Mockito.when(query.getData()).thenReturn(42);
      OutputVSAScriptable scriptable = new OutputVSAScriptable(box);
      scriptable.setAssembly("Text1");

      try(MockedStatic<VSAQuery> st = mockQuery(query)) {
         for(int i = 1; i <= 2; i++) {
            assertNull(scriptable.getMember("value"), "read " + i);
            assertNull(dmap(box).get("Text1", DataMap.NORMAL), "nothing cached after read " + i);
         }

         text.setTextValue("ok");
         assertEquals(42, scriptable.getMember("value"));
      }
   }

   private static DataVSAQuery tableQuery() throws Exception {
      DataVSAQuery query = Mockito.mock(DataVSAQuery.class);
      Mockito.when(query.getData()).thenReturn(lens());
      Mockito.when(query.getViewTableLens(Mockito.any()))
         .thenAnswer(inv -> new VSTableLens(inv.getArgument(0)));
      return query;
   }

   private static TableLens lens() {
      return new DefaultTableLens(new Object[][] { { "a", "b" }, { 1, 10 }, { 2, 20 } });
   }

   private static ViewsheetSandbox sandbox() {
      Viewsheet vs = new Viewsheet();
      vs.addAssembly(new TextVSAssembly(vs, "Text1"));
      vs.addAssembly(new TableVSAssembly(vs, "Table1"));
      vs.addAssembly(new CrosstabVSAssembly(vs, "Crosstab1"));
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
                                        AssetEntry.Type.VIEWSHEET, "UpdateFailureCache", null);
      return new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
   }

   private static MockedStatic<VSAQuery> mockQuery(VSAQuery query) {
      MockedStatic<VSAQuery> st = Mockito.mockStatic(VSAQuery.class, Mockito.CALLS_REAL_METHODS);
      st.when(() -> VSAQuery.createVSAQuery(Mockito.any(), Mockito.any(), Mockito.anyInt()))
         .thenReturn(query);
      return st;
   }

   private static DataMap dmap(ViewsheetSandbox box) throws Exception {
      Field f = ViewsheetSandbox.class.getDeclaredField("dmap");
      f.setAccessible(true);
      return (DataMap) f.get(box);
   }

   // fails: no such variable in the script scope
   private static final String FAILING = "=noSuchThing.value";
}
