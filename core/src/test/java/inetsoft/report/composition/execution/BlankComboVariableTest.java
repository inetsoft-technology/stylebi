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

import inetsoft.mv.MVManager;
import inetsoft.report.composition.ChangedAssemblyList;
import inetsoft.sree.security.Organization;
import inetsoft.test.*;
import inetsoft.uql.XConstants;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.service.DataSourceRegistry;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.ComboBoxVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.util.ThreadContext;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.lang.reflect.Field;
import java.security.Principal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Bug #83521: the blank item of a combo box list that is not a string list stands for NULL. The
 * variable (and the other data consumers) must see null, like a radio button, instead of "" which
 * a condition such as <tt>col = $(var)</tt> turns into 0 / true / now(). The display value stays
 * "". A string list keeps "".
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = {
   BaseTestConfiguration.class, SwapperTestConfiguration.class,
   BlankComboVariableTest.TestConfig.class
}, initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class BlankComboVariableTest {
   @Configuration
   static class TestConfig {
      @Bean
      public MVManager mvManager() {
         return mock(MVManager.class);
      }

      @Bean
      @SuppressWarnings("unchecked")
      public AssetDataCache assetDataCache() {
         ObjectProvider<DistributedTableCacheStore> provider = mock(ObjectProvider.class);
         when(provider.getObject()).thenReturn(mock(DistributedTableCacheStore.class));
         return new AssetDataCache(mock(DataSourceRegistry.class), provider);
      }
   }

   private Principal savedPrincipal;
   private ViewsheetSandbox box;

   @BeforeEach
   void savePrincipal() {
      savedPrincipal = ThreadContext.getContextPrincipal();
   }

   @AfterEach
   void cleanup() {
      if(box != null) {
         box.dispose();
         box = null;
      }

      ThreadContext.setContextPrincipal(savedPrincipal);
   }

   // ── accessor ──────────────────────────────────────────────────────────────

   @Test
   void blankItemOfNonStringListIsNullForData() {
      for(String type : new String[] {
         XSchema.DECIMAL, XSchema.LONG, XSchema.INTEGER, XSchema.DOUBLE, XSchema.DATE,
         XSchema.TIME, XSchema.TIME_INSTANT, XSchema.BOOLEAN })
      {
         ComboBoxVSAssemblyInfo info = new ComboBoxVSAssemblyInfo();
         info.setDataType(type);
         info.setSelectedObject("");
         assertEquals("", info.getSelectedObject(), type);
         assertNull(info.getSelectedDataObject(), type);
      }
   }

   @Test
   void blankItemOfStringListKeepsBlank() {
      for(String type : new String[] { XSchema.STRING, XSchema.CHAR }) {
         ComboBoxVSAssemblyInfo info = new ComboBoxVSAssemblyInfo();
         info.setDataType(type);
         info.setSelectedObject("");
         assertEquals("", info.getSelectedDataObject(), type);
      }
   }

   @Test
   void nonBlankValuesAreUnchanged() {
      ComboBoxVSAssemblyInfo info = new ComboBoxVSAssemblyInfo();
      info.setDataType(XSchema.LONG);
      info.setSelectedObject(0L);
      assertEquals(0L, info.getSelectedDataObject());
      info.setSelectedObject(7L);
      assertEquals(7L, info.getSelectedDataObject());
      info.setSelectedObject(null);
      assertNull(info.getSelectedDataObject());
   }

   @Test
   void blankItemIsNullThroughAssembly() {
      Viewsheet vs = new Viewsheet();
      ComboBoxVSAssembly combo = new ComboBoxVSAssembly(vs, "ComboBox1");
      combo.setDataType(XSchema.DECIMAL);
      combo.setSelectedObject("");
      assertEquals("", combo.getSelectedObject());
      assertNull(combo.getSelectedDataObject());

      RadioButtonVSAssembly radio = new RadioButtonVSAssembly(vs, "RadioButton1");
      radio.setSelectedObject(null);
      assertNull(radio.getSelectedDataObject());
   }

   // ── variable publication ──────────────────────────────────────────────────

   @Test
   void initialBlankFirstItemPublishesNull() throws Exception {
      for(String type : new String[] { XSchema.LONG, XSchema.DECIMAL, XSchema.BOOLEAN }) {
         Viewsheet vs = new Viewsheet();
         ComboBoxVSAssembly combo = createCombo(vs, "ComboBox1", type);
         box = createSandbox(vs, "test/BlankComboVariableTest/initial" + type);

         openReset(vs);

         assertEquals("", combo.getSelectedObject(), type + " display value stays blank");
         assertNull(box.getVariableTable().get("ComboBox1"), type);
         assertNull(box.getInputValues().get("ComboBox1"), type);
         box.dispose();
         box = null;
      }
   }

   @Test
   void blankPickPublishesNull() throws Exception {
      Viewsheet vs = new Viewsheet();
      ComboBoxVSAssembly combo = createCombo(vs, "ComboBox1", XSchema.LONG);
      combo.setSelectedObject(7L);
      box = createSandbox(vs, "test/BlankComboVariableTest/pick");
      openReset(vs);
      assertEquals(7L, box.getVariableTable().get("ComboBox1"));

      combo.setSelectedObject("");
      ((ComboBoxVSAssemblyInfo) combo.getVSAssemblyInfo()).validate();
      assertEquals("", combo.getSelectedObject());
      assertNull(box.getInputValues().get("ComboBox1"));

      combo.setSelectedObject(0L);
      ((ComboBoxVSAssemblyInfo) combo.getVSAssemblyInfo()).validate();
      assertEquals(0L, box.getInputValues().get("ComboBox1"));
   }

   @Test
   void stringListKeepsBlankInVariable() throws Exception {
      Viewsheet vs = new Viewsheet();
      ComboBoxVSAssembly combo = createCombo(vs, "ComboBox1", XSchema.STRING);
      box = createSandbox(vs, "test/BlankComboVariableTest/string");

      openReset(vs);

      assertEquals("", combo.getSelectedObject());
      assertEquals("", box.getVariableTable().get("ComboBox1"));
      assertEquals("", box.getInputValues().get("ComboBox1"));
   }

   // ── helpers ───────────────────────────────────────────────────────────────

   /** A combo whose first list item is the blank item (shown as blank). */
   private static ComboBoxVSAssembly createCombo(Viewsheet vs, String name, String type) {
      ComboBoxVSAssembly combo = new ComboBoxVSAssembly(vs, name);
      combo.setDataType(type);
      // descending puts the blank item (null) first
      ((ComboBoxVSAssemblyInfo) combo.getVSAssemblyInfo()).setSortTypeValue(XConstants.SORT_DESC);
      Object[] values;

      if(XSchema.BOOLEAN.equals(type)) {
         values = new Object[] { "", Boolean.TRUE, Boolean.FALSE };
      }
      else if(XSchema.STRING.equals(type)) {
         values = new Object[] { "", "a", "b" };
      }
      else if(XSchema.DECIMAL.equals(type)) {
         values = new Object[] { "", 7.5D, 0D };
      }
      else {
         values = new Object[] { "", 7L, 0L };
      }

      ListData data = new ListData();
      data.setValues(values);
      String[] labels = new String[values.length];

      for(int i = 0; i < labels.length; i++) {
         labels[i] = values[i] == null ? "" : String.valueOf(values[i]);
      }

      data.setLabels(labels);
      combo.setListData(data);
      combo.setSourceType(ListInputVSAssembly.EMBEDDED_SOURCE);
      vs.addAssembly(combo);
      return combo;
   }

   private void openReset(Viewsheet vs) throws Exception {
      VSUtil.resetRuntimeValues(vs, false);
      box.reset(null, vs.getAssemblies(), new ChangedAssemblyList(), true, true, null);
   }

   private static ViewsheetSandbox createSandbox(Viewsheet vs, String path) throws Exception {
      Field wsField = Viewsheet.class.getDeclaredField("ws");
      wsField.setAccessible(true);
      wsField.set(vs, new Worksheet());
      AssetEntry entry = new AssetEntry(AssetRepository.GLOBAL_SCOPE,
         AssetEntry.Type.VIEWSHEET, path, null, Organization.getDefaultOrganizationID());
      vs.setEntry(entry);
      return new ViewsheetSandbox(vs, AbstractSheet.SHEET_RUNTIME_MODE, null, false, entry);
   }
}
