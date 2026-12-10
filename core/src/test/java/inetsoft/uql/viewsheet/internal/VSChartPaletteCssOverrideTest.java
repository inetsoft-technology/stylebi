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
package inetsoft.uql.viewsheet.internal;

import inetsoft.graph.EGraph;
import inetsoft.graph.Plotter;
import inetsoft.graph.VGraph;
import inetsoft.graph.aesthetic.CategoricalColorFrame;
import inetsoft.graph.aesthetic.ColorFrame;
import inetsoft.graph.data.DataSet;
import inetsoft.graph.data.DefaultDataSet;
import inetsoft.graph.element.GraphElement;
import inetsoft.graph.element.PointElement;
import inetsoft.graph.visual.PointVO;
import inetsoft.report.composition.graph.GraphGenerator;
import inetsoft.report.composition.graph.GraphUtil;
import inetsoft.report.internal.binding.BaseField;
import inetsoft.sree.SreeEnv;
import inetsoft.sree.security.OrganizationManager;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.VariableTable;
import inetsoft.uql.util.XSourceInfo;
import inetsoft.uql.viewsheet.ChartVSAssembly;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.ColorPalettes;
import inetsoft.util.DataSpace;
import inetsoft.util.css.CSSDictionary;
import inetsoft.util.graphics.SVGSupport;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * A live format.css override is the only way to prove modernPalette()/darkPalette() actually
 * read from CSS rather than the fallback constants - defaults.css declares the same colors the
 * fallback produces, so an assertion that passes on both paths proves nothing. This class writes
 * (and always removes) a real dataspace file, so it is isolated from VSChartPaletteDefaultsTest.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class }, initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class VSChartPaletteCssOverrideTest {
   private SVGSupport savedSvgSupport;

   // painting a graph asks for the SVG support; no test here needs a real one
   @BeforeEach
   void stubSvgSupport() {
      savedSvgSupport = SVGSupport._CACHE[0];
      SVGSupport._CACHE[0] = mock(SVGSupport.class);
   }

   @AfterEach
   void cleanup() throws Exception {
      SVGSupport._CACHE[0] = savedSvgSupport;
      SreeEnv.setProperty("viewsheet.modernVisualization", null);
      DataSpace space = DataSpace.getDataSpace();

      if(space.exists("portal", "format.css")) {
         space.delete("portal", "format.css");
      }

      forceReload();
      VSChartPaletteDefaults.clearMemo();
      CSSDictionary.resetDictionaryCache();

      // the org-scoped ColorPalettes cache has no reset hook of its own - it only refreshes when
      // the CSS stamp advances past its internal 'last' field. Confirm the reload above actually
      // picked the clean defaults.css back up, so this class does not poison later tests.
      assertEquals(new Color(0x0490FF), VSChartPaletteDefaults.modernPalette()[0]);
   }

   // Only a CSS value that differs from MODERN_HEAD can prove resolution actually flipped to CSS -
   // defaults.css and the fallback agree everywhere else, so any assertion using shared values
   // would pass whether or not CSS is even consulted.
   @Test
   void modernPaletteFollowsFormatCssOverride() throws Exception {
      writeFormatCss("ChartPalette[name='Modern'][index='1'] { color: #ff00ff; }");
      forceReload();
      VSChartPaletteDefaults.clearMemo();
      CSSDictionary.resetDictionaryCache();

      Color[] modern = VSChartPaletteDefaults.modernPalette();

      assertEquals(new Color(0xff00ff), modern[0]);
      // untouched indexes still come from the CSS declaration, not a partial substitution
      assertEquals(new Color(0xFF5A35), modern[1]);
   }

   // Reproduces the reported failure: a malformed index on one ChartPalette rule throws during
   // ColorPalettes' lazy load. Its load-failure catch never reaches paletteMap.put(...), so a
   // first-time load for an org leaves that org's map entry null and the next getPalette() call
   // NPEs on the missing entry. resolve() must degrade to the head constants instead of
   // propagating that failure into the chart render.
   @Test
   void modernPaletteFallsBackWhenCssResolutionThrows() throws Exception {
      writeFormatCss("ChartPalette[name='Modern'][index='1a'] { color: #ff00ff; }");
      forceReload();
      VSChartPaletteDefaults.clearMemo();
      CSSDictionary.resetDictionaryCache();

      Color[] modern = assertDoesNotThrow(VSChartPaletteDefaults::modernPalette);

      assertEquals(40, modern.length);
      assertEquals(new Color(0x0490FF), modern[0]);
      assertEquals(new Color(0x8ED604), modern[7]);
   }

   // pickerPalette() resolves the Default palette directly, bypassing resolve()/the memo
   // entirely, so it needs its own proof that the same guard covers it.
   @Test
   void pickerPaletteFallsBackWhenCssResolutionThrows() throws Exception {
      SreeEnv.setProperty("viewsheet.modernVisualization", "false");
      writeFormatCss("ChartPalette[name='Default'][index='1a'] { color: #ff00ff; }");
      forceReload();
      VSChartPaletteDefaults.clearMemo();
      CSSDictionary.resetDictionaryCache();

      Color[] picker = assertDoesNotThrow(() -> VSChartPaletteDefaults.pickerPalette(VizContext.ofGate()));

      assertEquals(40, picker.length);
      assertEquals(CategoricalColorFrame.COLOR_PALETTE.get(0), picker[0]);
   }

   // Bug #83163 / #83033 criterion: a palette override reaches the drawn dot. A modern light plain
   // point whose slot 1 is #4C8CFA through the organization's format.css has the frame value
   // 0x4C8CFA, no alpha hint, and the dot's centre pixel is rgb(76,140,250), not 0.75 of it.
   @Test
   void aModernPlainPointDrawsAnOverriddenSlotOneAsTheDotColour() throws Exception {
      SreeEnv.setProperty("viewsheet.modernVisualization", "true");
      writeFormatCss("ChartPalette[name='Modern'][index='1'] { color: #4C8CFA; }");
      forceReload();
      VSChartPaletteDefaults.clearMemo();
      CSSDictionary.resetDictionaryCache();

      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      chart.getVSAssemblyInfo().initDefaultFormat();
      ChartVSAssemblyInfo info = (ChartVSAssemblyInfo) chart.getVSAssemblyInfo();
      VSChartDimensionRef state = new VSChartDimensionRef(new BaseField("State"));
      state.setGroupColumnValue("State");
      VSChartAggregateRef total = new VSChartAggregateRef();
      total.setDataRef(new BaseField("Total"));
      total.setFormulaValue("Sum");
      VSChartInfo cinfo = new DefaultVSChartInfo();
      cinfo.setChartType(GraphTypes.CHART_POINT);
      cinfo.setRTChartType(GraphTypes.CHART_POINT);
      cinfo.addXField(state);
      cinfo.addYField(total);
      cinfo.updateChartType(false);
      info.setVSChartInfo(cinfo);
      info.setVizMark(VizMark.MODERN_LIGHT);
      info.seedChromeDefaults(VizContext.of(info));

      Object[][] rows = {
         { "State", GraphUtil.getName(total) },
         { "CA", 200.0 },
         { "NY", 50.0 },
         { "TX", 1200.0 },
      };
      GraphGenerator gen = GraphGenerator.getGenerator(
         info, null, new DefaultDataSet(rows), new VariableTable(), null, XSourceInfo.NONE, null);
      EGraph graph = gen.createEGraph();
      DataSet data = gen.getData();
      PointElement elem = null;

      for(int i = 0; i < graph.getElementCount(); i++) {
         if(graph.getElement(i) instanceof PointElement point) {
            elem = point;
         }
      }

      assertNotNull(elem, "premise: a point element");
      Color slot = new Color(0x4C8CFA);
      assertEquals(slot, ((ColorFrame) elem.getColorFrame()).getColor(data, elem.getVar(0), 0));
      assertNull(elem.getHint(GraphElement.HINT_ALPHA));

      int w = 400;
      int h = 300;
      VGraph vgraph = Plotter.getPlotter(graph).plotAndLayout(data, 0, 0, w, h);
      BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = image.createGraphics();

      try {
         vgraph.paintGraph(g, false);
      }
      finally {
         g.dispose();
      }

      PointVO dot = null;

      for(int i = 0; i < vgraph.getVisualCount(); i++) {
         if(vgraph.getVisual(i) instanceof PointVO vo) {
            dot = vo;
            break;
         }
      }

      assertNotNull(dot, "premise: a drawn dot");
      Rectangle2D box = dot.getShapes()[0].getBounds2D();
      // the visual's shape is in the graph's y-up space; the image is y-down
      Color pixel = new Color(image.getRGB((int) Math.round(box.getCenterX()),
                                           h - 1 - (int) Math.round(box.getCenterY())), true);
      assertEquals(new Color(76, 140, 250, 255), pixel);
   }

   private void writeFormatCss(String content) throws IOException {
      DataSpace space = DataSpace.getDataSpace();
      space.withOutputStream("portal", "format.css",
                              out -> out.write(content.getBytes(StandardCharsets.UTF_8)));
   }

   // ColorPalettes caches per org with no reset hook, only refreshing once its internal
   // last-modified stamp is stale. Clearing the current org's entry and zeroing that stamp forces
   // the next getPalette() call to genuinely reload from CSS, regardless of the 10s staleness
   // window CSSDictionary keeps on top of it.
   private void forceReload() throws Exception {
      Field singletonField = ColorPalettes.class.getDeclaredField("singleton");
      singletonField.setAccessible(true);
      Object singleton = singletonField.get(null);

      Field paletteMapField = ColorPalettes.class.getDeclaredField("paletteMap");
      paletteMapField.setAccessible(true);
      Map<?, ?> paletteMap = (Map<?, ?>) paletteMapField.get(singleton);
      paletteMap.remove(OrganizationManager.getInstance().getCurrentOrgID());

      Field lastField = ColorPalettes.class.getDeclaredField("last");
      lastField.setAccessible(true);
      lastField.setLong(singleton, 0L);
   }
}
