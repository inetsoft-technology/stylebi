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
import inetsoft.report.lens.DefaultTableLens;
import inetsoft.sree.SreeEnv;
import inetsoft.test.*;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.erm.AttributeRef;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.TimeSliderVSAssemblyInfo;
import inetsoft.util.Tool;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #85684: a composite string range slider whose saved start (abc::1) is spelled in another
 * case than the refreshed ticks (an MV folds abc/ABC into ABC::1) jumped to the first (null)
 * ticks. The exact spelling still wins; the case insensitive match is only used when no tick
 * spells the saved start exactly and strings compare case insensitively. A saved start that is
 * really gone keeps the old fallback to the first tick.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(
   classes = { BaseTestConfiguration.class, SwapperTestConfiguration.class },
   initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class TimeSliderCaseFoldRangeTest {
   @BeforeEach
   void setUp() {
      Viewsheet viewsheet = new Viewsheet();
      viewsheet.getVSAssemblyInfo().setName("vs1");
      assembly = new TimeSliderVSAssembly();
      ((TimeSliderVSAssemblyInfo) assembly.getVSAssemblyInfo()).setName(SLIDER);
      viewsheet.addAssembly(assembly);

      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(box.getID()).thenReturn("vs1");
      when(box.getViewsheet()).thenReturn(viewsheet);
      when(box.getMode()).thenReturn(RuntimeViewsheet.VIEWSHEET_RUNTIME_MODE);
      when(box.isRuntime()).thenReturn(true);
      query = new TimeSliderVSAQuery(box, SLIDER);

      CompositeTimeInfo tinfo = new CompositeTimeInfo();
      ColumnRef vs = new ColumnRef(new AttributeRef(null, "vs"));
      vs.setDataType(XSchema.STRING);
      ColumnRef cid = new ColumnRef(new AttributeRef(null, "cid"));
      cid.setDataType(XSchema.INTEGER);
      tinfo.setDataRefs(new DataRef[] { vs, cid });
      assembly.setTimeInfo(tinfo);
      ((TimeSliderVSAssemblyInfo) assembly.getVSAssemblyInfo()).setComposite(true);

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

   @Test
   void savedStartStaysOnTheFoldedTick() throws Exception {
      selectOnTicksWithoutMv();
      query.refreshSelectionValue(table(MV_TICKS));
      assertEquals(List.of("ABC::1", "ABC::2"), stateValues());
   }

   @Test
   void caseSensitiveSettingKeepsTheFirstTickFallback() throws Exception {
      selectOnTicksWithoutMv();
      caseSensitive("true");
      query.refreshSelectionValue(table(MV_TICKS));
      assertEquals("a::0", stateValues().get(0));
   }

   @Test
   void exactSpellingOfTheSavedStartWins() throws Exception {
      selectOnTicksWithoutMv();
      // the ticks still hold abc::1 and a case variant ABC::1 before it
      query.refreshSelectionValue(table(new Object[][] {
         { "vs", "cid" }, { "a", 0 }, { "ABC", 1 }, { "abc", 1 }, { "abc", 2 }, { "xyz", 4 } }));
      assertEquals(List.of("abc::1", "abc::2"), stateValues());
   }

   @Test
   void missingSavedStartKeepsTheFirstTickFallback() throws Exception {
      selectOnTicksWithoutMv();
      query.refreshSelectionValue(table(new Object[][] {
         { "vs", "cid" }, { "a", 0 }, { "q", 7 }, { "r", 8 }, { "xyz", 4 } }));
      assertEquals("a::0", stateValues().get(0));
   }

   // pass 1: the ticks without the MV, abc::1..abc::2 selected
   private void selectOnTicksWithoutMv() throws Exception {
      query.refreshSelectionValue(table(new Object[][] {
         { "vs", "cid" }, { "a", 0 }, { "abc", 1 }, { "abc", 2 }, { "ABC", 3 }, { "xyz", 4 } }));
      SelectionList list = assembly.getSelectionList();
      SelectionList state = new SelectionList();

      for(int i = 0; i < list.getSelectionValueCount(); i++) {
         SelectionValue value = list.getSelectionValue(i);
         boolean selected = i == 1 || i == 2;
         value.setState(selected ? SelectionValue.STATE_SELECTED : 0);

         if(selected) {
            state.addSelectionValue(value);
         }
      }

      assembly.setStateSelectionList(state);
      assembly.getTimeInfo().setLengthValue(1);
      assertEquals(List.of("abc::1", "abc::2"), stateValues());
   }

   private List<String> stateValues() {
      SelectionList state = assembly.getStateSelectionList();
      List<String> values = new ArrayList<>();

      for(int i = 0; state != null && i < state.getSelectionValueCount(); i++) {
         values.add(state.getSelectionValue(i).getValue());
      }

      return values;
   }

   private static DefaultTableLens table(Object[][] data) {
      return new DefaultTableLens(data);
   }

   // the ticks of the MV, which folds abc/ABC into ABC
   private static final Object[][] MV_TICKS = {
      { "vs", "cid" }, { "a", 0 }, { "ABC", 1 }, { "ABC", 2 }, { "ABC", 3 }, { "xyz", 4 } };
   private static final String SLIDER = "RangeSlider1";

   private TimeSliderVSAssembly assembly;
   private TimeSliderVSAQuery query;
   private String oldSensitive;
}
