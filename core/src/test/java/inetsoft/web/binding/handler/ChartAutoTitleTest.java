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
package inetsoft.web.binding.handler;

import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.graph.ChartRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.*;

/**
 * The title a chart gets from its binding while its author has not set one.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartAutoTitleTest {
   private static final String DEFAULT = ChartVSAssemblyInfo.DEFAULT_TITLE;

   @Test
   void titleNamesTheYFieldsByTheXFields() {
      assertEquals("Sum(DISCOUNT) by CATEGORY_NAME",
                   ChartAutoTitle.titleFor(refs("CATEGORY_NAME"), refs("Sum(DISCOUNT)")));
      assertEquals("Sum(SALES), Sum(PROFIT) by REGION, SEGMENT",
                   ChartAutoTitle.titleFor(refs("REGION", "SEGMENT"),
                                           refs("Sum(SALES)", "Sum(PROFIT)")));
   }

   @Test
   void titleOfOneAxisIsItsFields() {
      assertEquals("CATEGORY_NAME", ChartAutoTitle.titleFor(refs("CATEGORY_NAME"), refs()));
      assertEquals("Sum(DISCOUNT)", ChartAutoTitle.titleFor(refs(), refs("Sum(DISCOUNT)")));
   }

   @Test
   void titleOfNoFieldsIsNull() {
      assertNull(ChartAutoTitle.titleFor(refs(), refs()));
      assertNull(ChartAutoTitle.titleFor(null, null));
      assertNull(ChartAutoTitle.titleFor((VSChartInfo) null));
      // fields without a name do not make a title either
      assertNull(ChartAutoTitle.titleFor(refs(""), new ChartRef[] { null }));
   }

   @Test
   void titleNamesAtMostThreeFieldsOfAnAxis() {
      assertEquals("A, B, C, ... by X",
                   ChartAutoTitle.titleFor(refs("X"), refs("A", "B", "C", "D")));
   }

   @Test
   void defaultTitleFollowsTheBinding() {
      ChartVSAssemblyInfo oinfo = info(DEFAULT, binding(refs(), refs()));
      ChartVSAssemblyInfo ninfo = info(DEFAULT, binding(refs("CAT"), refs("Sum(DISC)")));

      ChartAutoTitle.sync(oinfo, ninfo);

      verify(ninfo).setTitleValue("Sum(DISC) by CAT");
   }

   @Test
   void generatedTitleFollowsTheNextBinding() {
      ChartVSAssemblyInfo oinfo = info("Sum(DISC) by CAT", binding(refs("CAT"), refs("Sum(DISC)")));
      ChartVSAssemblyInfo ninfo = info("Sum(DISC) by CAT", binding(refs("REGION"), refs("Sum(DISC)")));

      ChartAutoTitle.sync(oinfo, ninfo);

      verify(ninfo).setTitleValue("Sum(DISC) by REGION");
   }

   @Test
   void titleReturnsToTheDefaultWhenTheBindingIsCleared() {
      ChartVSAssemblyInfo oinfo = info("Sum(DISC) by CAT", binding(refs("CAT"), refs("Sum(DISC)")));
      ChartVSAssemblyInfo ninfo = info("Sum(DISC) by CAT", binding(refs(), refs()));

      ChartAutoTitle.sync(oinfo, ninfo);

      verify(ninfo).setTitleValue(DEFAULT);
   }

   @Test
   void titleTheAuthorSetIsLeftAlone() {
      for(String title : new String[] { "Revenue by category", "=field['x']", "$(title)", "" }) {
         ChartVSAssemblyInfo oinfo = info(title, binding(refs(), refs()));
         ChartVSAssemblyInfo ninfo = info(title, binding(refs("CAT"), refs("Sum(DISC)")));

         ChartAutoTitle.sync(oinfo, ninfo);

         verify(ninfo, never()).setTitleValue(anyString());
      }
   }

   @Test
   void titleOfAWizardChartIsLeftAlone() {
      ChartVSAssemblyInfo oinfo = info(DEFAULT, binding(refs(), refs()));
      ChartVSAssemblyInfo ninfo = info(DEFAULT, binding(refs("CAT"), refs("Sum(DISC)")));
      when(ninfo.isWizardTemporary()).thenReturn(true);

      ChartAutoTitle.sync(oinfo, ninfo);

      verify(ninfo, never()).setTitleValue(anyString());
   }

   @Test
   void titleIsNotWrittenWhenItWouldNotChange() {
      ChartVSAssemblyInfo oinfo = info("Sum(DISC) by CAT", binding(refs("CAT"), refs("Sum(DISC)")));
      ChartVSAssemblyInfo ninfo = info("Sum(DISC) by CAT", binding(refs("CAT"), refs("Sum(DISC)")));

      ChartAutoTitle.sync(oinfo, ninfo);

      verify(ninfo, never()).setTitleValue(anyString());
   }

   @Test
   void classicChartKeepsItsTitleAfterABindingChange() {
      ChartVSAssemblyInfo oinfo = info(DEFAULT, binding(refs(), refs()));
      ChartVSAssemblyInfo ninfo = info(DEFAULT, binding(refs("CAT"), refs("Sum(DISC)")));
      when(ninfo.getVizMark()).thenReturn(null);

      ChartAutoTitle.sync(oinfo, ninfo);

      verify(ninfo, never()).setTitleValue(anyString());
   }

   @Test
   void classicChartKeepsAGeneratedLookingTitle() {
      ChartVSAssemblyInfo oinfo = info("Sum(DISC) by CAT", binding(refs("CAT"), refs("Sum(DISC)")));
      ChartVSAssemblyInfo ninfo = info("Sum(DISC) by CAT", binding(refs("REGION"), refs("Sum(DISC)")));
      when(ninfo.getVizMark()).thenReturn(null);

      ChartAutoTitle.sync(oinfo, ninfo);

      verify(ninfo, never()).setTitleValue(anyString());
   }

   @Test
   void markedDarkChartIsRetitled() {
      ChartVSAssemblyInfo oinfo = info(DEFAULT, binding(refs(), refs()));
      ChartVSAssemblyInfo ninfo = info(DEFAULT, binding(refs("CAT"), refs("Sum(DISC)")));
      when(ninfo.getVizMark()).thenReturn(VizMark.MODERN_DARK);

      ChartAutoTitle.sync(oinfo, ninfo);

      verify(ninfo).setTitleValue("Sum(DISC) by CAT");
   }

   @Test
   void aRunReadingChartTakesTheAutoText() {
      TextRun run = new TextRun("r1", DEFAULT);
      ChartVSAssemblyInfo oinfo = info(DEFAULT, binding(refs(), refs()));
      ChartVSAssemblyInfo ninfo = info(DEFAULT, binding(refs("CAT"), refs("Sum(DISC)")));
      when(ninfo.getRichTitle()).thenReturn(richTitle(run));

      ChartAutoTitle.sync(oinfo, ninfo);

      assertEquals("Sum(DISC) by CAT", run.getValue().getDValue());
   }

   @Test
   void aRunReadingThePreviousAutoTextFollows() {
      TextRun run = new TextRun("r1", "Sum(DISC) by CAT");
      ChartVSAssemblyInfo oinfo = info("Sum(DISC) by CAT", binding(refs("CAT"), refs("Sum(DISC)")));
      ChartVSAssemblyInfo ninfo = info("Sum(DISC) by CAT", binding(refs("REGION"), refs("Sum(DISC)")));
      when(ninfo.getRichTitle()).thenReturn(richTitle(run));

      ChartAutoTitle.sync(oinfo, ninfo);

      assertEquals("Sum(DISC) by REGION", run.getValue().getDValue());
   }

   @Test
   void aRunReturnsToTheDefaultWhenTheBindingIsCleared() {
      TextRun run = new TextRun("r1", "Sum(DISC) by CAT");
      ChartVSAssemblyInfo oinfo = info("Sum(DISC) by CAT", binding(refs("CAT"), refs("Sum(DISC)")));
      ChartVSAssemblyInfo ninfo = info("Sum(DISC) by CAT", binding(refs(), refs()));
      when(ninfo.getRichTitle()).thenReturn(richTitle(run));

      ChartAutoTitle.sync(oinfo, ninfo);

      assertEquals(DEFAULT, run.getValue().getDValue());
   }

   @Test
   void editedExpressionVariableAndBadgeRunsStay() {
      TextRun edited = new TextRun("r1", "Revenue");
      TextRun expression = new TextRun("r2", "=a");
      TextRun variable = new TextRun("r3", "$(v)");
      BadgeRun badge = new BadgeRun("r4", DEFAULT);
      ChartVSAssemblyInfo oinfo = info(DEFAULT, binding(refs(), refs()));
      ChartVSAssemblyInfo ninfo = info(DEFAULT, binding(refs("CAT"), refs("Sum(DISC)")));
      when(ninfo.getRichTitle()).thenReturn(richTitle(edited, expression, variable, badge));

      ChartAutoTitle.sync(oinfo, ninfo);

      assertEquals("Revenue", edited.getValue().getDValue());
      assertEquals("=a", expression.getValue().getDValue());
      assertEquals("$(v)", variable.getValue().getDValue());
      assertEquals(DEFAULT, badge.getValue().getDValue());
   }

   @Test
   void aWizardChartsRunFollowsAndAnUnmarkedOneIsSkipped() {
      TextRun wizardRun = new TextRun("r1", DEFAULT);
      ChartVSAssemblyInfo woinfo = info(DEFAULT, binding(refs(), refs()));
      ChartVSAssemblyInfo wninfo = info(DEFAULT, binding(refs("CAT"), refs("Sum(DISC)")));
      when(wninfo.isWizardTemporary()).thenReturn(true);
      when(wninfo.getRichTitle()).thenReturn(richTitle(wizardRun));
      ChartAutoTitle.sync(woinfo, wninfo);
      assertEquals("Sum(DISC) by CAT", wizardRun.getValue().getDValue());
      verify(wninfo, never()).setTitleValue(anyString());

      TextRun classicRun = new TextRun("r1", DEFAULT);
      ChartVSAssemblyInfo coinfo = info(DEFAULT, binding(refs(), refs()));
      ChartVSAssemblyInfo cninfo = info(DEFAULT, binding(refs("CAT"), refs("Sum(DISC)")));
      when(cninfo.getVizMark()).thenReturn(null);
      when(cninfo.getRichTitle()).thenReturn(richTitle(classicRun));
      ChartAutoTitle.sync(coinfo, cninfo);
      assertEquals(DEFAULT, classicRun.getValue().getDValue());
   }

   @Test
   void thePlainTitleIsUnchangedByRuns() {
      TextRun run = new TextRun("r1", DEFAULT);
      ChartVSAssemblyInfo oinfo = info(DEFAULT, binding(refs(), refs()));
      ChartVSAssemblyInfo ninfo = info(DEFAULT, binding(refs("CAT"), refs("Sum(DISC)")));
      when(ninfo.getRichTitle()).thenReturn(richTitle(run));

      ChartAutoTitle.sync(oinfo, ninfo);

      verify(ninfo).setTitleValue("Sum(DISC) by CAT");
      assertEquals("Sum(DISC) by CAT", run.getValue().getDValue());

      // an edited plain title stays while a run still reading the default moves
      TextRun run2 = new TextRun("r1", DEFAULT);
      ChartVSAssemblyInfo oinfo2 = info("Revenue", binding(refs(), refs()));
      ChartVSAssemblyInfo ninfo2 = info("Revenue", binding(refs("CAT"), refs("Sum(DISC)")));
      when(ninfo2.getRichTitle()).thenReturn(richTitle(run2));

      ChartAutoTitle.sync(oinfo2, ninfo2);

      verify(ninfo2, never()).setTitleValue(anyString());
      assertEquals("Sum(DISC) by CAT", run2.getValue().getDValue());
   }

   private static RichTitle richTitle(TitleRun... runs) {
      RichTitle rt = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(Arrays.asList(runs));
      rt.getCells().add(cell);
      return rt;
   }

   private static ChartRef[] refs(String... views) {
      ChartRef[] refs = new ChartRef[views.length];

      for(int i = 0; i < views.length; i++) {
         refs[i] = mock(ChartRef.class);
         when(refs[i].toView()).thenReturn(views[i]);
      }

      return refs;
   }

   private static VSChartInfo binding(ChartRef[] xfields, ChartRef[] yfields) {
      VSChartInfo info = mock(VSChartInfo.class);
      when(info.getXFields()).thenReturn(xfields);
      when(info.getYFields()).thenReturn(yfields);
      return info;
   }

   private static ChartVSAssemblyInfo info(String title, VSChartInfo binding) {
      ChartVSAssemblyInfo info = mock(ChartVSAssemblyInfo.class);
      when(info.getTitleValue()).thenReturn(title);
      when(info.getVSChartInfo()).thenReturn(binding);
      when(info.getVizMark()).thenReturn(VizMark.MODERN_LIGHT);
      return info;
   }
}
