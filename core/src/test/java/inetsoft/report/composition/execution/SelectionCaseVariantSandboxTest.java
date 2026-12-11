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

import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.SelectionListVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.SelectionVSUtil;
import inetsoft.uql.util.XEmbeddedTable;
import inetsoft.util.ThreadContext;
import inetsoft.util.Tool;
import inetsoft.web.viewsheet.event.OpenViewsheetEvent;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.security.Principal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Bug #83527: through the real {@code ViewsheetSandbox.genRealtimeTableMetaData} path, an embedded
 * table (evaluated in memory, so the pushdown probe flags the metadata) must associate the rows of
 * a case variant of the selected string, as the table filter shows them. Two storms of different
 * years get names that differ only by case.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("core")
class SelectionCaseVariantSandboxTest {
   @BeforeEach
   void setUp() {
      oldPrincipal = ThreadContext.getContextPrincipal();
      oldSensitive = SreeEnv.getProperty("string.compare.casesensitive");
      caseSensitive("false");
      AssetDataCache.getCache().clear();
   }

   @AfterEach
   void restore() {
      ThreadContext.setContextPrincipal(oldPrincipal);
      caseSensitive(oldSensitive);
   }

   private static void caseSensitive(String value) {
      if(value == null) {
         SreeEnv.remove("string.compare.casesensitive");
      }
      else {
         SreeEnv.setProperty("string.compare.casesensitive", value);
      }

      Tool.invalidateCaseSensitive();
   }

   @Test
   void embeddedTableAssociatesCaseVariants() throws Exception {
      Setup s = prepare();
      click(s.box, s.nameList, s.name1);

      // the table filter keeps the rows of both spellings, so both years are compatible
      assertTrue(isCompatible(state(s.yearList, s.year1)));
      assertTrue(isCompatible(state(s.yearList, s.year2)),
                 "the year of the case variant must be compatible: " + state(s.yearList, s.year2));
   }

   @Test
   void caseSensitiveStaysExact() throws Exception {
      caseSensitive("true");
      Setup s = prepare();
      click(s.box, s.nameList, s.name1);

      assertTrue(isCompatible(state(s.yearList, s.year1)));
      assertTrue(isExcluded(state(s.yearList, s.year2)));
   }

   /** Rename every row of a storm of another year to a case variant of the first storm. */
   private Setup prepare() throws Exception {
      RuntimeViewsheet rvs = vsResource.getRuntimeViewsheet();
      Setup s = new Setup();
      s.box = rvs.getViewsheetSandbox().orElseThrow();
      Viewsheet vs = s.box.getViewsheet();
      String table = ((TableVSAssembly) vs.getAssembly("TableView1")).getSourceInfo().getSource();
      Object assembly = vs.getBaseWorksheet().getAssembly("Query1");

      while(assembly instanceof MirrorTableAssembly) {
         assembly = ((MirrorTableAssembly) assembly).getTableAssembly();
      }

      XEmbeddedTable data = ((EmbeddedTableAssembly) assembly).getEmbeddedData();
      Map<String, Integer> cols = new HashMap<>();

      for(int c = 0; c < data.getColCount(); c++) {
         cols.put(String.valueOf(data.getObject(0, c)), c);
      }

      int ncol = cols.get("name");
      int ycol = cols.get("year");
      int first = -1;
      int other = -1;

      for(int r = 1; data.moreRows(r); r++) {
         Object n = data.getObject(r, ncol);
         Object y = data.getObject(r, ycol);

         if(n == null || y == null) {
            continue;
         }

         if(first < 0) {
            first = r;
         }
         else if(!Tool.getDataString(y).equals(Tool.getDataString(data.getObject(first, ycol)))) {
            other = r;
            break;
         }
      }

      assertTrue(other > 0, "no storm of another year in the test data");
      s.name1 = Tool.getDataString(data.getObject(first, ncol));
      s.year1 = Tool.getDataString(data.getObject(first, ycol));
      s.year2 = Tool.getDataString(data.getObject(other, ycol));
      Object name2 = data.getObject(other, ncol);
      String variant = s.name1.equals(s.name1.toLowerCase()) ? s.name1.toUpperCase() :
         s.name1.toLowerCase();
      assertNotEquals(s.name1, variant);

      for(int r = 1; data.moreRows(r); r++) {
         if(name2.equals(data.getObject(r, ncol))) {
            data.setObject(r, ncol, variant);
         }
      }

      s.nameList = addList(vs, "NameList", table, "name");
      s.yearList = addList(vs, "YearList", table, "year");
      s.box.lockWrite();

      try {
         s.box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
      }
      finally {
         s.box.unlockWrite();
      }

      return s;
   }

   private static SelectionListVSAssembly addList(Viewsheet vs, String name, String table,
                                                  String col)
   {
      SelectionListVSAssembly selection = new SelectionListVSAssembly(vs, name);
      SelectionListVSAssemblyInfo info = (SelectionListVSAssemblyInfo) selection.getInfo();
      info.setTableName(table);
      info.setDataRef(new ColumnRef(new AttributeRef(null, col)));
      vs.addAssembly(selection);
      return selection;
   }

   private static void click(ViewsheetSandbox box, SelectionListVSAssembly list, String value)
      throws Exception
   {
      box.lockWrite();

      try {
         SelectionList slist = (SelectionList) list.getSelectionList().clone();
         boolean found = false;

         for(SelectionValue svalue : slist.getSelectionValues()) {
            if(value.equals(svalue.getValue())) {
               svalue.setSelected(true);
               svalue.setExcluded(false);
               found = true;
            }
         }

         assertTrue(found, value + " not in " + list.getName());
         slist.setSelectionValues(
            SelectionVSUtil.shrinkSelectionValues(list, slist.getSelectionValues()));
         int hint = list.setStateSelectionList(slist);
         box.processChange(list.getAbsoluteName(), hint, new ChangedAssemblyList(true));
      }
      finally {
         box.unlockWrite();
      }
   }

   private static int state(SelectionListVSAssembly list, String value) {
      SelectionList slist = list.getSelectionList();

      for(int i = 0; i < slist.getSelectionValueCount(); i++) {
         if(value.equals(slist.getSelectionValue(i).getValue())) {
            return slist.getSelectionValue(i).getState();
         }
      }

      fail(value + " not in " + list.getName());
      return -1;
   }

   private static boolean isCompatible(int state) {
      return (state & SelectionValue.STATE_COMPATIBLE) != 0;
   }

   private static boolean isExcluded(int state) {
      return (state & SelectionValue.STATE_EXCLUDED) != 0;
   }

   private static final class Setup {
      ViewsheetSandbox box;
      SelectionListVSAssembly nameList;
      SelectionListVSAssembly yearList;
      String name1;
      String year1;
      String year2;
   }

   private static OpenViewsheetEvent openViewsheetEvent() {
      OpenViewsheetEvent event = new OpenViewsheetEvent();
      event.setEntryId("1^128^__NULL__^EmbeddedVS1^host-org");
      event.setViewer(true);
      return event;
   }

   @RegisterExtension
   RuntimeViewsheetExtension vsResource = new RuntimeViewsheetExtension(openViewsheetEvent());
   private Principal oldPrincipal;
   private String oldSensitive;
}
