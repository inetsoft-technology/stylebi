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
      // a selection tree: the exact path strings of the deeper levels are compared by the path
      // check, so the case variants are not selected for the columns of a tree path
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
