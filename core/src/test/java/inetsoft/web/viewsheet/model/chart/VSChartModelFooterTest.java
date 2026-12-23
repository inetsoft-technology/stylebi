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
package inetsoft.web.viewsheet.model.chart;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.report.StyleConstants;
import inetsoft.report.composition.RuntimeViewsheet;
import inetsoft.report.composition.execution.ViewsheetSandbox;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Dimension;
import java.awt.Insets;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The chart model carries the resolved footer, its sentence and its height for the browser.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class VSChartModelFooterTest {
   @Test
   void aChartThatDrawsNoFooterSendsNoKey() {
      JsonNode plain = json(chart(VizMark.MODERN_LIGHT, null));
      JsonNode classic = json(chart(null, FooterFixtures.twoRows()));
      JsonNode empty = json(chart(VizMark.MODERN_LIGHT, FooterFixtures.empty(1)));

      for(JsonNode json : new JsonNode[] { plain, classic, empty }) {
         KEYS.forEach(key -> assertFalse(json.has(key), key));
      }

      assertEquals(json(chart(null, null)), classic, "a classic chart is as without the footer");
      assertEquals(plain, empty);
   }

   @Test
   void onlyTheFootersKeysAreNew() {
      ObjectNode json = json(chart(VizMark.MODERN_LIGHT, FooterFixtures.twoRows()));
      KEYS.forEach(key -> assertTrue(json.has(key), key));
      json.remove(KEYS);

      assertEquals(json(chart(VizMark.MODERN_LIGHT, null)), json);
   }

   @Test
   void theFooterIsTheOneOfTheDrawnSize() {
      ChartVSAssembly chart = chart(VizMark.MODERN_LIGHT, FooterFixtures.twoRows());
      ChartVSAssemblyInfo info = info(chart);
      info.setLayoutSize(new Dimension(320, 260));
      VSChartModel model = create(chart);

      assertEquals(320, model.getObjectFormat().getWidth(), 0, "premise: the drawn size");
      assertEquals(tree(info.resolveFooter(320, 260, false, false)), tree(model.getFooter()));
      assertNotEquals(tree(info.resolveFooter(600, 400, false, false)), tree(model.getFooter()),
                      "premise");
      assertEquals(info.getSpokenFooter(), model.getFooterSpoken());
      assertTrue(model.getFooterSpoken().contains("Source: sessions"), model.getFooterSpoken());
      assertEquals(model.getFooter().getLaneHeight() + TitleFooter.GAP, model.getFooterBand());
   }

   @Test
   void theBandIsWhatThePlotLost() throws Exception {
      // the padding differs by density
      for(int padding : new int[] { 0, 8, 12, 16 }) {
         for(int kind = 0; kind < 3; kind++) {
            for(boolean max : new boolean[] { false, true }) {
               ChartVSAssembly with = titled(kind, FooterFixtures.twoRows());
               ChartVSAssembly without = titled(kind, null);

               for(ChartVSAssembly chart : new ChartVSAssembly[] { with, without }) {
                  info(chart).setPadding(new Insets(padding, padding, padding, padding));
                  info(chart).setMaxSize(max ? new Dimension(1049, 262) : null);
               }

               VSChartModel model = create(with);
               String name = "title " + kind + ", enlarged " + max + ", padding " + padding;
               assertEquals(max, model.isMaxMode(), "premise");
               assertNotNull(model.getFooterBand(), name);
               assertEquals(VSUtil.getContentSize(without, info(without).getMaxSize()).height -
                               VSUtil.getContentSize(with, info(with).getMaxSize()).height,
                            model.getFooterBand(), name);
            }
         }
      }
   }

   @Test
   void anEnlargedChartLaysItOutAgain() {
      ChartVSAssembly chart = chart(VizMark.MODERN_LIGHT, FooterFixtures.texts(
         "One row that is long enough to be wrapped to a second line or cut at three hundred"));
      info(chart).setPixelSize(new Dimension(200, 400));
      ResolvedRichTitle small = create(chart).getFooter();
      info(chart).setMaxSize(new Dimension(1049, 700));
      VSChartModel model = create(chart);

      assertEquals(tree(info(chart).resolveFooter(1049, 700, true, false)),
                   tree(model.getFooter()));
      assertTrue(model.getFooter().getWidth() > small.getWidth());
   }

   // the title an enlarged chart draws can be taller, so the room under it is smaller
   @Test
   void anEnlargedChartDropsItForTheTitleItDraws() {
      ChartVSAssembly chart = chart(VizMark.MODERN_LIGHT, FooterFixtures.twoRows());
      ChartVSAssemblyInfo info = info(chart);
      RichTitle title = FooterFixtures.empty(2);
      title.getColumns().remove(1);
      title.getCells().removeIf(cell -> cell.getCol() == 1);

      for(TitleCell cell : title.getCells()) {
         cell.setMaxLines(2);
         cell.getRuns().add(new TextRun("r" + cell.getRow(),
                                        "Revenue by region and quarter for this fiscal year"));
      }

      info.setRichTitle(title);
      int differs = 0;

      for(int height = 120; height < 260; height++) {
         info.setMaxSize(new Dimension(700, height));
         info.setMaxModeLead(info.getRichTitleLaneWidth(700) - 120);
         assertTrue(info.getMaxModeTitleHeight() > info.getTitleHeight(700),
                    "premise: a taller title " + info.getTitleHeight(700));
         VSChartModel model = create(chart);
         assertEquals(info.getFooterBand(700, height, true),
                      model.getFooterBand() == null ? 0 : model.getFooterBand(), "" + height);
         assertEquals(model.getFooterBand() == null, model.getFooter() == null);
         differs += info.getFooterBand(700, height, true) ==
            info.getFooterBand(700, height, false) ? 0 : 1;
      }

      assertTrue(differs > 0, "premise: the taller title drops it earlier");
   }

   // the sentence isn't left behind
   @Test
   void aChartTooSmallSendsNothing() {
      ChartVSAssembly chart = chart(VizMark.MODERN_LIGHT, FooterFixtures.twoRows());
      info(chart).setPixelSize(new Dimension(400, 90));
      assertNotNull(info(chart).getSpokenFooter(), "premise: it has a sentence");
      KEYS.forEach(key -> assertFalse(json(chart).has(key), key));

      // also when only the enlarged or only the normal chart has room
      info(chart).setMaxSize(new Dimension(1000, 700));
      KEYS.forEach(key -> assertTrue(json(chart).has(key), key));
      info(chart).setPixelSize(new Dimension(600, 400));
      info(chart).setMaxSize(new Dimension(600, 90));
      KEYS.forEach(key -> assertFalse(json(chart).has(key), key));
   }

   @Test
   void theDarkLookHasItsOwnInk() {
      String light = ink(chart(VizMark.MODERN_LIGHT, FooterFixtures.texts("Source")));
      String dark = ink(chart(VizMark.MODERN_DARK, FooterFixtures.texts("Source")));

      assertTrue(light.matches("#[0-9a-f]{6}"), light);
      assertNotEquals(light, dark);
      ChartVSAssembly enlarged = chart(VizMark.MODERN_DARK, FooterFixtures.texts("Source"));
      info(enlarged).setMaxSize(new Dimension(1000, 700));
      assertEquals(dark, ink(enlarged));

      // the author's own background decides, not the look
      ChartVSAssembly own = chart(VizMark.MODERN_LIGHT, FooterFixtures.texts("Source"));
      info(own).getFormat().getUserDefinedFormat().setBackgroundValue("#222222");
      assertEquals(dark, ink(own));
      info(own).setMaxSize(new Dimension(1000, 700));
      assertEquals(dark, ink(own));
   }

   @Test
   void beforeTheDataIsReadTheTimeIsBlank() {
      ChartVSAssembly chart = chart(VizMark.MODERN_LIGHT, FooterFixtures.updated());
      VSChartModel pending = create(chart);
      assertEquals("Source: Billing|Updated \u00a0", FooterFixtures.drawn(pending.getFooter()));

      info(chart).setDataTime(DataTime.of(1_700_000_000_000L));
      VSChartModel read = create(chart);
      assertTrue(FooterFixtures.drawn(read.getFooter()).contains("2023-11-1"),
                 FooterFixtures.drawn(read.getFooter()));
      assertEquals(pending.getFooterBand(), read.getFooterBand());
   }

   private static String ink(ChartVSAssembly chart) {
      return json(chart).get("footer").get("cells").get(0).get("lines").get(0).get("runs").get(0)
         .get("color").asText();
   }

   private static JsonNode tree(ResolvedRichTitle footer) {
      return new ObjectMapper().valueToTree(footer);
   }

   private static ObjectNode json(ChartVSAssembly chart) {
      ObjectNode json = new ObjectMapper().valueToTree(create(chart));
      assertNotNull(json.remove("genTime"), "premise: the time of the model");
      return json;
   }

   private static VSChartModel create(ChartVSAssembly chart) {
      RuntimeViewsheet rvs = mock(RuntimeViewsheet.class);
      ViewsheetSandbox box = mock(ViewsheetSandbox.class);
      when(rvs.getViewsheetSandbox()).thenReturn(Optional.of(box));
      when(box.getViewsheet()).thenReturn(chart.getViewsheet());
      return new VSChartModel.VSChartModelFactory().createModel(chart, rvs);
   }

   // a plain title, a rich one, or none
   private static ChartVSAssembly titled(int kind, RichTitle footer) throws Exception {
      ChartVSAssembly chart = chart(VizMark.MODERN_LIGHT, footer);

      if(kind == 1) {
         info(chart).setRichTitle(RichTitleFixtures.pattern("A"));
      }
      else if(kind == 2) {
         info(chart).setTitleVisibleValue(false);
         info(chart).setTitleVisible(false);
      }

      return chart;
   }

   private static ChartVSAssembly chart(VizMark mark, RichTitle footer) {
      Viewsheet vs = new Viewsheet();
      ChartVSAssembly chart = new ChartVSAssembly(vs, "Chart1");
      vs.addAssembly(chart);
      ChartVSAssemblyInfo info = info(chart);
      info.setVizMark(mark);
      info.setPixelSize(new Dimension(600, 400));
      info.setPadding(new Insets(3, 10, 5, 12));
      info.getFormat().getUserDefinedFormat().setBorders(new Insets(
         StyleConstants.THICK_LINE, StyleConstants.THIN_LINE, StyleConstants.MEDIUM_LINE,
         StyleConstants.THICK_LINE));
      info.setFooter(footer);
      return chart;
   }

   private static ChartVSAssemblyInfo info(ChartVSAssembly chart) {
      return chart.getChartInfo();
   }

   private static final List<String> KEYS = List.of("footer", "footerSpoken", "footerBand");
}
