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
import inetsoft.uql.Condition;
import inetsoft.uql.XCondition;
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
 * Bug #83527: selecting 'abc' in a selection list must make the items of another list that
 * belong to the rows of 'ABC' compatible, because the in memory condition that filters the table
 * treats 'abc' and 'ABC' as equal (string.compare.casesensitive=false). The association must
 * stay exact if the database applies the selection (the metadata is not marked in memory) and
 * for the case sensitive rule.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class RealtimeTableMetaDataCaseVariantTest {
   private static final String[] COLS = { "PRODUCT_ID", "VS", "GRP" };
   private static final String[] VS = { "abc", "abc", "ABC", "abc ", " abc", "", "abd" };
   private static final String[] GRP = { "A", "A", "B", "C", "F", "D", "G" };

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

   private static RealtimeTableMetaData metadata(boolean inMemory) {
      DefaultTableLens table = new DefaultTableLens(VS.length + 1, COLS.length);
      table.setHeaderRowCount(1);

      for(int c = 0; c < COLS.length; c++) {
         table.setObject(0, c, COLS[c]);
      }

      for(int r = 0; r < VS.length; r++) {
         table.setObject(r + 1, 0, r + 1);
         table.setObject(r + 1, 1, VS[r]);
         table.setObject(r + 1, 2, GRP[r]);
      }

      RealtimeTableMetaData md = new RealtimeTableMetaData("t");
      md.setCaseInsensitiveSelection(inMemory);
      md.process(table, new String[] { "VS", "GRP" }, new ArrayList<>());
      return md;
   }

   private static Set<String> association(RealtimeTableMetaData md, String sel) {
      return association(md, Map.of("VS", new HashSet<>(List.of(sel))));
   }

   private static Set<String> association(RealtimeTableMetaData md,
                                          Map<String, ? extends Collection<Object>> selections)
   {
      AttributeRef grp = new AttributeRef(null, "GRP");
      grp.setDataType(XSchema.STRING);
      SelectionSet set = md.getAssociatedValues(
         "G", new HashMap<>(selections), new DataRef[] { grp }, null,
         new SelectionMeasureAggregation(false));
      Set<String> result = new TreeSet<>();

      for(Object o : set) {
         result.add(String.valueOf(o));
      }

      return result;
   }

   /** the groups of the rows that the in memory condition of the selection keeps */
   private static Set<String> shownGroups(String sel) {
      Condition cond = new Condition(XSchema.STRING);
      cond.setOperation(XCondition.ONE_OF);
      cond.addValue(sel);
      Set<String> shown = new TreeSet<>();

      for(int i = 0; i < VS.length; i++) {
         if(cond.evaluate(VS[i])) {
            shown.add(GRP[i]);
         }
      }

      return shown;
   }

   @Test
   void caseVariantsAreAssociatedLikeTheFilter() {
      RealtimeTableMetaData md = metadata(true);

      for(String sel : new String[] { "abc", "ABC", "aBc", "abc ", " abc", "abd" }) {
         assertEquals(shownGroups(sel), association(md, sel), "selection '" + sel + "'");
      }

      assertEquals(Set.of("A", "B"), association(md, "abc"));
      assertEquals(Set.of("A", "B"), association(md, "ABC"));
      // the blanks are not folded by the filter, so they are not by the association
      assertEquals(Set.of("C"), association(md, "abc "));
      assertEquals(Set.of("F"), association(md, " abc"));
   }

   @Test
   void selectedValueThatIsOnlyPresentAsCaseVariantIsAssociated() {
      // the filter keeps the rows of 'ABC' for a selected 'aBc'
      assertEquals(Set.of("A", "B"), association(metadata(true), "aBc"));
      assertEquals(Set.of(), association(metadata(true), "xyz"));
   }

   @Test
   void severalSelectedValues() {
      RealtimeTableMetaData md = metadata(true);
      assertEquals(Set.of("A", "B", "C"),
                   association(md, Map.of("VS", new HashSet<>(List.of("ABC", "abc ")))));
   }

   @Test
   void emptyAndNullSelectionStayExact() {
      RealtimeTableMetaData md = metadata(true);
      assertEquals(association(metadata(false), ""), association(md, ""));
      assertEquals(association(metadata(false), "\u0000"), association(md, "\u0000"));
   }

   @Test
   void exactWhenTheDatabaseAppliesTheSelection() {
      RealtimeTableMetaData md = metadata(false);
      assertEquals(Set.of("A"), association(md, "abc"));
      assertEquals(Set.of("B"), association(md, "ABC"));
   }

   @Test
   void exactWhenCaseSensitive() {
      caseSensitive("true");
      RealtimeTableMetaData md = metadata(true);
      assertEquals(Set.of("A"), association(md, "abc"));
      assertEquals(Set.of("B"), association(md, "ABC"));
   }

   @Test
   void treePathColumnsStayExact() {
      // a selection tree that selects only abc > A: the row of 'ABC' (group B) is not under a
      // selected path either way, so the folded path check still rejects it
      RealtimeTableMetaData md = metadata(true);
      Map<String, Collection<Object>> selections = new HashMap<>();
      selections.put("VS", new HashSet<>(List.of("abc")));
      selections.put(SelectionVSAssembly.SELECTION_PATH + "VS^/^GRP",
                     new HashSet<>(List.of("abc/CHILD_SELECTION_EXISTS", "abc/A")));
      assertEquals(Set.of("A"), association(md, selections));
   }

   @Test
   void oneLevelTreeIsAssociatedLikeTheFilter() {
      // Bug #83760: a one-level tree sends the plain key and a one-column path key. The path
      // check starts at level 2, so nothing is compared exactly and the case variants are
      // associated like the condition that filters the table does it, in both directions.
      RealtimeTableMetaData md = metadata(true);

      for(String sel : new String[] { "abc", "ABC" }) {
         Map<String, Collection<Object>> selections = new HashMap<>();
         selections.put("VS", new HashSet<>(List.of(sel)));
         selections.put(SelectionVSAssembly.SELECTION_PATH + "VS",
                        new HashSet<>(List.of(sel, sel + "/CHILD_SELECTION_EXISTS")));
         assertEquals(shownGroups(sel), association(md, selections), "selection '" + sel + "'");
         assertEquals(Set.of("A", "B"), association(md, selections));
      }
   }

   @Test
   void oneLevelTreeStaysExactWhenCaseSensitiveOrDatabaseApplied() {
      Map<String, Collection<Object>> selections = new HashMap<>();
      selections.put("VS", new HashSet<>(List.of("ABC")));
      selections.put(SelectionVSAssembly.SELECTION_PATH + "VS", new HashSet<>(List.of("ABC")));
      assertEquals(Set.of("B"), association(metadata(false), selections));

      caseSensitive("true");
      assertEquals(Set.of("B"), association(metadata(true), selections));
   }

   // Bug #83879: multi-level trees. Rows (VS, X, GRP) of the tree table.
   private static final String[] TVS = { "abc", "abc", "ABC", "ABC", " abc", "abc ", "", null };
   private static final String[] TX = { "x", "x", "x", "z", "x", "x", "x", "x" };
   private static final String[] TGRP = { "A", "A", "B", "H", "F", "C", "D", "E" };
   private static final String MARK = "/CHILD_SELECTION_EXISTS";

   private static RealtimeTableMetaData treeMetadata(boolean inMemory) {
      String[] cols = { "VS", "X", "GRP" };
      DefaultTableLens table = new DefaultTableLens(TVS.length + 1, cols.length);
      table.setHeaderRowCount(1);

      for(int c = 0; c < cols.length; c++) {
         table.setObject(0, c, cols[c]);
      }

      for(int r = 0; r < TVS.length; r++) {
         table.setObject(r + 1, 0, TVS[r]);
         table.setObject(r + 1, 1, TX[r]);
         table.setObject(r + 1, 2, TGRP[r]);
      }

      RealtimeTableMetaData md = new RealtimeTableMetaData("t");
      md.setCaseInsensitiveSelection(inMemory);
      md.process(table, cols, new ArrayList<>());
      return md;
   }

   private static boolean ones(String val, String sel) {
      Condition cond = new Condition(XSchema.STRING);
      cond.setOperation(XCondition.ONE_OF);
      cond.addValue(sel);
      return cond.evaluate(val);
   }

   /**
    * The groups of the rows that the condition of a two level tree keeps: an OR over the selected
    * nodes of the AND of the in memory conditions of its levels, as SelectionTreeVSAssembly
    * builds it. A node with one value has no child selected.
    */
   private static Set<String> treeShown(boolean vsFirst, String[]... nodes) {
      Set<String> shown = new TreeSet<>();

      for(int r = 0; r < TVS.length; r++) {
         if(TVS[r] == null) {
            continue;
         }

         String v1 = vsFirst ? TVS[r] : TX[r];
         String v2 = vsFirst ? TX[r] : TVS[r];

         for(String[] node : nodes) {
            if(ones(v1, node[0]) && (node.length < 2 || ones(v2, node[1]))) {
               shown.add(TGRP[r]);
            }
         }
      }

      return shown;
   }

   private static Map<String, Collection<Object>> tree(String first, String second,
                                                       String... paths)
   {
      Map<String, Collection<Object>> selections = new HashMap<>();
      selections.put(SelectionVSAssembly.SELECTION_PATH + first + "^/^" + second,
                     new HashSet<>(List.of(paths)));
      Set<Object> level1 = new HashSet<>();

      for(String path : paths) {
         if(!path.contains("/")) {
            level1.add(path);
         }
      }

      selections.put(first, level1);
      return selections;
   }

   @Test
   void multiLevelTreeParentCaseVariantIsAssociated() {
      // tree [VS, X], abc > x
      Set<String> expected = treeShown(true, new String[] { "abc", "x" });
      assertEquals(Set.of("A", "B"), expected);

      for(String sel : new String[] { "abc", "aBc", "ABC" }) {
         assertEquals(expected, association(treeMetadata(true),
                                            tree("VS", "X", sel, sel + "/x", sel + MARK)),
                      "selection '" + sel + "'");
      }
   }

   @Test
   void multiLevelTreeLeafCaseVariantIsAssociated() {
      // tree [X, VS], x > abc; VS is the leaf, so only the path check restricts it
      Set<String> expected = treeShown(false, new String[] { "x", "abc" });
      assertEquals(Set.of("A", "B"), expected);

      for(String sel : new String[] { "abc", "ABC" }) {
         assertEquals(expected, association(treeMetadata(true),
                                            tree("X", "VS", "x", "x/" + sel, "x" + MARK)),
                      "selection '" + sel + "'");
      }
   }

   @Test
   void oneLevelTreeSharedWithMultiLevelTree() {
      // a one-level tree on VS and a tree [VS, X] on the same table
      Map<String, Collection<Object>> sel = tree("VS", "X", "abc", "abc/x", "abc" + MARK);
      sel.put(SelectionVSAssembly.SELECTION_PATH + "VS",
              new HashSet<>(List.of("abc", "abc" + MARK)));
      assertEquals(Set.of("A", "B"), association(treeMetadata(true), sel));
   }

   @Test
   void multiLevelTreeKeepsDifferentValuesDistinct() {
      // the second level x is not z, and the blanks stay distinct
      assertEquals(Set.of("A", "B"), association(
         treeMetadata(true), tree("VS", "X", "abc", "abc/x", "abc" + MARK)));
      assertEquals(Set.of("C"), association(
         treeMetadata(true), tree("VS", "X", "abc ", "abc /x", "abc " + MARK)));
      assertEquals(Set.of("F"), association(
         treeMetadata(true), tree("VS", "X", " abc", " abc/x", " abc" + MARK)));
      assertEquals(Set.of("H"), association(
         treeMetadata(true), tree("VS", "X", "abc", "abc/z", "abc" + MARK)));
   }

   @Test
   void siblingCaseVariantParentsKeepTheirOwnChildSelection() {
      // abc > x and ABC without a child: the condition is (VS=abc AND X=x) OR (VS=ABC), which
      // keeps the row of ABC and z too
      assertEquals(Set.of("A", "B", "H"), association(
         treeMetadata(true), tree("VS", "X", "abc", "abc/x", "abc" + MARK, "ABC")));
      assertEquals(treeShown(true, new String[] { "abc", "x" }, new String[] { "ABC" }),
                   association(treeMetadata(true),
                               tree("VS", "X", "abc", "abc/x", "abc" + MARK, "ABC")));
   }

   @Test
   void multiLevelTreeIsExactWhenDatabaseAppliedOrCaseSensitive() {
      assertEquals(Set.of("A"), association(
         treeMetadata(false), tree("VS", "X", "abc", "abc/x", "abc" + MARK)));
      assertEquals(Set.of("A"), association(
         treeMetadata(false), tree("X", "VS", "x", "x/abc", "x" + MARK)));

      caseSensitive("true");
      assertEquals(Set.of("A"), association(
         treeMetadata(true), tree("VS", "X", "abc", "abc/x", "abc" + MARK)));
      assertEquals(Set.of("A"), association(
         treeMetadata(true), tree("X", "VS", "x", "x/abc", "x" + MARK)));
   }

   @Test
   void multiLevelTreeEmptyValueStaysExact() {
      Map<String, Collection<Object>> sel = tree("VS", "X", "", "/x", "" + MARK);
      assertEquals(association(treeMetadata(false), sel), association(treeMetadata(true), sel));
   }

   @Test
   void itemsAddedAfterTheOrderWasBuiltAreFound() {
      ColumnMetaData col = new ColumnMetaData();
      col.addValue("abc");
      assertEquals(1, col.getCaseInsensitiveIndexes("ABC").length);
      col.addValue("ABC");
      assertEquals(2, col.getCaseInsensitiveIndexes("aBc").length);
      assertEquals(0, col.getCaseInsensitiveIndexes("abcd").length);
   }
}
