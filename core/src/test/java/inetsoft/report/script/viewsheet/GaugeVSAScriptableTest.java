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

package inetsoft.report.script.viewsheet;

import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.GaugeVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.GaugeVSAssemblyInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.MockitoAnnotations.openMocks;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
public class GaugeVSAScriptableTest {
   private ViewsheetSandbox viewsheetSandbox ;
   private GaugeVSAScriptable gaugeVSAScriptable;
   private GaugeVSAssemblyInfo gaugeVSAssemblyInfo;
   private GaugeVSAssembly gaugeVSAssembly;
   private VSAScriptable vsaScriptable;

   @BeforeEach
   void setUp() {
      openMocks(this);
      Viewsheet viewsheet = new Viewsheet();
      viewsheet.getVSAssemblyInfo().setName("vs1");

      gaugeVSAssembly = new GaugeVSAssembly();
      gaugeVSAssemblyInfo = (GaugeVSAssemblyInfo) gaugeVSAssembly.getVSAssemblyInfo();
      gaugeVSAssemblyInfo.setName("Gauge1");
      viewsheet.addAssembly(gaugeVSAssembly);

      viewsheetSandbox = mock(ViewsheetSandbox.class);
      when(viewsheetSandbox.getID()).thenReturn("vs1");
      when(viewsheetSandbox.getViewsheet()).thenReturn(viewsheet);

      gaugeVSAScriptable = new GaugeVSAScriptable(viewsheetSandbox);
      vsaScriptable = new VSAScriptable(viewsheetSandbox);
      gaugeVSAScriptable.setAssembly("Gauge1");
      vsaScriptable.setAssembly("Gauge1");
   }

   @Test
   void testGetClassName() {
      assertEquals("GaugeVSA", gaugeVSAScriptable.getClassName());
   }

   @Test
   void testAddProperties() {
      gaugeVSAScriptable.addProperties();
      assertEquals(true, gaugeVSAScriptable.getMember("labelVisible"));
      assertEquals(true, gaugeVSAScriptable.getMember("markerVisible"));
      assertTrue(gaugeVSAScriptable.isPublicProperty("markerVisible"));
      assertTrue(gaugeVSAScriptable.isPublicProperty("valueFillColor"));
      assertTrue(gaugeVSAScriptable.isPublicProperty("rangeGradient"));
      assertTrue(gaugeVSAScriptable.isPublicProperty("bandColor"));
      assertTrue(gaugeVSAScriptable.isPublicProperty("targetColor"));
      assertTrue(gaugeVSAScriptable.isPublicProperty("caption"));
      assertTrue(gaugeVSAScriptable.isPublicProperty("target"));
      assertTrue(gaugeVSAScriptable.isPublicProperty("rangeBandVisible"));
      assertTrue(gaugeVSAScriptable.isPublicProperty("captionColor"));
      assertTrue(gaugeVSAScriptable.isPublicProperty("captionFont"));

      assertTrue(gaugeVSAScriptable.isPublicProperty("visible"));
   }

   @Test
   void testGetSetQuery() {
      assertNull(gaugeVSAScriptable.getQuery());
      gaugeVSAScriptable.setQuery("query");
      assertEquals("query", gaugeVSAScriptable.getQuery());
   }

   @Test
   void testGetSetFormula() {
      assertNull(gaugeVSAScriptable.getFormula());
      gaugeVSAScriptable.setFormula("Sum");
      assertEquals("Sum", gaugeVSAScriptable.getFormula());
   }

   @Test
   void testGetSetFields() {
      assertNull(gaugeVSAScriptable.getFields());
      gaugeVSAScriptable.setFields(new Object[]{"field1"});
      assertEquals("field1", gaugeVSAScriptable.getFields());
   }

   @Test
   void testGet() throws Exception {
      assertNull(gaugeVSAScriptable.getMember("value"));
      assertNull(gaugeVSAScriptable.getMember("dataConditions"));
      // Feature #75423: Rhino getDefaultValue(Class) scalar coercion was removed;
      // the output's value is now exposed only via the "value" member (asserted above).
      assertNull(gaugeVSAScriptable.getMember("value"));
   }

   @ParameterizedTest
   @CsvSource({
      "ranges, []",
      "rangeColors, []",
      "toolTip, ''"
   })
   void testGetSuffix(String propertyName, String expectedValue) {
      assertEquals(expectedValue, gaugeVSAScriptable.getSuffix(propertyName));
   }

   @Test
   void numericRangePropertiesAcceptStringsAndReadBackAsDoubles() {
      gaugeVSAScriptable.addProperties();
      gaugeVSAScriptable.putMember("min", "-5.5");
      gaugeVSAScriptable.putMember("max", "50");
      gaugeVSAScriptable.putMember("majorInc", "10");
      gaugeVSAScriptable.putMember("minorInc", "2.5");

      assertEquals(-5.5, (Double) gaugeVSAScriptable.getMember("min"));
      assertEquals(50.0, (Double) gaugeVSAScriptable.getMember("max"));
      assertEquals(10.0, (Double) gaugeVSAScriptable.getMember("majorInc"));
      assertEquals(2.5, (Double) gaugeVSAScriptable.getMember("minorInc"));
   }

   @Test
   void rangeGradientScriptValueOverridesDesignValueUntilReset() {
      gaugeVSAScriptable.addProperties();
      gaugeVSAssemblyInfo.setRangeGradientValue(true);

      gaugeVSAScriptable.putMember("rangeGradient", false);
      assertEquals(false, gaugeVSAScriptable.getMember("rangeGradient"));

      gaugeVSAssemblyInfo.resetRuntimeValues();
      assertEquals(true, gaugeVSAScriptable.getMember("rangeGradient"));
   }

   @Test
   void rangesAreReplacedByLaterWritesAndNullIsIgnored() {
      gaugeVSAScriptable.addProperties();
      gaugeVSAScriptable.putMember("ranges", new String[] { "10", "20", "30" });
      assertArrayEquals(new double[] { 10, 20, 30 },
                        (double[]) gaugeVSAScriptable.getMember("ranges"));

      gaugeVSAScriptable.putMember("ranges", new String[] { "5" });
      assertArrayEquals(new double[] { 5 }, (double[]) gaugeVSAScriptable.getMember("ranges"));

      gaugeVSAScriptable.putMember("ranges", null);
      assertArrayEquals(new double[] { 5 }, (double[]) gaugeVSAScriptable.getMember("ranges"));
   }

   @Test
   void rangeColorsAreKeptWhenNullIsAssigned() {
      gaugeVSAScriptable.addProperties();
      java.awt.Color[] colors = { java.awt.Color.RED, java.awt.Color.BLUE };
      gaugeVSAScriptable.putMember("ranges", new String[] { "10", "20" });
      gaugeVSAScriptable.putMember("rangeColors", colors);
      assertArrayEquals(colors, (java.awt.Color[]) gaugeVSAScriptable.getMember("rangeColors"));

      gaugeVSAScriptable.putMember("rangeColors", null);
      assertArrayEquals(colors, (java.awt.Color[]) gaugeVSAScriptable.getMember("rangeColors"));
   }
}
