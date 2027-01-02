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
import inetsoft.test.*;
import inetsoft.uql.XTable;
import inetsoft.uql.asset.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.viewsheet.*;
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
 * Bug #85839: a viewsheet's onInit script that sets {@code selectedObjects} of a selection tree
 * runs before the tree's data is built. After the open (onInit, then the reset it triggers) the
 * tree must have the value selected and a table on the same data must be filtered by it.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, IntegrationTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome(importResources = "/inetsoft/report/composition/EmbeddedVS1.zip")
@Tag("core")
class SelectionTreeOnInitSelectedObjectsTest {
   @BeforeEach
   void setUp() {
      oldPrincipal = ThreadContext.getContextPrincipal();
      AssetDataCache.getCache().clear();
   }

   @AfterEach
   void restore() {
      ThreadContext.setContextPrincipal(oldPrincipal);
   }

   @Test
   void onInitSelectedObjectsSelectsTheTreeAndFiltersTheTable() throws Exception {
      RuntimeViewsheet rvs = vsResource.getRuntimeViewsheet();
      ViewsheetSandbox box = rvs.getViewsheetSandbox().orElseThrow();
      Viewsheet vs = box.getViewsheet();
      String table = ((TableVSAssembly) vs.getAssembly("TableView1")).getSourceInfo().getSource();
      Set<String> allYears = getYears(box);
      assertTrue(allYears.size() > 1, "the data must have more than one year: " + allYears);
      String year = allYears.iterator().next();

      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(vs, "YearTree");
      tree.setTableName(table);
      tree.setDataRefs(new DataRef[] { new ColumnRef(new AttributeRef(null, "year")) });
      vs.addAssembly(tree);
      // a freshly opened viewsheet has no tree data when onInit runs (the data is not saved)
      tree.setCompositeSelectionValue(null);
      tree.setStateCompositeSelectionValue(null);

      vs.getViewsheetInfo().setScriptEnabled(true);
      vs.getViewsheetInfo().setOnInit("YearTree.selectedObjects = ['" + year + "'];");

      box.lockWrite();

      try {
         // runs onInit again, then resets all assemblies, as opening the viewsheet does
         box.resetAll(new ChangedAssemblyList());
      }
      finally {
         box.unlockWrite();
      }

      assertNull(tree.getScriptSelectedValues(), "the onInit value must have been applied");
      List<String> selected = new ArrayList<>();

      for(Object obj : tree.getSelectedObjects()) {
         selected.add(Tool.getDataString(obj));
      }

      assertEquals(List.of(year), selected);
      assertNotNull(tree.getConditionList(), "the tree must filter the data");
      Set<String> years = getYears(box);
      assertEquals(Set.of(year), years, "the table must show only the onInit year");
   }

   private static Set<String> getYears(ViewsheetSandbox box) throws Exception {
      XTable data = (XTable) box.getData("TableView1");
      assertNotNull(data);
      int col = -1;

      for(int c = 0; c < data.getColCount(); c++) {
         if("year".equals(Tool.getDataString(data.getObject(0, c)))) {
            col = c;
         }
      }

      assertTrue(col >= 0, "TableView1 has no year column");
      Set<String> years = new TreeSet<>();

      for(int r = data.getHeaderRowCount(); data.moreRows(r); r++) {
         Object year = data.getObject(r, col);

         if(year != null) {
            years.add(Tool.getDataString(year));
         }
      }

      assertFalse(years.isEmpty(), "TableView1 has no rows");
      return years;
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
}
