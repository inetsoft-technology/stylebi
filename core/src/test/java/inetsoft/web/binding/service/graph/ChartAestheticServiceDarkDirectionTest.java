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
package inetsoft.web.binding.service.graph;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.asset.AggregateFormula;
import inetsoft.uql.viewsheet.graph.*;
import inetsoft.uql.viewsheet.graph.aesthetic.*;
import inetsoft.web.binding.model.ChartBindingModel;
import inetsoft.web.binding.model.graph.ChartAggregateRefModel;
import inetsoft.web.binding.model.graph.aesthetic.*;
import inetsoft.web.binding.service.graph.aesthetic.ColorFrameModelFactory;
import inetsoft.web.binding.service.graph.aesthetic.VisualFrameModelFactory;
import inetsoft.web.binding.service.graph.aesthetic.VisualFrameModelFactoryService;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * Issue #83363, Requirement 4 and AC11: a Teal picked in the colour pane of a marked contour
 * comes back unflagged with darkDirection=true and is stamped on the chart level only; the
 * binding model carries the chart-level darkDirection from followsMarkDirection.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartAestheticServiceDarkDirectionTest {
   // AC11: picking Teal from another ramp saves darkDirection with no authorRamp
   @Test
   void ac11ATealPickIsStampedOnTheChartLevel() {
      VSChartInfo info = contour(authorAmber());
      service().updateVisualFrames(pick(GraphTypes.CHART_SCATTER_CONTOUR, true), info, info);

      assertInstanceOf(TealColorFrameWrapper.class, info.getColorFrameWrapper());
      TealColorFrameWrapper wrapper = (TealColorFrameWrapper) info.getColorFrameWrapper();
      assertTrue(wrapper.isDarkDirection());
      assertFalse(wrapper.isAuthorRamp());
   }

   // AC22: a Teal model without darkDirection (Apply without a pick, Reset to Default) sets none
   @Test
   void ac22AModelWithoutTheFlagStampsNothing() {
      VSChartInfo info = contour(authorAmber());
      service().updateVisualFrames(pick(GraphTypes.CHART_SCATTER_CONTOUR, false), info, info);
      assertFalse(((TealColorFrameWrapper) info.getColorFrameWrapper()).isDarkDirection());
   }

   // Req 2 keeps: Apply without a pick keeps a flag already set (the wrapper is kept)
   @Test
   void anApplyWithoutAPickKeepsTheFlag() {
      TealColorFrameWrapper flagged = new TealColorFrameWrapper();
      flagged.setDarkDirection(true);
      VSChartInfo info = contour(flagged);
      ChartBindingModel model = new ChartBindingModel();
      model.setChartType(GraphTypes.CHART_SCATTER_CONTOUR);
      model.setColorFrame(service().createModel(flagged));
      service().updateVisualFrames(model, info, info);
      assertSame(flagged, info.getColorFrameWrapper());
      assertTrue(flagged.isDarkDirection());
   }

   // AC11 / AC25: no stamp for a non-contour
   @Test
   void noStampForANonContour() {
      VSChartInfo info = contour(authorAmber());
      info.setChartType(GraphTypes.CHART_POINT);
      service().updateVisualFrames(pick(GraphTypes.CHART_POINT, true), info, info);
      assertFalse(((TealColorFrameWrapper) info.getColorFrameWrapper()).isDarkDirection());
   }

   // AC11-4 / AC25: no stamp for an author Teal (a changed pick sets the author flag)
   @Test
   void noStampForAnAuthorTeal() {
      VSChartInfo info = contour(authorAmber());
      ChartBindingModel model = pick(GraphTypes.CHART_SCATTER_CONTOUR, true);
      model.getColorFrame().setChanged(true);
      service().updateVisualFrames(model, info, info);
      TealColorFrameWrapper wrapper = (TealColorFrameWrapper) info.getColorFrameWrapper();
      assertTrue(wrapper.isAuthorRamp());
      assertFalse(wrapper.isDarkDirection());
   }

   // AC25: no stamp for an aggregate's own frame
   @Test
   void noStampForAnAggregate() {
      VSChartInfo info = contour(authorAmber());
      VSChartAggregateRef aggr = new VSChartAggregateRef();
      aggr.setColumnValue("Units");
      aggr.setFormula(AggregateFormula.SUM);
      aggr.setColorFrameWrapper(authorAmber());
      ChartAggregateRefModel model = new ChartAggregateRefModel();
      model.setChartType(GraphTypes.CHART_SCATTER_CONTOUR);
      TealColorModel teal = new TealColorModel();
      teal.setDarkDirection(true);
      model.setColorFrame(teal);
      service().updateVisualFrames(model, info, aggr);
      assertInstanceOf(TealColorFrameWrapper.class, aggr.getColorFrameWrapper());
      assertFalse(((TealColorFrameWrapper) aggr.getColorFrameWrapper()).isDarkDirection());
   }

   // AC25: no stamp for a colour field (its ref is pasted, never stamped)
   @Test
   void noStampForAColourField() {
      VSChartInfo info = contour(authorAmber());
      ChartBindingModel model = pick(GraphTypes.CHART_SCATTER_CONTOUR, false);
      TealColorFrameWrapper fieldWrapper = new TealColorFrameWrapper();
      VSAestheticRef ref = new VSAestheticRef();
      ref.setVisualFrameWrapper(fieldWrapper);
      info.setColorField(ref);
      service().updateVisualFrames(model, info, info);
      assertFalse(fieldWrapper.isDarkDirection());
      assertFalse(((TealColorFrameWrapper) info.getColorFrameWrapper()).isDarkDirection());
   }

   // R4 server state: loadVisualFrames sets darkDirection from followsMarkDirection
   @Test
   void loadVisualFramesSetsDarkDirectionFromFollowsMarkDirection() {
      TealColorFrameWrapper flagged = new TealColorFrameWrapper();
      flagged.setDarkDirection(true);
      assertTrue(load(contour(flagged)).getColorFrame().isDarkDirection(), "flagged seeded Teal");

      assertFalse(load(contour(new TealColorFrameWrapper())).getColorFrame().isDarkDirection(),
                  "unflagged Teal");

      TealColorFrameWrapper author = new TealColorFrameWrapper();
      author.setDarkDirection(true);
      author.setAuthorRamp(true);
      assertFalse(load(contour(author)).getColorFrame().isDarkDirection(), "author Teal");

      // the constructor does not read it
      assertFalse(new TealColorModel(flagged).isDarkDirection());
   }

   // R4 server state: only the chart-level model, not an aggregate's
   @Test
   void loadVisualFramesLeavesAnAggregateAlone() {
      TealColorFrameWrapper flagged = new TealColorFrameWrapper();
      flagged.setDarkDirection(true);
      VSChartAggregateRef aggr = new VSChartAggregateRef();
      aggr.setColumnValue("Units");
      aggr.setFormula(AggregateFormula.SUM);
      aggr.setColorFrameWrapper(flagged);
      aggr.setShapeFrameWrapper(null);
      aggr.setSizeFrameWrapper(null);
      aggr.setLineFrameWrapper(null);
      aggr.setTextureFrameWrapper(null);
      ChartAggregateRefModel model = new ChartAggregateRefModel();
      service().loadVisualFrames(model, contour(new TealColorFrameWrapper()), aggr);
      assertFalse(model.getColorFrame().isDarkDirection());
   }

   private static ChartBindingModel load(VSChartInfo info) {
      ChartBindingModel model = new ChartBindingModel();
      service().loadVisualFrames(model, info, info);
      return model;
   }

   // a Teal the pane sends back from another ramp: unchanged, with darkDirection when asked
   private static ChartBindingModel pick(int chartType, boolean darkDirection) {
      ChartBindingModel model = new ChartBindingModel();
      model.setChartType(chartType);
      TealColorModel teal = new TealColorModel();
      teal.setChanged(false);
      teal.setDarkDirection(darkDirection);
      model.setColorFrame(teal);
      return model;
   }

   private static AmberColorFrameWrapper authorAmber() {
      AmberColorFrameWrapper amber = new AmberColorFrameWrapper();
      amber.setAuthorRamp(true);
      return amber;
   }

   // a scatter contour whose only frame is the chart-level ramp
   private static VSChartInfo contour(ColorFrameWrapper ramp) {
      VSChartInfo info = new VSChartInfo();
      info.setChartType(GraphTypes.CHART_SCATTER_CONTOUR);
      info.setColorFrameWrapper(ramp);
      info.setShapeFrameWrapper(null);
      info.setSizeFrameWrapper(null);
      info.setLineFrameWrapper(null);
      info.setTextureFrameWrapper(null);
      return info;
   }

   private static TestService service() {
      return new TestService();
   }

   private static final class TestService extends ChartAestheticService {
      TestService() {
         List<VisualFrameModelFactory<?, ?>> factories = new ArrayList<>();
         factories.add(new ColorFrameModelFactory.TealColorFactory());
         factories.add(new ColorFrameModelFactory.AmberColorFactory());
         factories.add(new ColorFrameModelFactory.StaticColorFrameFactory());
         vfactory = new VisualFrameModelFactoryService(factories);
         ReflectionTestUtils.setField(this, ChartAestheticService.class, "vfactoryService",
                                      vfactory, VisualFrameModelFactoryService.class);
         ReflectionTestUtils.setField(this, ChartAestheticService.class, "afactoryService",
                                      mock(AestheticRefModelFactory.class),
                                      AestheticRefModelFactory.class);
      }

      ColorFrameModel createModel(ColorFrameWrapper wrapper) {
         return vfactory.createVisualFrameModel(wrapper);
      }

      private final VisualFrameModelFactoryService vfactory;
   }
}
