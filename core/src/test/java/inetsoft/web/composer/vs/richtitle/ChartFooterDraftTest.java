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
import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The draft of a chart's footer: what it keeps, and what a footer can't have.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class ChartFooterDraftTest {
   @Test
   void aStoredFooterSurvivesAnUntouchedOk() throws Exception {
      RichTitle odd = FooterFixtures.updated();
      ((TextRun) odd.getRun("r2")).setSource("nextRefresh");

      for(RichTitle footer : List.of(FooterFixtures.texts("Source: Billing"),
                                     FooterFixtures.updated(), FooterFixtures.twoRows(), odd))
      {
         RichTitle back = RichTitleDrafts.toFooter(posted(RichTitleDrafts.fromFooter(footer)));

         assertEquals(footer, back);
         assertEquals(FooterFixtures.write(footer), FooterFixtures.write(back));
      }
   }

   @Test
   void aRunKeepsItsSource() throws Exception {
      RichTitleDraft draft = RichTitleDrafts.fromFooter(FooterFixtures.updated());

      assertEquals("lastUpdated", posted(draft).getCells().get(1).getRuns().get(1).getSource());
      assertTrue(TitleFooter.isTimed(RichTitleDrafts.toFooter(posted(draft))));
   }

   // a title has no time to show
   @Test
   void aTitleTakesNoSource() throws Exception {
      for(String source : new String[] { "lastUpdated", "nextRefresh" }) {
         RichTitle footer = FooterFixtures.updated();
         ((TextRun) footer.getRun("r2")).setSource(source);
         RichTitleDraft draft = posted(RichTitleDrafts.fromFooter(footer));
         RichTitle title = RichTitleDrafts.toRichTitle(draft);

         assertEquals(3, title.getRuns().size(), "the runs stay");
         title.getRuns().forEach(run -> assertNull(((TextRun) run).getSource()));
         ((TextRun) footer.getRun("r2")).setSource(null);
         assertEquals(footer, title, "nothing else is lost");
         assertEquals(source, ((TextRun) RichTitleDrafts.toFooter(draft).getRun("r2")).getSource());
      }
   }

   @Test
   void onlyARunWithASourceSendsOne() throws Exception {
      String json = MAPPER.writeValueAsString(
         RichTitleDrafts.fromRichTitle(RichTitleFixtures.pattern("A")));

      assertFalse(json.contains("source"), json);
   }

   @Test
   void aNewFooterIsOneRowWithAnEmptyRun() {
      RichTitleDraft draft = RichTitleDrafts.fromFooter(null);

      assertEquals(1, draft.getRows().size());
      assertEquals(List.of("FILL START", "AUTO END"), draft.getColumns().stream()
         .map(c -> c.getWidth() + " " + c.getAlign()).toList());
      assertEquals(1, draft.getCells().size());
      assertEquals(0, draft.getCells().get(0).getCol());
      RichTitleDraft.Run run = draft.getCells().get(0).getRuns().get(0);
      assertEquals("r1", run.getId());
      assertEquals("", run.getValue());
      assertEquals(1, draft.getRunIdMark(), "the next run gets an id of its own");
   }

   @Test
   void aFooterThatShowsNothingIsNone() {
      assertNull(RichTitleDrafts.toFooter(null));
      assertNull(RichTitleDrafts.toFooter(RichTitleDrafts.fromFooter(null)));
      assertNull(RichTitleDrafts.toFooter(
         RichTitleDrafts.fromFooter(FooterFixtures.texts("", "  "))));
      assertNull(RichTitleDrafts.toFooter(RichTitleDrafts.fromFooter(FooterFixtures.empty(2))));

      assertNotNull(RichTitleDrafts.toFooter(
         RichTitleDrafts.fromFooter(FooterFixtures.texts("", "x"))));

      RichTitle dot = FooterFixtures.empty(1);
      FooterFixtures.add(dot, 0, 0, new SymbolRun("r1", SymbolShape.DOT));
      assertNotNull(RichTitleDrafts.toFooter(RichTitleDrafts.fromFooter(dot)));

      RichTitle time = FooterFixtures.empty(1);
      FooterFixtures.add(time, 0, 1, FooterFixtures.time("r1"));
      assertNotNull(RichTitleDrafts.toFooter(RichTitleDrafts.fromFooter(time)));
   }

   @Test
   void whatAFooterCantHaveIsCut() {
      RichTitle wild = new RichTitle();
      wild.setInfoFootnote(true);

      for(int i = 0; i < 4; i++) {
         wild.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.CENTER));
         wild.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      }

      TitleCell cell = new TitleCell(0, 0);
      cell.setRowSpan(4);
      cell.setColSpan(4);
      cell.setAlign(TitleColumn.Align.CENTER);
      cell.setHideWhenNarrow(true);
      cell.setBox(new CellBox());
      TextRun text = new TextRun("title", "Source");
      text.setName("source");
      text.setBreakBefore(true);
      text.setForeground(RunColor.series(SeriesKey.value("Region", "East")));
      Stream.of(text, new SymbolRun("r1", SymbolShape.UP), new SymbolRun("r2", SymbolShape.INFO),
                new BadgeRun("r3", "72"), new KeyRun("r4"), new ProgressRun("r5", "1", "2"))
         .forEach(cell.getRuns()::add);
      wild.getCells().add(cell);
      TitleCell second = new TitleCell(1, 1);
      second.getRuns().add(new TextRun("r7", "end"));
      wild.getCells().add(second);
      TitleCell third = new TitleCell(2, 0);
      third.getRuns().add(new TextRun("r8", "third row"));
      wild.getCells().add(third);
      TitleCell wide = new TitleCell(1, 2);
      wide.getRuns().add(new TextRun("r9", "third column"));
      wild.getCells().add(wide);

      RichTitle footer = RichTitleDrafts.toFooter(RichTitleDrafts.fromRichTitle(wild));

      assertEquals(2, footer.getRows().size());
      assertEquals(FooterFixtures.empty(1).getColumns(), footer.getColumns());
      assertEquals(2, footer.getCells().size());
      TitleCell kept = footer.getCell(0, 0);
      assertEquals(2, kept.getRowSpan());
      assertEquals(2, kept.getColSpan());
      assertNull(kept.getAlign());
      assertNull(kept.getBox());
      assertFalse(kept.isHideWhenNarrow());
      assertFalse(footer.isInfoFootnote());
      assertEquals(2, kept.getRuns().size(), "the text and the arrow");
      TitleRun run = kept.getRuns().get(0);
      assertEquals("r10", run.getId(), "a footer has no title run");
      assertNull(run.getName());
      assertNull(run.getForeground());
      assertFalse(run.isBreakBefore());
      assertEquals("r1", kept.getRuns().get(1).getId());
      assertEquals("end", ((TextRun) footer.getRun("r7")).getValue().getDValue());

      // the dialog opens on the same
      assertEquals(footer, RichTitleDrafts.toFooter(RichTitleDrafts.fromFooter(wild)));
      assertEquals(4, wild.getRows().size(), "the stored footer isn't changed");
   }

   // as the browser sends it back
   private static RichTitleDraft posted(RichTitleDraft draft) throws Exception {
      return MAPPER.readValue(MAPPER.writeValueAsString(draft), RichTitleDraft.class);
   }

   private static final ObjectMapper MAPPER = new ObjectMapper();
}
