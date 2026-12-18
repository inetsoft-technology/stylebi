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
package inetsoft.web.composer.ws.dialog;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.composition.RuntimeSheet;
import inetsoft.uql.ColumnSelection;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.TabularTableAssembly;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.web.json.ThirdPartySupportModule;
import inetsoft.web.json.TypedPropertyMapWrapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * The columns of a table with variables are loaded when a worksheet is opened only if the table
 * has no saved columns; otherwise the load is left until after the worksheet is shown, and the
 * check then queries only those tables.
 */
@Tag("core")
class VariableInputDialogServiceColumnRefreshTest {
   private static TabularTableAssembly table(String name, boolean variables, String... columns) {
      TabularTableAssembly assembly = mock(TabularTableAssembly.class);
      ColumnSelection selection = new ColumnSelection();

      for(String column : columns) {
         selection.addAttribute(new ColumnRef(new AttributeRef(null, column)));
      }

      when(assembly.getName()).thenReturn(name);
      when(assembly.getColumnSelection()).thenReturn(selection);
      when(assembly.getAllVariables()).thenReturn(
         variables ? new UserVariable[] { new UserVariable("site") } : new UserVariable[0]);
      return assembly;
   }

   private static TabularTableAssembly table(boolean variables, String... columns) {
      return table("t", variables, columns);
   }

   private static void addColumn(TabularTableAssembly table, String name) {
      table.getColumnSelection().addAttribute(new ColumnRef(new AttributeRef(null, name)));
   }

   @Test
   void savedColumnsAreNotLoadedOnFirstOpen() throws Exception {
      TabularTableAssembly saved = table("saved", true, "a", "b");
      List<String> loaded = new ArrayList<>();
      Set<String> deferred = new LinkedHashSet<>();

      VariableInputDialogService.loadOrDefer(saved, true, t -> loaded.add(t.getName()), deferred);

      assertTrue(loaded.isEmpty());
      assertEquals(Set.of("saved"), deferred);
   }

   @Test
   void tableWithoutSavedColumnsStillLoadsOnFirstOpen() throws Exception {
      TabularTableAssembly empty = table("empty", true);
      List<String> loaded = new ArrayList<>();
      Set<String> deferred = new LinkedHashSet<>();

      VariableInputDialogService.loadOrDefer(empty, true, t -> loaded.add(t.getName()), deferred);

      assertEquals(List.of("empty"), loaded);
      assertTrue(deferred.isEmpty());
   }

   @Test
   void laterParameterChangesAlwaysLoad() throws Exception {
      TabularTableAssembly saved = table("saved", true, "a", "b");
      List<String> loaded = new ArrayList<>();
      Set<String> deferred = new LinkedHashSet<>();

      VariableInputDialogService.loadOrDefer(saved, false, t -> loaded.add(t.getName()), deferred);

      assertEquals(List.of("saved"), loaded);
      assertTrue(deferred.isEmpty());
   }

   @Test
   void tableWithoutVariablesIsLoadedAsBefore() throws Exception {
      TabularTableAssembly plain = table("plain", false, "a");
      List<String> loaded = new ArrayList<>();
      Set<String> deferred = new LinkedHashSet<>();

      VariableInputDialogService.loadOrDefer(plain, true, t -> loaded.add(t.getName()), deferred);

      assertEquals(List.of("plain"), loaded);
      assertTrue(deferred.isEmpty());
   }

   @Test
   void checkReportsOnlyTablesWhoseColumnsChanged() {
      TabularTableAssembly same = table("same", true, "a");
      TabularTableAssembly grows = table("grows", true, "a");
      List<TabularTableAssembly> changed = new ArrayList<>();

      List<String> unchecked = VariableInputDialogService.checkSavedColumns(
         List.of(same, grows), t -> { if(t == grows) addColumn(t, "b"); }, () -> 0L, 1000L,
         changed);

      assertTrue(unchecked.isEmpty());
      assertEquals(List.of(grows), changed);
   }

   @Test
   void checkDetectsATypeChange() {
      TabularTableAssembly typed = table("typed", true, "a");
      List<TabularTableAssembly> changed = new ArrayList<>();

      VariableInputDialogService.checkSavedColumns(
         List.of(typed), t -> ((ColumnRef) t.getColumnSelection().getAttribute(0))
            .setDataType("integer"), () -> 0L, 1000L, changed);

      assertEquals(List.of(typed), changed);
   }

   @Test
   void failedTableKeepsItsColumnsAndTheCheckContinues() {
      TabularTableAssembly bad = table("bad", true, "a");
      TabularTableAssembly good = table("good", true, "a");
      List<TabularTableAssembly> changed = new ArrayList<>();

      List<String> unchecked = VariableInputDialogService.checkSavedColumns(
         List.of(bad, good), t -> {
            if(t == bad) {
               throw new RuntimeException("source down");
            }

            addColumn(t, "b");
         }, () -> 0L, 1000L, changed);

      assertTrue(unchecked.isEmpty());
      assertEquals(List.of(good), changed);
   }

   @Test
   void checkStopsAtTheTimeLimitAndNamesTheTablesLeft() {
      TabularTableAssembly t1 = table("t1", true, "a");
      TabularTableAssembly t2 = table("t2", true, "a");
      TabularTableAssembly t3 = table("t3", true, "a");
      long[] now = { 0L };
      List<String> loaded = new ArrayList<>();

      List<String> unchecked = VariableInputDialogService.checkSavedColumns(
         List.of(t1, t2, t3), t -> { loaded.add(t.getName()); now[0] += 600L; }, () -> now[0],
         1000L, new ArrayList<>());

      // t1 ends at 600, t2 starts within the limit and ends at 1200, so t3 is not checked
      assertEquals(List.of("t1", "t2"), loaded);
      assertEquals(List.of("t3"), unchecked);
   }

   @Test
   void signatureFollowsTheSelection() {
      assertEquals(2, VariableInputDialogService.columnSignature(table(true, "a", "b")).size());
      assertNotEquals(VariableInputDialogService.columnSignature(table(true, "a")),
                      VariableInputDialogService.columnSignature(table(true, "b")));
   }

   @Test
   void tableWhoseLoadLeavesNoColumnsIsStillNotDeferred() throws Exception {
      TabularTableAssembly empty = table("empty", true);
      Set<String> deferred = new LinkedHashSet<>();

      VariableInputDialogService.loadOrDefer(empty, true, t -> { }, deferred);

      assertTrue(deferred.isEmpty());
   }

   @Test
   void signatureChangesWithTheAlias() {
      TabularTableAssembly plain = table(true, "a");
      TabularTableAssembly aliased = table(true, "a");
      ((ColumnRef) aliased.getColumnSelection().getAttribute(0)).setAlias("A1");

      assertNotEquals(VariableInputDialogService.columnSignature(plain),
                      VariableInputDialogService.columnSignature(aliased));
   }

   @Test
   void pendingNamesSurviveTheSheetPropertySerialization() throws Exception {
      Set<String> names = new LinkedHashSet<>(List.of("Orders, 2024", "t 2", "it's"));
      ObjectMapper mapper = new ObjectMapper();
      mapper.registerModule(new ThirdPartySupportModule());
      Map<String, Object> props = new HashMap<>();
      props.put("k", VariableInputDialogService.encodePending(names));

      String json = mapper.writeValueAsString(new TypedPropertyMapWrapper(props));
      TypedPropertyMapWrapper back = mapper.readValue(json, TypedPropertyMapWrapper.class);

      assertEquals(names, VariableInputDialogService.decodePending(back.getValues().get("k")));
   }

   @Test
   void pendingNamesAreTakenOnce() {
      Map<String, Object> props = new HashMap<>();
      RuntimeSheet rws = mock(RuntimeSheet.class);
      when(rws.getProperty(anyString())).thenAnswer(i -> props.get(i.<String>getArgument(0)));
      doAnswer(i -> {
         if(i.getArgument(1) == null) {
            props.remove(i.<String>getArgument(0));
         }
         else {
            props.put(i.getArgument(0), i.getArgument(1));
         }

         return null;
      }).when(rws).setProperty(anyString(), any());

      VariableInputDialogService.storePending(rws, new LinkedHashSet<>(List.of("a", "b")));

      assertEquals(Set.of("a", "b"), VariableInputDialogService.takePending(rws));
      assertTrue(VariableInputDialogService.takePending(rws).isEmpty());
   }

   @Test
   void nothingIsPendingWhenTheValueIsMissingOrEmpty() {
      assertTrue(VariableInputDialogService.decodePending(null).isEmpty());
      assertTrue(VariableInputDialogService.decodePending("").isEmpty());
   }

   @Test
   void onlyThePendingTablesAreChecked() {
      TabularTableAssembly pending = table("pending", true, "a");
      TabularTableAssembly loadedByOpen = table("loaded", true, "a");

      List<TabularTableAssembly> tables = VariableInputDialogService.pendingTables(
         new inetsoft.uql.asset.Assembly[] { pending, loadedByOpen }, Set.of("pending"));

      assertEquals(List.of(pending), tables);
   }

   @Test
   void changedTablesAreRefreshedWithTheirDependents() {
      TabularTableAssembly same = table("same", true, "a");
      TabularTableAssembly grows = table("grows", true, "a");
      List<String> refreshed = new ArrayList<>();
      List<Boolean> recursive = new ArrayList<>();

      VariableInputDialogService.CheckResult result = VariableInputDialogService.runColumnCheck(
         List.of(same, grows), t -> { if(t == grows) addColumn(t, "b"); },
         (t, r) -> { refreshed.add(t.getName()); recursive.add(r); }, () -> 0L, 1000L);

      assertEquals(List.of("grows"), refreshed);
      assertEquals(List.of(true), recursive);
      assertEquals(1, result.changed());
      assertTrue(result.unchecked().isEmpty());
   }

   @Test
   void aTableThatFailsToRefreshDoesNotStopTheOthers() {
      TabularTableAssembly bad = table("bad", true, "a");
      TabularTableAssembly good = table("good", true, "a");
      List<String> refreshed = new ArrayList<>();

      VariableInputDialogService.CheckResult result = VariableInputDialogService.runColumnCheck(
         List.of(bad, good), t -> addColumn(t, "b"),
         (t, r) -> {
            refreshed.add(t.getName());

            if(t == bad) {
               throw new RuntimeException("dependent is invalid");
            }
         }, () -> 0L, 1000L);

      assertEquals(List.of("bad", "good"), refreshed);
      assertEquals(2, result.changed());
   }

   @Test
   void uncheckedTablesAreReported() {
      TabularTableAssembly t1 = table("t1", true, "a");
      TabularTableAssembly t2 = table("t2", true, "a");
      long[] now = { 0L };

      VariableInputDialogService.CheckResult result = VariableInputDialogService.runColumnCheck(
         List.of(t1, t2), t -> now[0] += 2000L, (t, r) -> { }, () -> now[0], 1000L);

      assertEquals(List.of("t2"), result.unchecked());
   }
}
