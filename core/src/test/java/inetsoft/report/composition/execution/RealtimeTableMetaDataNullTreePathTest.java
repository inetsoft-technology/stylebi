/*
 * This file is part of StyleBI.
 * Copyright (C) 2025  InetSoft Technology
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

import inetsoft.report.lens.DefaultTableLens;
import inetsoft.test.*;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.SelectionVSAssembly;
import inetsoft.uql.viewsheet.internal.SelectionSet;
import inetsoft.sree.SreeEnv;
import inetsoft.util.Tool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Bug #83928: a selection tree node whose value is null (or an empty string, which the column
 * metadata folds into null) made the association of another list use the wrong rows. The tree
 * writes a null node into the selected paths as "__null__", but the metadata read a null value
 * as "null" when it rebuilt the path of a row, so the null node never matched (and a text value
 * "null" matched a real null node).
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RealtimeTableMetaDataNullTreePathTest {
   private static final String M = "/CHILD_SELECTION_EXISTS";
   private static final String N = "__null__";
   private static final String KEY2 = "SP^/^X2";
   private static final String KEY3 = "L1^/^L2^/^L3";
   private static final String[] C2 = { "SP", "X2", "GRP" };
   private static final String[] C3 = { "L1", "L2", "L3", "GRP" };

   private String oldSensitive;

   @BeforeEach
   void setUp() {
      oldSensitive = SreeEnv.getProperty("string.compare.casesensitive");
      caseSensitive("false");
   }

   @AfterEach
   void tearDown() {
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

   private static RealtimeTableMetaData metadata(String[] cols, Object[][] rows,
                                                 boolean inMemory)
   {
      DefaultTableLens table = new DefaultTableLens(rows.length + 1, cols.length);
      table.setHeaderRowCount(1);

      for(int c = 0; c < cols.length; c++) {
         table.setObject(0, c, cols[c]);
      }

      for(int r = 0; r < rows.length; r++) {
         for(int c = 0; c < cols.length; c++) {
            table.setObject(r + 1, c, rows[r][c]);
         }
      }

      RealtimeTableMetaData md = new RealtimeTableMetaData("t");
      md.setCaseInsensitiveSelection(inMemory);
      md.process(table, cols, new ArrayList<>());
      return md;
   }

   private static Set<String> association(String[] cols, Object[][] rows, boolean inMemory,
                                          String pathKey, Set<Object> level1, String... paths)
   {
      RealtimeTableMetaData md = metadata(cols, rows, inMemory);
      Map<String, Collection<Object>> sel = new HashMap<>();
      sel.put(SelectionVSAssembly.SELECTION_PATH + pathKey, new HashSet<>(List.of(paths)));
      sel.put(pathKey.split("\\^/\\^")[0], level1);
      AttributeRef grp = new AttributeRef(null, "GRP");
      grp.setDataType(XSchema.STRING);
      SelectionSet set = md.getAssociatedValues(
         "G", sel, new DataRef[] { grp }, null, new SelectionMeasureAggregation(false));
      Set<String> result = new TreeSet<>();

      for(Object o : set) {
         result.add(String.valueOf(o));
      }

      return result;
   }

   private static Set<Object> nullOnly() {
      Set<Object> set = new HashSet<>();
      set.add(null);
      return set;
   }

   private static Set<String> set(String... v) {
      return new TreeSet<>(Arrays.asList(v));
   }

   @Test
   void nullParentUsesItsOwnRows() {
      Object[][] rows = { { null, "x", "A" }, { null, "y", "B" }, { "P", "x", "C" } };

      for(boolean inMemory : new boolean[] { false, true }) {
         assertEquals(set("A"), association(C2, rows, inMemory, KEY2, nullOnly(),
                                            N, N + "/x", N + M, M), "inMemory=" + inMemory);
      }
   }

   @Test
   void nullParentWithTwoOfThreeChildren() {
      Object[][] rows = { { null, "x", "A" }, { null, "y", "B" }, { null, "z", "C" } };

      for(boolean inMemory : new boolean[] { false, true }) {
         assertEquals(set("A", "B"), association(C2, rows, inMemory, KEY2, nullOnly(),
                                                 N, N + "/x", N + "/y", N + M, M),
                      "inMemory=" + inMemory);
      }
   }

   @Test
   void nullChildUnderOrdinaryParent() {
      Object[][] rows = { { "P", null, "A" }, { "P", "y", "B" }, { "Q", null, "C" } };

      for(boolean inMemory : new boolean[] { false, true }) {
         assertEquals(set("A"), association(C2, rows, inMemory, KEY2, Set.of("P"),
                                            "P", "P/" + N, "P" + M, M), "inMemory=" + inMemory);
      }
   }

   @Test
   void nullChildUnderNullParent() {
      Object[][] rows = { { null, null, "A" }, { null, "y", "B" }, { "P", "x", "C" } };

      for(boolean inMemory : new boolean[] { false, true }) {
         assertEquals(set("A"), association(C2, rows, inMemory, KEY2, nullOnly(),
                                            N, N + "/" + N, N + M, M), "inMemory=" + inMemory);
      }
   }

   @Test
   void textNullParentIsNotTheNullParent() {
      Object[][] rows = { { "null", "x", "A" }, { "null", "y", "B" },
                          { null, "x", "C" }, { null, "y", "D" } };
      Set<Object> both = nullOnly();
      both.add("null");

      for(boolean inMemory : new boolean[] { false, true }) {
         String m = "inMemory=" + inMemory;
         // text "null" with child x, real null with child y
         assertEquals(set("A", "D"), association(C2, rows, inMemory, KEY2, both,
            "null", "null/x", "null" + M, N, N + "/y", N + M, M), m);
         // only the text "null" parent is selected
         assertEquals(set("A"), association(C2, rows, inMemory, KEY2, Set.of("null"),
            "null", "null/x", "null" + M, M), m);
      }
   }

   @Test
   void emptyStringParentIsFoldedIntoNull() {
      // the column metadata keeps '' and null as one item, the tree node of that item is null
      Object[][] rows = { { "", "x", "A" }, { "", "y", "B" }, { "P", "x", "C" } };

      for(boolean inMemory : new boolean[] { false, true }) {
         assertEquals(set("A"), association(C2, rows, inMemory, KEY2, nullOnly(),
                                            N, N + "/x", N + M, M), "inMemory=" + inMemory);
      }
   }

   @Test
   void ordinaryParentControl() {
      Object[][] rows = { { "P", "x", "A" }, { "P", "y", "B" }, { null, "x", "C" } };

      for(boolean inMemory : new boolean[] { false, true }) {
         assertEquals(set("A"), association(C2, rows, inMemory, KEY2, Set.of("P"),
                                            "P", "P/x", "P" + M, M), "inMemory=" + inMemory);
      }
   }

   @Test
   void nullAtSecondLevelOfThreeLevelTree() {
      Object[][] rows = {
         { "R", null, "p", "A" }, { "R", null, "q", "B" }, { "R", "y", "p", "C" },
         { "S", null, "p", "D" } };

      for(boolean inMemory : new boolean[] { false, true }) {
         String m = "inMemory=" + inMemory;
         // R -> null -> p
         assertEquals(set("A"), association(C3, rows, inMemory, KEY3, Set.of("R"),
            "R", "R/" + N, "R/" + N + "/p", "R" + M, "R/" + N + M, M), m);
         // R -> null, all of its leaves
         assertEquals(set("A", "B"), association(C3, rows, inMemory, KEY3, Set.of("R"),
            "R", "R/" + N, "R" + M, M), m);
      }
   }
}
