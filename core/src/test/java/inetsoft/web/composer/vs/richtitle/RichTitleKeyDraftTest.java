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
package inetsoft.web.composer.vs.richtitle;

import com.fasterxml.jackson.databind.ObjectMapper;
import inetsoft.report.StyleFont;
import inetsoft.report.composition.graph.ChartSeriesTable;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.viewsheet.graph.ChartDescriptor;
import inetsoft.uql.viewsheet.graph.LegendDescriptor;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The key run in the rich title dialog's draft and its Hide legend offer.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleKeyDraftTest {
   @Test
   void keyRoundTripsThroughTheDraft() throws Exception {
      KeyRun key = new KeyRun("r1");
      key.setFont(StyleFont.decode("Roboto-BOLD-13"));
      key.setForeground(RunColor.tone(Tone.GOOD));
      key.setBreakBefore(true);
      RichTitle title = titleWith(key);

      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(title);
      RichTitleDraft.Run run = draft.getCells().get(1).getRuns().get(0);

      assertEquals("key", run.getType());
      assertEquals("r1", run.getId());
      assertEquals("Roboto-BOLD-13", StyleFont.toString(run.getFont().toFont()));
      assertEquals("tone:good", run.getForeground());
      assertTrue(run.isBreakBefore());
      assertEquals("", run.getValue());
      assertNull(run.getDriver());
      assertNull(run.getHighlights());
      assertFalse(run.isHideWhenEmpty());

      ObjectMapper mapper = new ObjectMapper();
      String json = mapper.writeValueAsString(draft);
      RichTitle back = RichTitleDrafts.toRichTitle(mapper.readValue(json, RichTitleDraft.class));

      assertEquals(title, back);
      TitleRun backKey = back.getCells().get(1).getRuns().get(0);
      assertInstanceOf(KeyRun.class, backKey);
      assertEquals("r1", backKey.getId());
      assertEquals("Roboto-BOLD-13", StyleFont.toString(backKey.getFont()));
      assertEquals(RunColor.tone(Tone.GOOD), backKey.getForeground());
      assertTrue(backKey.isBreakBefore());
      assertTrue(back.hasKey());
   }

   @Test
   void aKeyTakesNoTextFieldsFromTheDraft() {
      RichTitleDraft.Run run = new RichTitleDraft.Run();
      run.setType("key");
      run.setId("r1");
      run.setValue("=Sales");
      run.setDriver("=Text1.value");
      run.setHideWhenEmpty(true);
      run.setSpaceBefore(true);
      run.setValueRun(true);

      KeyRun key = assertInstanceOf(KeyRun.class, onlyRun(RichTitleDrafts.toRichTitle(draftOf(run))));

      assertNull(key.getDriver());
      assertFalse(key.isHideWhenEmpty());
      assertNull(key.getHighlightGroup());
      assertEquals(new KeyRun("r1"), key);
   }

   @Test
   void seriesForegroundIsDropped() {
      RichTitleDraft.Run run = new RichTitleDraft.Run();
      run.setType("key");
      run.setId("r1");
      run.setForeground("series:" + SeriesKey.value("Sum(Sales)", "Region", "East").toAttribute());

      RichTitle title = RichTitleDrafts.toRichTitle(draftOf(run));

      assertNull(onlyRun(title).getForeground());
      assertFalse(title.hasSeries());
      assertTrue(title.hasKey());

      KeyRun loaded = new KeyRun("r1");
      loaded.setForeground(RunColor.series(SeriesKey.value("Sum(Sales)", "Region", "East")));

      assertNull(RichTitleDrafts.fromRichTitle(titleWith(loaded)).getCells().get(1).getRuns()
                    .get(0).getForeground(), "a loaded series colour opens as Inherit");

      run.setForeground("#123456");

      assertEquals("#123456", onlyRun(RichTitleDrafts.toRichTitle(draftOf(run)))
         .getForeground().toAttribute(), "a fixed colour stays");
   }

   @Test
   void keyGivingWayMakesNoOffer() {
      ChartVSAssemblyInfo chart = new ChartVSAssemblyInfo();
      chart.setVSChartInfo(new VSChartInfo());
      colorLegends(chart).forEach(l -> l.setVisible(true));
      RichTitle key = titleWith(new KeyRun("r1"));

      assertFalse(RichTitleDialogService.isLegendOffer(chart, key, null, List.of(),
                                                       keyEntries("East", "West"), false, List.of()));
   }

   @Test
   void wholeKeyOffers() {
      ChartVSAssemblyInfo chart = new ChartVSAssemblyInfo();
      chart.setVSChartInfo(new VSChartInfo());
      colorLegends(chart).forEach(l -> l.setVisible(true));
      RichTitle key = titleWith(new KeyRun("r1"));

      assertTrue(RichTitleDialogService.isLegendOffer(chart, key, null, List.of(),
                                                      keyEntries("East", "West"), true, List.of()));
   }

   @Test
   void textRunsStillOfferBesideAKeyThatGivesWay() {
      ChartVSAssemblyInfo chart = new ChartVSAssemblyInfo();
      chart.setVSChartInfo(new VSChartInfo());
      colorLegends(chart).forEach(l -> l.setVisible(true));
      RichTitle title = titleWith(new KeyRun("r1"));
      TextRun east = new TextRun("r2", "East");
      east.setForeground(RunColor.series(SeriesKey.value("Sum(Sales)", "Region", "East")));
      title.getCells().get(1).getRuns().add(east);
      var entry = new ChartSeriesTable.Entry(
         SeriesKey.value("Sum(Sales)", "Region", "East"), "East", null, false);

      assertTrue(RichTitleDialogService.isLegendOffer(chart, title, null, List.of(entry),
                                                      keyEntries("East", "West"), false, List.of()));
   }

   @Test
   void legendOfferWithKey() {
      ChartVSAssemblyInfo chart = new ChartVSAssemblyInfo();
      chart.setVSChartInfo(new VSChartInfo());
      List<LegendDescriptor> legends = colorLegends(chart);
      legends.forEach(l -> l.setVisible(true));
      RichTitle key = titleWith(new KeyRun("r1"));
      RichTitle plain = titleWith(new TextRun("r1", "East"));
      KeyEntries entries = keyEntries("East", "West");

      assertTrue(RichTitleDialogService.isLegendOffer(chart, key, null, List.of(), entries, true,
                                                      List.of()),
                 "the key shows the colour legend's entries");
      assertFalse(RichTitleDialogService.isLegendOffer(chart, plain, null, List.of(), entries, true,
                                                       List.of()),
                  "premise: nothing else names a series");

      legends.forEach(l -> l.setVisible(false));

      assertFalse(RichTitleDialogService.isLegendOffer(chart, key, null, List.of(), entries, true,
                                                      List.of()),
                  "the colour legend is hidden");
   }

   @Test
   void aKeyWithNoEntriesGetsNoLegendOffer() {
      ChartVSAssemblyInfo chart = new ChartVSAssemblyInfo();
      chart.setVSChartInfo(new VSChartInfo());
      colorLegends(chart).forEach(l -> l.setVisible(true));
      RichTitle key = titleWith(new KeyRun("r1"));

      assertTrue(RichTitleDialogService.isLegendOffer(chart, key, null, List.of(),
                                                      keyEntries("East"), true, List.of()),
                 "premise: offered with an entry");
      assertFalse(RichTitleDialogService.isLegendOffer(chart, key, null, List.of(),
                                                       keyEntries(), true, List.of()),
                  "a chart with no colour field has no entries");
      assertFalse(RichTitleDialogService.isLegendOffer(chart, key, null, List.of(),
                                                       KeyEntries.NONE, true, List.of()),
                  "no entries read");
   }

   @Test
   void keyEmptyIsWrittenOnlyWhenTrue() throws Exception {
      ObjectMapper mapper = new ObjectMapper();
      RichTitlePreviewModel model = new RichTitlePreviewModel();

      assertFalse(mapper.readTree(mapper.writeValueAsString(model)).has("keyEmpty"));

      model.setKeyEmpty(true);

      assertTrue(mapper.readTree(mapper.writeValueAsString(model)).get("keyEmpty").asBoolean());
   }

   // a title line over a row holding the run
   private static RichTitle titleWith(TitleRun run) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell top = new TitleCell(0, 0);
      top.getRuns().add(new TextRun("title", "Sales"));
      TitleCell bottom = new TitleCell(1, 0);
      bottom.getRuns().add(run);
      title.getCells().add(top);
      title.getCells().add(bottom);
      title.setRunIdMark(1);
      return title;
   }

   // key entries with the labels and no swatches
   private static KeyEntries keyEntries(String... labels) {
      List<KeyEntry> entries = new ArrayList<>();

      for(String label : labels) {
         entries.add(new KeyEntry(label, null));
      }

      return new KeyEntries() {
         @Override
         public List<KeyEntry> entries() {
            return entries;
         }

         @Override
         public int total() {
            return entries.size();
         }

         @Override
         public int entryGap() {
            return 0;
         }
      };
   }

   private static RichTitleDraft draftOf(RichTitleDraft.Run run) {
      RichTitleDraft draft = new RichTitleDraft();
      draft.getColumns().add(new RichTitleDraft.Column());
      draft.getRows().add(new RichTitleDraft.Row());
      RichTitleDraft.Cell cell = new RichTitleDraft.Cell();
      cell.getRuns().add(run);
      draft.getCells().add(cell);
      return draft;
   }

   private static TitleRun onlyRun(RichTitle title) {
      List<TitleRun> runs = title.getRuns();
      assertEquals(1, runs.size());
      return runs.get(0);
   }

   private static List<LegendDescriptor> colorLegends(ChartVSAssemblyInfo chart) {
      List<LegendDescriptor> legends = new ArrayList<>();

      for(ChartDescriptor desc : new ChartDescriptor[] { chart.getChartDescriptor(),
                                                         chart.getRTChartDescriptor() })
      {
         if(desc != null && desc.getLegendsDescriptor() != null) {
            legends.add(desc.getLegendsDescriptor().getColorLegendDescriptor());
         }
      }

      assertFalse(legends.isEmpty(), "premise: the chart has a colour legend");
      return legends;
   }
}
