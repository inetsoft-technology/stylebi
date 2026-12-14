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
 * Bug #83897: with a multi level selection tree, picking one child of a parent whose value
 * contains a character that {@link Tool#byteEncode} changes ('&', '/', non-ASCII, ...) made the
 * association of another list ignore the child selection, because the "child selected" marker
 * of the parent was looked up by its encoded path while the tree stores the raw path.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RealtimeTableMetaDataTreeMarkerTest {
   private static final String M = "/CHILD_SELECTION_EXISTS";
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

   private static Set<String> association(RealtimeTableMetaData md, String pathKey,
                                          Set<Object> level1, String... paths)
   {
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

   /** selects child 'x' of the parent in a two level tree */
   private static Set<String> childX(Object[][] rows, String parent, boolean inMemory) {
      return association(metadata(C2, rows, inMemory), "SP^/^X2", Set.of(parent),
                         parent, parent + "/x", parent + M, M);
   }

   private static Set<String> set(String... v) {
      return new TreeSet<>(Arrays.asList(v));
   }

   private static final Object[][] BUG = {
      { "R&D", "x", "A" }, { "R&D", "y", "B" },
      { "Café", "x", "C" }, { "Café", "y", "D" }, { "Café", "z", "F" },
      { "Plain", "x", "F" }, { "Plain", "y", "G" } };

   @Test
   void specialCharParentsHonorTheChildSelection() {
      for(boolean inMemory : new boolean[] { false, true }) {
         String m = "inMemory=" + inMemory;
         assertEquals(set("A"), childX(BUG, "R&D", inMemory), m);
         assertEquals(set("C"), childX(BUG, "Café", inMemory), m);
         assertEquals(set("F"), childX(BUG, "Plain", inMemory), m);
      }
   }

   @Test
   void slashInParentOrLeaf() {
      Object[][] parentSlash = { { "A/B", "x", "A" }, { "A/B", "y", "B" }, { "A", "x", "C" } };
      Object[][] leafSlash = { { "P", "x", "A" }, { "P", "x/y", "B" }, { "P", "z", "C" } };

      for(boolean inMemory : new boolean[] { false, true }) {
         String m = "inMemory=" + inMemory;
         assertEquals(set("A"), childX(parentSlash, "A/B", inMemory), m);
         assertEquals(set("B"), association(
            metadata(C2, leafSlash, inMemory), "SP^/^X2", Set.of("P"),
            "P", "P/x/y", "P" + M, M), m);
         assertEquals(set("A"), association(
            metadata(C2, leafSlash, inMemory), "SP^/^X2", Set.of("P"),
            "P", "P/x", "P" + M, M), m);
      }
   }

   @Test
   void threeLevelTree() {
      Object[][] rows = {
         { "R&D", "x", "p", "A" }, { "R&D", "x", "q", "B" }, { "R&D", "y", "p", "C" },
         { "Plain", "x&y", "p", "D" }, { "Plain", "x&y", "q", "E" }, { "Plain", "z", "p", "F" } };

      for(boolean inMemory : new boolean[] { false, true }) {
         String m = "inMemory=" + inMemory;
         RealtimeTableMetaData md = metadata(C3, rows, inMemory);
         String key = "L1^/^L2^/^L3";
         // special character at level 1
         assertEquals(set("A"), association(md, key, Set.of("R&D"), "R&D", "R&D/x",
                                            "R&D/x/p", "R&D" + M, "R&D/x" + M, M), m);
         assertEquals(set("A", "B"), association(md, key, Set.of("R&D"), "R&D", "R&D/x",
                                                 "R&D" + M, M), m);
         // special character at level 2 only
         assertEquals(set("D"), association(md, key, Set.of("Plain"), "Plain", "Plain/x&y",
                                            "Plain/x&y/p", "Plain" + M, "Plain/x&y" + M, M), m);
      }
   }

   @Test
   void foldedVariantsOfASpecialCharParent() {
      Object[][] rows = { { "Café", "x", "C" }, { "Café", "y", "D" },
                          { "CAFÉ", "x", "G" }, { "CAFÉ", "y", "H" } };
      // the in memory condition treats Café and CAFÉ as one value, the database rule does not
      assertEquals(set("C", "G"), childX(rows, "Café", true));
      assertEquals(set("C"), childX(rows, "Café", false));
   }

   @Test
   void literalTextThatLooksEncodedDoesNotCollide() {
      Object[][] rows = { { "R&D", "x", "A" }, { "R&D", "y", "B" },
                          { "R~_26_~D", "x", "C" }, { "R~_26_~D", "y", "D" } };

      for(boolean inMemory : new boolean[] { false, true }) {
         String m = "inMemory=" + inMemory;
         RealtimeTableMetaData md = metadata(C2, rows, inMemory);
         assertEquals(set("A", "B", "C"), association(
            md, "SP^/^X2", Set.of("R&D", "R~_26_~D"),
            "R&D", "R~_26_~D", "R~_26_~D/x", "R~_26_~D" + M, M), m);
         assertEquals(set("A", "C", "D"), association(
            md, "SP^/^X2", Set.of("R&D", "R~_26_~D"),
            "R~_26_~D", "R&D", "R&D/x", "R&D" + M, M), m);
      }
   }
}
