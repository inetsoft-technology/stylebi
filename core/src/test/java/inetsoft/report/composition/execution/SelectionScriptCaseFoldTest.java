/*
 * This file is part of StyleBI.
 * Copyright (C) 2024  InetSoft Technology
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

import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.script.viewsheet.SelectionListVSAScriptable;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.SelectionListVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.SelectionTreeVSAssemblyInfo;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #85684: an MV folds the case variants of a string into one item (abc/ABC -> ABC), so a
 * script value spelled in another case (selectedObjects = ['abc']) matched no item and the
 * selection was dropped. The exact spelling still wins; the case insensitive match is only a
 * fallback for a script value that no item spells exactly, and only when strings compare case
 * insensitively.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class SelectionScriptCaseFoldTest {
   @BeforeEach
   void setUp() {
      viewsheet = new Viewsheet();
      viewsheet.getVSAssemblyInfo().setName("vs1");
      box = mock(ViewsheetSandbox.class);
      when(box.getID()).thenReturn("vs1");
      when(box.getViewsheet()).thenReturn(viewsheet);
      when(box.getMode()).thenReturn(RuntimeViewsheet.VIEWSHEET_RUNTIME_MODE);
      when(box.isRuntime()).thenReturn(true);
      oldSensitive = SreeEnv.getProperty("string.compare.casesensitive");
      caseSensitive(null);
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

   // ---- list, scriptable ----

   @Test
   void listScriptableSelectsTheFoldedItem() {
      assertEquals(List.of("ABC"), scriptable(false, new String[] { "abc" }, "ABC", "xyz"));
   }

   @Test
   void listScriptableExactSpellingWinsWhenBothSpellingsExist() {
      assertEquals(List.of("abc"),
                   scriptable(false, new String[] { "abc" }, "abc", "ABC", "xyz"));
   }

   @Test
   void listScriptableCaseSensitiveSettingKeepsTheSelectionEmpty() {
      caseSensitive("true");
      assertEquals(List.of(), scriptable(false, new String[] { "abc" }, "ABC", "xyz"));
   }

   @Test
   void listScriptableDecidesPerScriptValue() {
      assertEquals(List.of("ABC", "xyz"),
                   scriptable(false, new String[] { "abc", "xyz" }, "ABC", "xyz"));
   }

   @Test
   void listScriptableSingleSelectionSelectsOneItem() {
      assertEquals(1, scriptable(true, new String[] { "abc" }, "ABC", "Abc", "xyz").size());
   }

   private List<Object> scriptable(boolean single, String[] script, String... items) {
      SelectionListVSAssembly assembly = list(items);
      SelectionListVSAssemblyInfo info = (SelectionListVSAssemblyInfo) assembly.getVSAssemblyInfo();
      info.setUsingMetaData(false);
      info.setSingleSelection(single);
      SelectionListVSAScriptable scriptable = new SelectionListVSAScriptable(box);
      scriptable.setAssembly(assembly.getName());
      scriptable.setSelectedObjects(script);
      return new ArrayList<>(Arrays.asList(scriptable.getSelectedObjects()));
   }

   // ---- list, assembly (script values saved for later) ----

   @Test
   void listAssemblySelectsTheFoldedItem() {
      assertEquals(List.of("ABC"), assemblyList(new String[] { "abc" }, "ABC", "xyz"));
   }

   @Test
   void listAssemblyExactSpellingWinsWhenBothSpellingsExist() {
      assertEquals(List.of("abc"), assemblyList(new String[] { "abc" }, "abc", "ABC", "xyz"));
   }

   @Test
   void listAssemblyCaseSensitiveSettingKeepsTheSelectionEmpty() {
      caseSensitive("true");
      assertEquals(List.of(), assemblyList(new String[] { "abc" }, "ABC", "xyz"));
   }

   private List<Object> assemblyList(String[] script, String... items) {
      SelectionListVSAssembly assembly = list(items);
      assembly.setScriptSelectedValues(script);
      return assembly.getSelectedObjects();
   }

   private SelectionListVSAssembly list(String... items) {
      SelectionListVSAssembly assembly = new SelectionListVSAssembly(viewsheet, "List" + (++count));
      ColumnRef ref = new ColumnRef(new AttributeRef(null, "c"));
      ref.setDataType(XSchema.STRING);
      assembly.setDataRef(ref);
      SelectionList list = new SelectionList();

      for(String item : items) {
         list.addSelectionValue(new SelectionValue(item, item));
      }

      assembly.setSelectionList(list);
      assembly.setStateSelectionList((SelectionList) list.clone());
      viewsheet.addAssembly(assembly);
      return assembly;
   }

   // ---- tree ----

   @Test
   void treeStateProcessorSelectsTheFoldedNode() {
      assertEquals(List.of("ABC"), treeProcessor(new String[] { "abc" }, "ABC", "xyz"));
   }

   @Test
   void treeStateProcessorExactSpellingWinsWhenBothSpellingsExist() {
      assertEquals(List.of("abc"), treeProcessor(new String[] { "abc" }, "abc", "ABC", "xyz"));
   }

   @Test
   void treeStateProcessorCaseSensitiveSettingKeepsTheSelectionEmpty() {
      caseSensitive("true");
      assertEquals(List.of(), treeProcessor(new String[] { "abc" }, "ABC", "xyz"));
   }

   @Test
   void treeAssemblySelectsTheFoldedNode() {
      assertEquals(List.of("ABC"), treeAssembly(new String[] { "abc" }, "ABC", "xyz"));
   }

   @Test
   void treeAssemblyExactSpellingWinsWhenBothSpellingsExist() {
      assertEquals(List.of("abc"), treeAssembly(new String[] { "abc" }, "abc", "ABC", "xyz"));
   }

   @Test
   void treeAssemblyCaseSensitiveSettingKeepsTheSelectionEmpty() {
      caseSensitive("true");
      assertEquals(List.of(), treeAssembly(new String[] { "abc" }, "ABC", "xyz"));
   }

   private List<String> treeProcessor(Object[] script, String... items) {
      SelectionTreeVSAssembly tree = tree();
      CompositeSelectionValue cvalue = treeValue(items);
      CompositeSelectionValue state = SelectionTreeVSAQuery.createNode(XSchema.STRING);
      new SelectionTreeStateProcessor(tree).refreshSingleSelectionState0(cvalue, state, script);
      return selected(cvalue);
   }

   private List<String> treeAssembly(Object[] script, String... items) {
      SelectionTreeVSAssembly tree = tree();
      CompositeSelectionValue cvalue = treeValue(items);
      tree.setCompositeSelectionValue(cvalue);
      tree.setStateCompositeSelectionValue((CompositeSelectionValue) cvalue.clone());
      tree.setScriptSelectedValues(script);
      tree.getSelectedObjects();
      return selected(tree.getStateCompositeSelectionValue());
   }

   private SelectionTreeVSAssembly tree() {
      SelectionTreeVSAssembly tree = new SelectionTreeVSAssembly(viewsheet, "Tree" + (++count));
      ColumnRef ref = new ColumnRef(new AttributeRef(null, "c"));
      ref.setDataType(XSchema.STRING);
      tree.setDataRefs(new DataRef[] { ref });
      ((SelectionTreeVSAssemblyInfo) tree.getVSAssemblyInfo()).setUsingMetaData(false);
      viewsheet.addAssembly(tree);
      return tree;
   }

   private static CompositeSelectionValue treeValue(String... items) {
      CompositeSelectionValue root = SelectionTreeVSAQuery.createNode(XSchema.STRING);

      for(String item : items) {
         SelectionValue val = new SelectionValue(item, item);
         val.setLevel(0);
         root.getSelectionList().addSelectionValue(val);
      }

      return root;
   }

   private static List<String> selected(CompositeSelectionValue root) {
      List<String> result = new ArrayList<>();
      SelectionList list = root.getSelectionList();

      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         if(list.getSelectionValue(i).isSelected()) {
            result.add(list.getSelectionValue(i).getValue());
         }
      }

      return result;
   }

   private Viewsheet viewsheet;
   private ViewsheetSandbox box;
   private int count;
   private String oldSensitive;
}
