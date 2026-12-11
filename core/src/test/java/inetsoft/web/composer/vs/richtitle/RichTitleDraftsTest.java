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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.adhoc.model.FontInfo;
import inetsoft.web.adhoc.model.FormatInfoModel;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Insets;
import java.io.PrintWriter;
import java.io.StringWriter;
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
   void everyS3PatternRoundTripsThroughTheDraft() throws Exception {
      ObjectMapper mapper = new ObjectMapper();

      for(String name : new String[] { "A", "B", "C", "D" }) {
         RichTitle pattern = RichTitleFixtures.pattern("gallery-s3.xml", name);
         String json = mapper.writeValueAsString(RichTitleDrafts.fromRichTitle(pattern));
         RichTitle back = RichTitleDrafts.toRichTitle(mapper.readValue(json, RichTitleDraft.class));

         assertEquals(pattern, back, "pattern " + name);
      }
   }

   @Test
   void toneColoursTravelAsNames() throws Exception {
      RichTitle pattern = RichTitleFixtures.pattern("gallery-s3.xml", "A");
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(pattern);
      RichTitleDraft.Run badge = draft.getCells().get(2).getRuns().get(1);

      assertEquals("badge", badge.getType());
      assertEquals("tone:good", badge.getForeground());
      assertEquals("tone:good", badge.getBackground());
      assertEquals("AUTO", badge.getShape());
      assertEquals("0.124", badge.getDriver());
   }

   @Test
   void aSymbolDraftHasAnEmptyValue() throws Exception {
      RichTitle pattern = RichTitleFixtures.pattern("gallery-s3.xml", "B");
      RichTitleDraft.Run symbol = RichTitleDrafts.fromRichTitle(pattern)
         .getCells().get(2).getRuns().get(1);

      assertEquals("symbol", symbol.getType());
      assertEquals("", symbol.getValue());
      assertEquals("AUTO", symbol.getShape());
      assertEquals("0.031", symbol.getDriver());
   }

   @Test
   void aSlice2DraftConvertsAsBefore() throws Exception {
      ObjectMapper mapper = new ObjectMapper();
      RichTitle pattern = RichTitleFixtures.pattern("A");
      JsonNode tree = mapper.valueToTree(RichTitleDrafts.fromRichTitle(pattern));

      for(JsonNode cell : tree.get("cells")) {
         for(JsonNode run : cell.get("runs")) {
            ((ObjectNode) run).remove(List.of("shape", "driver", "background"));
         }
      }

      RichTitle back = RichTitleDrafts.toRichTitle(mapper.treeToValue(tree, RichTitleDraft.class));

      assertEquals(pattern, back);
   }

   @Test
   void anEmptyDriverIsNoDriver() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      RichTitleDraft.Run symbol = run("r2", "");
      symbol.setType("symbol");
      symbol.setDriver("");
      draft.getCells().get(0).getRuns().add(symbol);

      TitleRun out = RichTitleDrafts.toRichTitle(draft).getRuns().get(1);

      assertInstanceOf(SymbolRun.class, out);
      assertNull(out.getDriver());
      assertEquals(SymbolShape.AUTO, ((SymbolRun) out).getShape());
   }

   @Test
   void aBadgeWithAnUnknownShapeHasNoLeadingSymbol() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      RichTitleDraft.Run badge = run("r2", "ok");
      badge.setType("badge");
      badge.setShape("zigzag");
      badge.setBackground("#112233");
      draft.getCells().get(0).getRuns().add(badge);

      BadgeRun out = (BadgeRun) RichTitleDrafts.toRichTitle(draft).getRuns().get(1);

      assertNull(out.getLeading());
      assertEquals("#112233", out.getBackground().toAttribute());
   }

   @Test
   void anUnknownToneIsNoColour() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      RichTitleDraft.Run badge = run("r2", "ok");
      badge.setType("badge");
      badge.setBackground("tone:bogus");
      badge.setForeground("tone:pink");
      draft.getCells().get(0).getRuns().add(badge);

      BadgeRun out = (BadgeRun) RichTitleDrafts.toRichTitle(draft).getRuns().get(1);

      assertNull(out.getBackground());
      assertNull(out.getForeground());
   }

   @Test
   void aTextRunStoresNoDriver() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      draft.getCells().get(0).getRuns().get(0).setDriver("=a");
      RichTitle title = RichTitleDrafts.toRichTitle(draft);

      assertNull(title.getRuns().get(0).getDriver());
      assertFalse(xml(title.getRuns().get(0)).contains("<driver"));
      assertNull(RichTitleDrafts.fromRichTitle(title)
                    .getCells().get(0).getRuns().get(0).getDriver());
   }

   @Test
   void aNonAutoSymbolStoresNoDriver() {
      for(String shape : new String[] { "UP", "DOWN", "FLAT", "DOT" }) {
         RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
         RichTitleDraft.Run symbol = run("r2", "v");
         symbol.setType("symbol");
         symbol.setShape(shape);
         symbol.setDriver("=a");
         symbol.setNullText("n/a");
         symbol.setFormat(percentFormat());
         draft.getCells().get(0).getRuns().add(symbol);

         SymbolRun out = (SymbolRun) RichTitleDrafts.toRichTitle(draft).getRuns().get(1);
         String xml = xml(out);

         assertEquals(SymbolShape.of(shape, null), out.getShape(), shape);
         assertNull(out.getDriver(), shape);
         assertFalse(xml.contains("<driver"), xml);
         assertFalse(xml.contains("<value"), xml);
         assertFalse(xml.contains("nullText"), xml);
         assertFalse(xml.contains("XFormatInfo"), xml);
      }

      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      RichTitleDraft.Run auto = run("r2", "");
      auto.setType("symbol");
      auto.setShape("AUTO");
      auto.setDriver("=a");
      draft.getCells().get(0).getRuns().add(auto);

      assertEquals("=a", RichTitleDrafts.toRichTitle(draft).getRuns().get(1)
                     .getDriver().getDValue());
   }

   @Test
   void aBadgeWithoutAnAutoLeadingSymbolStoresNoDriver() {
      for(String shape : new String[] { null, "UP", "DOWN", "FLAT", "DOT" }) {
         RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
         RichTitleDraft.Run badge = run("r2", "ok");
         badge.setType("badge");
         badge.setShape(shape);
         badge.setDriver("=a");
         draft.getCells().get(0).getRuns().add(badge);

         BadgeRun out = (BadgeRun) RichTitleDrafts.toRichTitle(draft).getRuns().get(1);

         assertEquals(SymbolShape.of(shape, null), out.getLeading(), shape);
         assertNull(out.getDriver(), shape);
         assertFalse(xml(out).contains("<driver"), shape);
      }

      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      RichTitleDraft.Run auto = run("r2", "ok");
      auto.setType("badge");
      auto.setShape("AUTO");
      auto.setDriver("=a");
      draft.getCells().get(0).getRuns().add(auto);

      assertEquals("=a", RichTitleDrafts.toRichTitle(draft).getRuns().get(1)
                     .getDriver().getDValue());
   }

   @Test
   void aRunConvertedToTextStoresOnlyTextFields() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      RichTitleDraft.Run text = draft.getCells().get(0).getRuns().get(0);
      text.setShape("AUTO");
      text.setDriver("x");
      text.setBackground("tone:good");
      text.setForeground("tone:muted");
      text.setNullText("n/a");
      text.setFormat(percentFormat());

      TitleRun out = RichTitleDrafts.toRichTitle(draft).getRuns().get(0);
      String xml = xml(out);

      assertEquals(TextRun.class, out.getClass());
      assertNull(out.getDriver());
      assertFalse(xml.contains("<driver"), xml);
      assertFalse(xml.contains("shape="), xml);
      assertFalse(xml.contains("leading="), xml);
      assertFalse(xml.contains(" bg="), xml);
      assertTrue(xml.startsWith("<text "), xml);
      assertTrue(xml.contains(" fg=\"tone:muted\""), xml);
      assertTrue(xml.contains(" nullText=\"n/a\""), xml);
      assertTrue(xml.contains("<XFormatInfo>"), xml);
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
      symbol.setType("sticker");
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
   void negativeSizesBecomeZero() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      draft.getRows().get(0).setHeight(-5);
      RichTitleDraft.Box box = new RichTitleDraft.Box();
      box.setRadius(-3);
      RichTitleDraft.Padding padding = new RichTitleDraft.Padding();
      padding.setTop(-1);
      padding.setLeft(-2);
      padding.setBottom(4);
      padding.setRight(-8);
      box.setPadding(padding);
      draft.getCells().get(0).setBox(box);

      RichTitle title = RichTitleDrafts.toRichTitle(draft);

      assertEquals(0, title.getRows().get(0).getHeight());
      CellBox out = title.getCells().get(0).getBox();
      assertEquals(0, out.getRadius());
      assertEquals(new Insets(0, 0, 4, 0), out.getPadding());
   }

   @Test
   void aDraftFarOverTheBoundsIsCut() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");

      for(int i = 0; i < 150; i++) {
         draft.getColumns().add(new RichTitleDraft.Column());
         draft.getRows().add(new RichTitleDraft.Row());
      }

      List<RichTitleDraft.Run> runs = draft.getCells().get(0).getRuns();

      for(int i = 0; i < 600; i++) {
         runs.add(run("r" + (i + 1), "a"));
      }

      for(int i = 0; i < 1200; i++) {
         RichTitleDraft.Cell cell = new RichTitleDraft.Cell();
         cell.setRow(1);
         cell.getRuns().add(run("s" + i, "b"));
         draft.getCells().add(cell);
      }

      RichTitle title = RichTitleDrafts.toRichTitle(draft);

      assertEquals(100, title.getColumns().size());
      assertEquals(100, title.getRows().size());
      assertEquals(1000, title.getRuns().size());
      assertTrue(title.getCells().size() <= 1000, "cells: " + title.getCells().size());
      assertEquals(601, title.getCells().get(0).getRuns().size(), "the first cell keeps its runs");
   }

   @Test
   void aTitleOverTheDialogCapsStillConverts() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");

      for(int i = 0; i < 6; i++) {
         draft.getRows().add(new RichTitleDraft.Row());
      }

      for(int i = 0; i < 4; i++) {
         draft.getColumns().add(new RichTitleDraft.Column());
      }

      for(int i = 0; i < 12; i++) {
         draft.getCells().get(0).getRuns().add(run("r" + (i + 1), "a"));
      }

      RichTitle title = RichTitleDrafts.toRichTitle(draft);

      assertEquals(7, title.getRows().size());
      assertEquals(5, title.getColumns().size());
      assertEquals(13, title.getRuns().size());
   }

   @Test
   void theDraftCarriesTheEffectiveMark() {
      RichTitle title = new RichTitle();
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r7", "a"));
      title.getCells().add(cell);
      title.setRunIdMark(3);

      assertEquals(7, title.getEffectiveRunIdMark());
      assertEquals(7, RichTitleDrafts.fromRichTitle(title).getRunIdMark());

      title.setRunIdMark(9);

      assertEquals(9, RichTitleDrafts.fromRichTitle(title).getRunIdMark());
   }

   @Test
   void theJsonUsesTheAgreedNames() throws Exception {
      String json = new ObjectMapper().writeValueAsString(RichTitleDrafts.fromPlain("x"));

      assertTrue(json.contains("\"vAlign\":\"BASELINE\""), json);
      assertTrue(json.contains("\"runIdMark\":0"), json);
      assertTrue(json.contains("\"hideWhenNarrow\":false"), json);
      assertTrue(json.contains("\"breakBefore\":false"), json);
   }

   private static FormatInfoModel percentFormat() {
      FormatInfoModel format = new FormatInfoModel();
      format.setFormat(XConstants.PERCENT_FORMAT);
      return format;
   }

   private static String xml(TitleRun run) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      run.writeXML(writer);
      writer.flush();
      return out.toString();
   }

   private static RichTitleDraft.Run run(String id, String value) {
      RichTitleDraft.Run run = new RichTitleDraft.Run();
      run.setType("text");
      run.setId(id);
      run.setValue(value);
      return run;
   }
}
