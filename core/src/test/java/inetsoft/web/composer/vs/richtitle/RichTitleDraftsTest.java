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
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.adhoc.model.FontInfo;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = { BaseTestConfiguration.class },
                      initializers = ConfigurationContextInitializer.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SreeHome
@Tag("core")
class RichTitleDraftsTest {
   @Test
   void everyGalleryPatternRoundTripsThroughTheDraft() throws Exception {
      ObjectMapper mapper = new ObjectMapper();

      for(String name : new String[] { "A", "B", "C", "D" }) {
         RichTitle pattern = RichTitleFixtures.pattern(name);
         String json = mapper.writeValueAsString(RichTitleDrafts.fromRichTitle(pattern));
         RichTitle back = RichTitleDrafts.toRichTitle(mapper.readValue(json, RichTitleDraft.class));

         assertEquals(pattern, back, "pattern " + name);
      }
   }

   @Test
   void theDraftKeepsTheIdsItReceives() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      RichTitleDraft.Run second = run("r7", "b");
      draft.getCells().get(0).getRuns().add(second);

      List<TitleRun> runs = RichTitleDrafts.toRichTitle(draft).getRuns();
      assertEquals("title", runs.get(0).getId());
      assertEquals("r7", runs.get(1).getId());
   }

   @Test
   void aDuplicateOrMissingIdIsRepairedAndTheMarkRaised() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("a");
      List<RichTitleDraft.Run> runs = draft.getCells().get(0).getRuns();
      runs.get(0).setId("r2");
      runs.add(run("r2", "b"));
      runs.add(run(null, "c"));

      RichTitle title = RichTitleDrafts.toRichTitle(draft);
      List<TitleRun> out = title.getRuns();

      assertEquals("r2", out.get(0).getId());
      assertEquals("r3", out.get(1).getId());
      assertEquals("r4", out.get(2).getId());
      assertEquals(4, title.getRunIdMark());
   }

   @Test
   void aPlainTitleBecomesOneTextRunCalledTitle() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("=sum(x)");

      assertEquals(1, draft.getColumns().size());
      assertEquals("FILL", draft.getColumns().get(0).getWidth());
      assertEquals("START", draft.getColumns().get(0).getAlign());
      assertEquals(1, draft.getRows().size());
      assertEquals(0, draft.getRows().get(0).getHeight());
      assertEquals("BASELINE", draft.getRows().get(0).getVAlign());
      assertEquals(1, draft.getCells().size());
      assertEquals(0, draft.getCells().get(0).getRow());
      assertEquals(0, draft.getCells().get(0).getCol());
      assertEquals(1, draft.getCells().get(0).getRuns().size());
      assertEquals("title", draft.getCells().get(0).getRuns().get(0).getId());
      assertEquals("=sum(x)", draft.getCells().get(0).getRuns().get(0).getValue());
      assertEquals(0, draft.getRunIdMark());
      assertEquals("", RichTitleDrafts.fromPlain(null).getCells().get(0).getRuns().get(0)
                      .getValue());
   }

   @Test
   void aDatePresetSurvivesTheDraft() {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      TextRun run = new TextRun("r1", "=d");
      run.setFormat(new XFormatInfo(XConstants.DATE_FORMAT, "MEDIUM"));
      cell.getRuns().add(run);
      title.getCells().add(cell);

      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(title);
      assertEquals("MEDIUM", draft.getCells().get(0).getRuns().get(0).getFormat().getDateSpec());

      RichTitle back = RichTitleDrafts.toRichTitle(draft);
      assertEquals(new XFormatInfo(XConstants.DATE_FORMAT, "MEDIUM"),
                   ((TextRun) back.getRuns().get(0)).getFormat());
   }

   @Test
   void aMalformedDraftConvertsWithoutError() {
      RichTitleDraft draft = new RichTitleDraft();
      draft.setColumns(null);
      draft.setRows(null);
      RichTitleDraft.Cell cell = new RichTitleDraft.Cell();
      cell.setRowSpan(-2);
      RichTitleDraft.Run symbol = run("r1", "x");
      symbol.setType("symbol");
      cell.setRuns(new ArrayList<>(List.of(symbol, run("r2", "y"))));
      RichTitleDraft.Cell far = new RichTitleDraft.Cell();
      far.setRow(9);
      far.setRuns(null);
      draft.setCells(new ArrayList<>(List.of(cell, far)));

      RichTitle title = RichTitleDrafts.toRichTitle(draft);

      assertEquals(1, title.getRuns().size());
      assertEquals("r2", title.getRuns().get(0).getId());
      assertEquals(1, title.getCells().get(0).getRowSpan());
   }

   @Test
   void nullElementsAndABadFontAreIgnored() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      draft.getColumns().add(null);
      draft.getRows().add(null);
      draft.getCells().add(null);
      FontInfo font = new FontInfo();
      font.setFontFamily("Roboto");
      font.setFontSize("big");
      RichTitleDraft.Run bad = run("r5", "y");
      bad.setFont(font);
      List<RichTitleDraft.Run> runs = draft.getCells().get(0).getRuns();
      runs.add(null);
      runs.add(bad);

      RichTitle title = RichTitleDrafts.toRichTitle(draft);

      assertEquals(1, title.getColumns().size());
      assertEquals(1, title.getRows().size());
      assertEquals(1, title.getCells().size());
      assertEquals(2, title.getRuns().size());
      assertEquals("r5", title.getRuns().get(1).getId());
      assertNull(((TextRun) title.getRuns().get(1)).getFont());
   }

   @Test
   void theJsonUsesTheAgreedNames() throws Exception {
      String json = new ObjectMapper().writeValueAsString(RichTitleDrafts.fromPlain("x"));

      assertTrue(json.contains("\"vAlign\":\"BASELINE\""), json);
      assertTrue(json.contains("\"runIdMark\":0"), json);
      assertTrue(json.contains("\"hideWhenNarrow\":false"), json);
      assertTrue(json.contains("\"breakBefore\":false"), json);
   }

   private static RichTitleDraft.Run run(String id, String value) {
      RichTitleDraft.Run run = new RichTitleDraft.Run();
      run.setType("text");
      run.setId(id);
      run.setValue(value);
      return run;
   }
}
