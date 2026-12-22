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
package inetsoft.web.composer.vs.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.LibManagerTestConfiguration;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.ViewsheetInfo;
import inetsoft.uql.viewsheet.graph.ChartDescriptor;
import inetsoft.uql.viewsheet.internal.richtitle.TextRun;
import inetsoft.uql.viewsheet.internal.richtitle.TitleCell;
import inetsoft.uql.viewsheet.internal.richtitle.TitleColumn;
import inetsoft.uql.viewsheet.internal.richtitle.TitleRow;
import inetsoft.uql.viewsheet.internal.richtitle.TitleRun;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.richtitle.BadgeRun;
import inetsoft.uql.viewsheet.internal.richtitle.KeyRun;
import inetsoft.uql.viewsheet.internal.richtitle.Polarity;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitle;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleFixtures;
import inetsoft.uql.viewsheet.internal.richtitle.RichTitleRuleFixtures;
import inetsoft.uql.viewsheet.internal.richtitle.RunColor;
import inetsoft.uql.viewsheet.internal.richtitle.TitleProperty;
import inetsoft.uql.viewsheet.internal.richtitle.TitleScript;
import inetsoft.uql.viewsheet.internal.richtitle.TitleWriter;
import inetsoft.uql.viewsheet.internal.richtitle.Tone;
import inetsoft.web.composer.model.vs.TitlePropPaneModel;
import inetsoft.web.composer.vs.richtitle.RichTitleDraft;
import inetsoft.web.composer.vs.richtitle.RichTitleDrafts;
import inetsoft.web.composer.vs.richtitle.RichTitleLegendSymbolEdits;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class, LibManagerTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class ChartPropertyDialogRichTitleTest {
   private ChartVSAssemblyInfo chart(boolean marked) {
      ChartVSAssemblyInfo info = new ChartVSAssemblyInfo();

      if(marked) {
         info.setVizMark(VizMark.MODERN_LIGHT);
      }

      info.initDefaultFormat();
      return info;
   }

   private String flat(ChartVSAssemblyInfo info) {
      return info.getTitle();
   }

   @Test
   void aMarkedRichChartSendsItsDraftAndFlatText() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      info.setRichTitle(RichTitleFixtures.pattern("B"));
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setTitle(info.getTitleValue());

      ChartPropertyDialogService.fillRichTitle(info, m);

      assertEquals(Boolean.TRUE, m.getRichTitleMarked());
      assertNotNull(m.getRichTitle());
      assertEquals(flat(info), m.getFlatTitle());
      assertEquals("Chart", m.getTitle());
   }

   @Test
   void theScriptFlagIsSetOnlyOnAMarkedChart() throws Exception {
      ChartVSAssemblyInfo plain = chart(false);
      plain.setScript("title = 'x'");
      plain.setScriptEnabled(true);
      TitlePropPaneModel p = new TitlePropPaneModel();
      ChartPropertyDialogService.fillRichTitle(plain, p);
      assertNull(p.getScriptSetsTitle());
      assertFalse(new ObjectMapper().valueToTree(p).has("scriptSetsTitle"));

      ChartVSAssemblyInfo marked = chart(true);
      marked.setScript("title = 'x'");
      marked.setScriptEnabled(true);
      TitlePropPaneModel m = new TitlePropPaneModel();
      ChartPropertyDialogService.fillRichTitle(marked, m);
      assertEquals(Boolean.TRUE, m.getScriptSetsTitle());

      ChartVSAssemblyInfo quiet = chart(true);
      TitlePropPaneModel q = new TitlePropPaneModel();
      ChartPropertyDialogService.fillRichTitle(quiet, q);
      assertNull(q.getScriptSetsTitle());
   }

   @Test
   void anUnmarkedRichChartSendsOnlyItsFlatTextAsTheTitle() throws Exception {
      ChartVSAssemblyInfo info = chart(false);
      info.setRichTitle(RichTitleFixtures.pattern("B"));
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setTitle(info.getTitleValue());

      ChartPropertyDialogService.fillRichTitle(info, m);

      assertEquals(Boolean.FALSE, m.getRichTitleMarked());
      assertNull(m.getRichTitle());
      assertEquals(flat(info), m.getFlatTitle());
      assertEquals(flat(info), m.getTitle());
   }

   @Test
   void aPlainChartSendsNoRichFields() throws Exception {
      ChartVSAssemblyInfo info = chart(false);
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setTitle(info.getTitleValue());

      ChartPropertyDialogService.fillRichTitle(info, m);

      assertNull(m.getRichTitle());
      assertNull(m.getFlatTitle());
      JsonNode json = new ObjectMapper().valueToTree(m);
      assertFalse(json.has("richTitle"));
      assertFalse(json.has("flatTitle"));
   }

   @Test
   void theDraftIsStoredAndTheOldPlainTitleIgnored() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      RichTitle rt = RichTitleFixtures.pattern("B");
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(rt);
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setTitle("stale");
      m.setRichTitle(draft);
      String before = info.getTitleValue();

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertEquals(before, info.getTitleValue());
      assertEquals(RichTitleDrafts.toRichTitle(draft), info.getRichTitle());
   }

   @Test
   void theWritesOfOtherScriptsStayAndTheChartsOwnGo() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      RichTitle rt = RichTitleFixtures.pattern("B");
      info.setRichTitle(rt);
      String first = rt.getRuns().get(0).getId();
      String second = rt.getRuns().get(1).getId();
      TitleScript script = TitleScript.begin(
         new TitleWriter(TitleWriter.Kind.ASSEMBLY, "Text1"), null);
      rt.overrideRun(first, TitleProperty.COLOR, RunColor.tone(Tone.BAD));
      rt.overrideRun(first, TitleProperty.VALUE, "of the old text");
      rt.overrideRun(second, TitleProperty.VALUE, "Scripted");
      script.end(() -> List.of(rt));
      rt.beginScript();
      rt.overrideRun(first, TitleProperty.FONT, new java.awt.Font("Dialog", 0, 40));
      rt.endScript();
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(rt);
      draft.getCells().get(0).getRuns().get(0).setValue("Edited");
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setRichTitle(draft);

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertNotSame(rt, info.getRichTitle(), "premise");
      RichTitle shown = info.getRuntimeRichTitle();
      assertEquals(RunColor.tone(Tone.BAD), shown.getRun(first).getForeground());
      assertEquals("Edited", shown.getRun(first).getDriverValue());
      assertEquals("Scripted", shown.getRun(second).getDriverValue());
      assertFalse(shown.getRun(first).isScripted(TitleProperty.FONT), "it runs again itself");
      assertNull(info.getRichTitle().getRun(first).getForeground(), "the design is as sent");
   }

   @Test
   void plainHandedBackIsStoredAndTheRichTitleRemoved() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      info.setRichTitle(RichTitleFixtures.pattern("B"));
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setTitle("Plain now");

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertEquals("Plain now", info.getTitleValue());
      assertNull(info.getRichTitle());
   }

   @Test
   void anUnchangedFieldOnAnUnmarkedChartWritesNothing() throws Exception {
      ChartVSAssemblyInfo info = chart(false);
      info.setRichTitle(RichTitleFixtures.pattern("B"));
      TitlePropPaneModel m = new TitlePropPaneModel();
      ChartPropertyDialogService.fillRichTitle(info, m);
      RichTitle before = info.getRichTitle();

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertNotNull(info.getRichTitle());
      assertEquals(before, info.getRichTitle());
      assertEquals("Chart", info.getTitleValue());
   }

   @Test
   void aChangedFieldOnAnUnmarkedChartReplacesTheRichTitle() throws Exception {
      ChartVSAssemblyInfo info = chart(false);
      info.setRichTitle(RichTitleFixtures.pattern("B"));
      TitlePropPaneModel m = new TitlePropPaneModel();
      ChartPropertyDialogService.fillRichTitle(info, m);
      m.setTitle("Typed over");

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertNull(info.getRichTitle());
      assertEquals("Typed over", info.getTitleValue());
   }

   @Test
   void rulesSurviveThePropertyDialog() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      info.setRichTitle(ruledPattern());
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setTitle(info.getTitleValue());

      ChartPropertyDialogService.fillRichTitle(info, m);
      ChartPropertyDialogService.applyRichTitle(info, m);

      RichTitle expected = ruledPattern();
      assertEquals(expected, info.getRichTitle());
      BadgeRun badge = (BadgeRun) info.getRichTitle().getRuns().get(3);
      assertEquals(RichTitleRuleFixtures.pair(Polarity.HIGHER_BETTER), badge.getHighlightGroup());
      assertEquals(Polarity.HIGHER_BETTER, badge.getPolarity());
      assertTrue(badge.isShowStateWord());
   }

   // pattern A of gallery-s3.xml, its delta badge holding the seeded pair
   private static RichTitle ruledPattern() throws Exception {
      RichTitle rt = RichTitleFixtures.pattern("gallery-s3.xml", "A");
      BadgeRun badge = (BadgeRun) rt.getRuns().get(3);
      badge.setHighlightGroup(RichTitleRuleFixtures.pair(Polarity.HIGHER_BETTER));
      badge.setPolarity(Polarity.HIGHER_BETTER);
      badge.setShowStateWord(true);
      return rt;
   }

   @Test
   void theHandedBackFlagHidesTheLegendOnOk() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      info.setRTChartDescriptor((ChartDescriptor) info.getChartDescriptor().clone());
      info.getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor().setVisible(true);
      info.getRTChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor()
         .setVisible(true);
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setRichTitle(RichTitleDrafts.fromRichTitle(RichTitleFixtures.pattern("C")));
      m.setHideColorLegend(Boolean.TRUE);

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertFalse(info.getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor()
                     .isVisible());
      assertFalse(info.getRTChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor()
                     .isVisible());
   }

   @Test
   void noFlagLeavesTheLegendOnOk() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      info.getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor().setVisible(true);
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setRichTitle(RichTitleDrafts.fromRichTitle(RichTitleFixtures.pattern("C")));

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertTrue(info.getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor()
                    .isVisible());
   }

   @Test
   void storingADraftPrunesTheGoneKeys() throws Exception {
      ChartVSAssemblyInfo info = chartInSheet();
      ViewsheetInfo vinfo = info.getViewsheet().getViewsheetInfo();
      vinfo.setLocalID("Chart1^_^Run.a", "ta");
      vinfo.setLocalID("Chart1^_^Run.b", "tb");
      vinfo.setLocalID("Chart1^_^Title", "tt");
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setRichTitle(RichTitleDrafts.fromRichTitle(literal("a")));

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertEquals("ta", vinfo.getLocalID("Chart1^_^Run.a"));
      assertNull(vinfo.getLocalID("Chart1^_^Run.b"));
      assertEquals("tt", vinfo.getLocalID("Chart1^_^Title"));
   }

   @Test
   void removingTheRichTitlePrunesRunKeys() throws Exception {
      ChartVSAssemblyInfo info = chartInSheet();
      info.setRichTitle(literal("a", "b"));
      ViewsheetInfo vinfo = info.getViewsheet().getViewsheetInfo();
      vinfo.setLocalID("Chart1^_^Run.a", "ta");
      vinfo.setLocalID("Chart1^_^Run.b", "tb");
      vinfo.setLocalID("Chart1^_^Title", "tt");
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setTitle("Plain now");

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertNull(info.getRichTitle());
      assertNull(vinfo.getLocalID("Chart1^_^Run.a"));
      assertNull(vinfo.getLocalID("Chart1^_^Run.b"));
      assertEquals("tt", vinfo.getLocalID("Chart1^_^Title"));
   }

   private ChartVSAssemblyInfo chartInSheet() {
      ChartVSAssemblyInfo info = chart(true);
      info.setName("Chart1");
      info.setViewsheet(new Viewsheet());
      return info;
   }

   private static RichTitle literal(String... ids) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);

      for(String id : ids) {
         cell.getRuns().add(new TextRun(id, "Text " + id));
      }

      title.getCells().add(cell);
      return title;
   }

   @Test
   void pendingLegendEditsAreWrittenOnOk() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setRichTitle(keyDraft());
      m.setLegendSymbols(symbolSize(20));

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertEquals(20, info.getChartDescriptor().getLegendsDescriptor()
                      .getColorLegendDescriptor().getSymbolSize());
   }

   @Test
   void noPendingEditsLeaveTheLegendOnOk() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      int size = info.getChartDescriptor().getLegendsDescriptor().getColorLegendDescriptor()
         .getSymbolSize();
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setRichTitle(keyDraft());

      ChartPropertyDialogService.applyRichTitle(info, m);

      assertEquals(size, info.getChartDescriptor().getLegendsDescriptor()
                      .getColorLegendDescriptor().getSymbolSize());
   }

   @Test
   void aPlainChartSendsNoLegendSymbols() throws Exception {
      ChartVSAssemblyInfo info = chart(false);
      TitlePropPaneModel m = new TitlePropPaneModel();

      ChartPropertyDialogService.fillRichTitle(info, m);

      assertNull(m.getLegendSymbols());
      assertFalse(new ObjectMapper().valueToTree(m).has("legendSymbols"));
   }

   private static RichTitleLegendSymbolEdits symbolSize(int size) {
      RichTitleLegendSymbolEdits edits = new RichTitleLegendSymbolEdits();
      edits.setLegends(java.util.List.of());
      edits.setSymbolSize(size);
      return edits;
   }

   private static RichTitleDraft keyDraft() {
      RichTitle title = literal("a");
      title.getCells().get(0).getRuns().add(new KeyRun("k"));
      return RichTitleDrafts.fromRichTitle(title);
   }

   @Test
   void applyingTwiceChangesNothing() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      TitlePropPaneModel m = new TitlePropPaneModel();
      m.setRichTitle(RichTitleDrafts.fromRichTitle(RichTitleFixtures.pattern("C")));

      ChartPropertyDialogService.applyRichTitle(info, m);
      RichTitle first = info.getRichTitle();
      ChartPropertyDialogService.applyRichTitle(info, m);

      assertEquals(first, info.getRichTitle());
      assertEquals(first.getRuns().stream().map(r -> r.getId()).toList(),
                   info.getRichTitle().getRuns().stream().map(r -> r.getId()).toList());
   }

   @Test
   void theRunNamesOfTheScriptAreSentAndAccepted() throws Exception {
      ObjectMapper mapper = new ObjectMapper();
      ChartVSAssemblyInfo info = chart(true);
      info.setRichTitle(RichTitleFixtures.pattern("B"));
      info.setScript("titleRun('delta').value = titleRun(\"goal\").value");
      info.setScriptEnabled(true);
      TitlePropPaneModel m = new TitlePropPaneModel();
      ChartPropertyDialogService.fillRichTitle(info, m);

      JsonNode json = mapper.valueToTree(m);
      assertEquals("[\"delta\",\"goal\"]", json.path("scriptRunNames").toString());
      TitlePropPaneModel posted = mapper.treeToValue(json, TitlePropPaneModel.class);
      ChartPropertyDialogService.applyRichTitle(info, posted);
      assertEquals(RichTitleFixtures.pattern("B"), info.getRichTitle());

      TitlePropPaneModel none = mapper.readValue(
         "{\"scriptRunNames\":null}", TitlePropPaneModel.class);
      assertFalse(mapper.valueToTree(none).has("scriptRunNames"));
   }

   @Test
   void aChartWhoseScriptNamesNoRunSendsNoList() {
      for(boolean marked : new boolean[] { true, false }) {
         ChartVSAssemblyInfo info = chart(marked);
         // an unmarked chart has no rich title dialog
         info.setScript(marked ? "title = 'x'" : "titleRun('delta').value = 1");
         info.setScriptEnabled(true);
         TitlePropPaneModel m = new TitlePropPaneModel();
         ChartPropertyDialogService.fillRichTitle(info, m);
         assertFalse(new ObjectMapper().valueToTree(m).has("scriptRunNames"));
      }
   }

   @Test
   void theApplyNeverStoresABlankOrDuplicateName() throws Exception {
      ChartVSAssemblyInfo info = chart(true);
      info.setRichTitle(RichTitleFixtures.pattern("B"));
      TitlePropPaneModel m = new TitlePropPaneModel();
      ChartPropertyDialogService.fillRichTitle(info, m);
      int runs = info.getRichTitle().getRuns().size();
      m.getRichTitle().getCells().forEach(
         cell -> cell.getRuns().forEach(run -> run.setName("same")));
      m.getRichTitle().getCells().get(0).getRuns().get(0).setName("  ");

      ChartPropertyDialogService.applyRichTitle(info, m);

      List<String> names = info.getRichTitle().getRuns().stream()
         .map(TitleRun::getName).filter(Objects::nonNull).toList();
      assertEquals(List.of("same"), names);
      assertEquals(runs, info.getRichTitle().runNames().size());
   }
}
