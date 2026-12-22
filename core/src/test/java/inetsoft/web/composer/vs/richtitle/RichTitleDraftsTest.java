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
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import inetsoft.report.StyleFont;
import inetsoft.test.BaseTestConfiguration;
import inetsoft.test.ConfigurationContextInitializer;
import inetsoft.test.SreeHome;
import inetsoft.uql.Condition;
import inetsoft.uql.ConditionList;
import inetsoft.uql.VariableTable;
import inetsoft.uql.XCondition;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.asset.ColumnRef;
import inetsoft.uql.asset.ExpressionValue;
import inetsoft.uql.erm.DataRef;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.adhoc.model.FontInfo;
import inetsoft.web.adhoc.model.FormatInfoModel;
import inetsoft.web.binding.drm.ColumnRefModel;
import inetsoft.web.composer.model.condition.ConditionModel;
import inetsoft.web.composer.model.condition.ConditionUtil;
import inetsoft.web.composer.model.condition.ConditionValueModel;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.Color;
import java.awt.Insets;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

import static inetsoft.uql.viewsheet.internal.richtitle.RichTitleRuleFixtures.pair;
import static inetsoft.uql.viewsheet.internal.richtitle.RichTitleRuleFixtures.rule;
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
   void aDraftWithoutShapeDriverOrBackgroundConverts() throws Exception {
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
   void aSeededPairFromTheBrowserEvaluates() throws Exception {
      ObjectNode badge = runNode("badge", "r2", "12.4%");
      badge.set("highlights", seededPair());

      RunHighlightGroup group = convert(badge).getHighlightGroup();

      assertNotNull(group);
      assertEquals(List.of("Better", "Worse"), names(group));
      ConditionList first = group.getRules().get(0).getConditionGroup();
      assertEquals(XSchema.DOUBLE, first.getXCondition(0).getType());
      assertEquals("Driver", first.getConditionItem(0).getAttribute().getAttribute());
      assertEquals("Better",
                   RichTitleMatch.firstMatch(group, 5, new VariableTable(), null).getName());
      assertEquals("Worse",
                   RichTitleMatch.firstMatch(group, -5, new VariableTable(), null).getName());
   }

   @Test
   void aBrowserRuleStoresTheServerDriverField() throws Exception {
      ObjectNode node = runNode("badge", "r2", "12.4%");
      node.set("highlights", seededPair());
      BadgeRun browser = (BadgeRun) convert(node);
      ColumnRef expected = RunHighlightGroup.driverRef(XSchema.DOUBLE);

      for(RunHighlight rule : browser.getHighlightGroup().getRules()) {
         DataRef field = rule.getConditionGroup().getConditionItem(0).getAttribute();
         String label = rule.getName();

         assertEquals(ColumnRef.class, field.getClass(), label);
         ColumnRef ref = (ColumnRef) field;
         assertEquals(expected.getName(), ref.getName(), label);
         assertEquals(expected.getDataType(), ref.getDataType(), label);
         assertEquals(expected.isVisible(), ref.isVisible(), label);
         assertEquals(expected.isValid(), ref.isValid(), label);
         assertEquals(expected.isSQL(), ref.isSQL(), label);
         assertEquals(expected.getDataRef().getClass(), ref.getDataRef().getClass(), label);
         assertTrue(expected.equals(ref, true), label);
      }

      BadgeRun server = new BadgeRun("r2", "12.4%");
      server.setHighlightGroup(pair(Polarity.HIGHER_BETTER));

      assertEquals(xml(server), xml(browser));
   }

   @Test
   void rulesRoundTripThroughTheDraft() throws Exception {
      RichTitle title = ruledTitle();
      String json = MAPPER.writeValueAsString(RichTitleDrafts.fromRichTitle(title));
      RichTitle back = RichTitleDrafts.toRichTitle(MAPPER.readValue(json, RichTitleDraft.class));

      assertEquals(title, back);

      TitleRun text = back.getRuns().get(0);
      RunHighlight over = text.getHighlightGroup().getRules().get(0);
      assertTrue(text.isHideWhenEmpty());
      assertEquals("=actual - plan", text.getDriver().getDValue());
      assertEquals(RunColor.fixed(new Color(0xc0392b)), over.getRunForeground());
      assertEquals("Roboto-BOLD-13", StyleFont.toString(over.getFont()));
      assertInstanceOf(UserVariable.class,
                       ((Condition) over.getConditionGroup().getXCondition(0)).getValue(0));

      RunHighlight up = back.getRuns().get(1).getHighlightGroup().getRules().get(0);
      assertEquals(RunColor.tone(Tone.GOOD), up.getRunForeground());
      assertInstanceOf(ExpressionValue.class,
                       ((Condition) up.getConditionGroup().getXCondition(0)).getValue(0));

      BadgeRun badge = (BadgeRun) back.getRuns().get(2);
      assertEquals(List.of("Worse", "Better"), names(badge.getHighlightGroup()));
      assertEquals(RunColor.tone(Tone.BAD),
                   badge.getHighlightGroup().getRules().get(0).getRunBackground());
      assertEquals(Polarity.HIGHER_WORSE, badge.getPolarity());
      assertTrue(badge.isShowStateWord());
      assertTrue(badge.isHideWhenEmpty());
      assertEquals("=vsLastQuarter", badge.getLeadingDriver().getDValue());
      assertEquals("=vsPlan", badge.getDriver().getDValue());
   }

   @Test
   void theRuleJsonUsesTheAgreedNames() {
      JsonNode runs = MAPPER.valueToTree(RichTitleDrafts.fromRichTitle(ruledTitle()))
         .get("cells").get(0).get("runs");
      JsonNode text = runs.get(0);
      JsonNode badge = runs.get(2);

      assertTrue(text.path("hideWhenEmpty").asBoolean(), text.toString());
      assertTrue(text.path("polarity").isNull(), text.toString());
      assertFalse(text.path("showStateWord").asBoolean(), text.toString());
      assertTrue(text.path("leadingDriver").isNull(), text.toString());
      assertEquals("#c0392b", text.path("highlights").path(0).path("foreground").asText());
      assertEquals("Roboto",
                   text.path("highlights").path(0).path("font").path("fontFamily").asText());

      assertEquals("HIGHER_WORSE", badge.path("polarity").asText(), badge.toString());
      assertTrue(badge.path("showStateWord").asBoolean(), badge.toString());
      assertEquals("=vsLastQuarter", badge.path("leadingDriver").asText(), badge.toString());
      JsonNode rule = badge.path("highlights").path(0);
      assertEquals("Worse", rule.path("name").asText(), rule.toString());
      assertEquals("tone:bad", rule.path("foreground").asText(), rule.toString());
      assertEquals("tone:bad", rule.path("background").asText(), rule.toString());
      assertTrue(rule.path("font").isNull(), rule.toString());
      JsonNode condition = rule.path("conditions").path(0);
      assertEquals("condition", condition.path("jsonType").asText(), condition.toString());
      assertEquals(XCondition.GREATER_THAN, condition.path("operation").asInt());
      assertEquals("ColumnRef", condition.path("field").path("classType").asText());
      assertEquals(XSchema.DOUBLE, condition.path("field").path("dataType").asText());
      assertEquals("AttributeRef",
                   condition.path("field").path("dataRefModel").path("classType").asText());
      assertEquals("Driver",
                   condition.path("field").path("dataRefModel").path("attribute").asText());
   }

   @Test
   void aDraftWithoutRuleKeysConverts() throws Exception {
      for(String name : new String[] { "A", "B", "C", "D" }) {
         RichTitle pattern = RichTitleFixtures.pattern("gallery-s3.xml", name);
         JsonNode tree = MAPPER.valueToTree(RichTitleDrafts.fromRichTitle(pattern));

         for(JsonNode cell : tree.get("cells")) {
            for(JsonNode run : cell.get("runs")) {
               ((ObjectNode) run).remove(NEW_RUN_KEYS);
            }
         }

         RichTitle back =
            RichTitleDrafts.toRichTitle(MAPPER.treeToValue(tree, RichTitleDraft.class));

         assertEquals(pattern, back, "pattern " + name);

         for(TitleRun run : back.getRuns()) {
            String label = name + " " + run.getId();
            assertNull(run.getHighlightGroup(), label);
            assertFalse(run.isHideWhenEmpty(), label);

            if(run instanceof BadgeRun) {
               assertNull(((BadgeRun) run).getPolarity(), label);
               assertFalse(((BadgeRun) run).isShowStateWord(), label);
               assertNull(((BadgeRun) run).getLeadingDriver(), label);
            }
         }
      }
   }

   @Test
   void cellAlignmentRoundTripsThroughTheDraft() throws Exception {
      RichTitle title = alignedTitle(2);
      title.getCells().get(0).setAlign(TitleColumn.Align.CENTER);
      title.getCells().get(0).setVAlign(TitleCell.VAlign.END);
      String json = MAPPER.writeValueAsString(RichTitleDrafts.fromRichTitle(title));
      JsonNode cells = MAPPER.readTree(json).get("cells");

      assertEquals("CENTER", cells.get(0).get("align").asText());
      assertEquals("END", cells.get(0).get("vAlign").asText());
      assertTrue(cells.get(1).get("align").isNull());
      assertTrue(cells.get(1).get("vAlign").isNull());
      assertEquals(title,
                   RichTitleDrafts.toRichTitle(MAPPER.readValue(json, RichTitleDraft.class)));
   }

   @Test
   void aDraftWithoutCellAlignmentConverts() throws Exception {
      for(String name : new String[] { "A", "B", "C", "D" }) {
         RichTitle pattern = RichTitleFixtures.pattern(name);
         JsonNode tree = MAPPER.valueToTree(RichTitleDrafts.fromRichTitle(pattern));

         for(JsonNode cell : tree.get("cells")) {
            ((ObjectNode) cell).remove(List.of("align", "vAlign"));
         }

         RichTitle back =
            RichTitleDrafts.toRichTitle(MAPPER.treeToValue(tree, RichTitleDraft.class));

         assertEquals(pattern, back, "pattern " + name);

         for(TitleCell cell : back.getCells()) {
            assertNull(cell.getAlign(), name);
            assertNull(cell.getVAlign(), name);
         }
      }
   }

   @Test
   void anUnknownCellAlignmentIsAuto() throws Exception {
      RichTitleDraft draft = MAPPER.readValue(
         "{\"columns\":[{}],\"rows\":[{}],\"cells\":[{\"row\":0,\"col\":0," +
         "\"align\":\"LEFT\",\"vAlign\":\"BASELINE\"}]}", RichTitleDraft.class);
      TitleCell cell = RichTitleDrafts.toRichTitle(draft).getCells().get(0);

      assertNull(cell.getAlign());
      assertNull(cell.getVAlign());
   }

   @Test
   void everyCellAlignmentCombinationRoundTripsThroughTheDraft() throws Exception {
      TitleColumn.Align[] aligns = { null, TitleColumn.Align.START, TitleColumn.Align.CENTER,
                                     TitleColumn.Align.END };
      TitleCell.VAlign[] vAligns = { null, TitleCell.VAlign.START, TitleCell.VAlign.CENTER,
                                     TitleCell.VAlign.END };

      for(TitleColumn.Align align : aligns) {
         for(TitleCell.VAlign vAlign : vAligns) {
            RichTitle title = alignedTitle(1);
            title.getCells().get(0).setAlign(align);
            title.getCells().get(0).setVAlign(vAlign);
            RichTitleDraft draft = RichTitleDrafts.fromRichTitle(title);
            String label = align + "/" + vAlign;

            assertEquals(align == null ? null : align.name(),
                         draft.getCells().get(0).getAlign(), label);
            assertEquals(vAlign == null ? null : vAlign.name(),
                         draft.getCells().get(0).getVAlign(), label);

            RichTitle back = RichTitleDrafts.toRichTitle(
               MAPPER.readValue(MAPPER.writeValueAsString(draft), RichTitleDraft.class));

            assertEquals(title, back, label);
            assertEquals(align, back.getCells().get(0).getAlign(), label);
            assertEquals(vAlign, back.getCells().get(0).getVAlign(), label);
         }
      }
   }

   @Test
   void theCellJsonKeyIsVAlign() throws Exception {
      RichTitleDraft.Cell cell = new RichTitleDraft.Cell();
      cell.setVAlign("CENTER");
      JsonNode node = MAPPER.valueToTree(cell);

      assertTrue(node.has("vAlign"));
      assertFalse(node.has("valign"));
      assertEquals("CENTER", MAPPER.readValue("{\"vAlign\":\"CENTER\"}",
                                              RichTitleDraft.Cell.class).getVAlign());
   }

   @Test
   void aRuleWithoutConditionsIsNotKept() throws Exception {
      ArrayNode pair = seededPair();
      ObjectNode empty = ((ObjectNode) pair.get(0).deepCopy()).put("name", "Empty");
      empty.set("conditions", MAPPER.createArrayNode());
      ObjectNode missing = ((ObjectNode) pair.get(0).deepCopy()).put("name", "Missing");
      missing.remove("conditions");
      ObjectNode broken = ((ObjectNode) pair.get(0).deepCopy()).put("name", "Broken");
      broken.set("conditions",
                 MAPPER.readTree("[{\"jsonType\":\"junction\",\"type\":0,\"level\":0}]"));
      ObjectNode text = runNode("text", "r2", "a");
      text.put("driver", "=a");
      text.set("highlights", MAPPER.createArrayNode().add(empty).add(missing).add(broken));

      TitleRun none = convert(text);

      assertNull(none.getHighlightGroup());
      assertEquals("=a", none.getDriver().getDValue());

      ((ArrayNode) text.get("highlights")).add(pair.get(1));
      TitleRun one = convert(text);

      assertEquals(List.of("Worse"), names(one.getHighlightGroup()));
      assertEquals("=a", one.getDriver().getDValue());
   }

   @Test
   void aDuplicateRuleNameKeepsTheFirst() throws Exception {
      ArrayNode pair = seededPair();
      ObjectNode second = ((ObjectNode) pair.get(1).deepCopy()).put("name", "Better");
      ObjectNode badge = runNode("badge", "r2", "x");
      badge.set("highlights", MAPPER.createArrayNode().add(pair.get(0)).add(second));

      RunHighlightGroup group = convert(badge).getHighlightGroup();

      assertEquals(List.of("Better"), names(group));
      assertEquals(XCondition.GREATER_THAN,
                   group.getRules().get(0).getConditionGroup().getXCondition(0).getOperation());
      assertEquals(RunColor.tone(Tone.GOOD), group.getRules().get(0).getRunForeground());
   }

   @Test
   void driversAreKeptWheneverSet() throws Exception {
      // text run: a rule, hide when empty, neither
      assertDriver(true, "text", null, true, false);
      assertDriver(true, "text", null, false, true);
      assertDriver(true, "text", null, false, false);

      // symbol: auto, a rule, hide when empty, neither
      assertDriver(true, "symbol", "AUTO", false, false);
      assertDriver(true, "symbol", "DOT", true, false);
      assertDriver(true, "symbol", "UP", false, true);
      assertDriver(true, "symbol", "DOT", false, false);

      // badge: auto leading symbol, a rule, hide when empty, neither
      assertDriver(true, "badge", "AUTO", false, false);
      assertDriver(true, "badge", null, true, false);
      assertDriver(true, "badge", "UP", false, true);
      assertDriver(true, "badge", "UP", false, false);
      assertDriver(true, "badge", null, false, false);

      // an info symbol has no driver
      assertDriver(false, "symbol", "INFO", true, true);
   }

   @Test
   void aLeadingDriverNeedsAnAutoLeadingSymbol() throws Exception {
      ObjectNode auto = runNode("badge", "r2", "ok");
      auto.put("shape", "AUTO");
      auto.put("leadingDriver", "=q");

      assertEquals("=q", ((BadgeRun) convert(auto)).getLeadingDriver().getDValue());

      for(String shape : new String[] { null, "UP", "DOWN", "FLAT", "DOT" }) {
         ObjectNode badge = runNode("badge", "r2", "ok");
         badge.put("shape", shape);
         badge.put("leadingDriver", "=q");
         BadgeRun out = (BadgeRun) convert(badge);

         assertNull(out.getLeadingDriver(), String.valueOf(shape));
         assertFalse(xml(out).contains("leadingDriver"), String.valueOf(shape));
      }
   }

   @Test
   void polarityIsABadgeSetting() throws Exception {
      ObjectNode text = runNode("text", "r2", "a");
      text.put("polarity", "HIGHER_BETTER");
      text.put("showStateWord", true);
      TitleRun out = convert(text);
      String xml = xml(out);

      assertEquals(TextRun.class, out.getClass());
      assertFalse(xml.contains("polarity"), xml);
      assertFalse(xml.contains("stateWord"), xml);

      ObjectNode badge = runNode("badge", "r2", "b");
      badge.put("polarity", "HIGHER_BETTER");
      badge.put("showStateWord", true);
      BadgeRun pill = (BadgeRun) convert(badge);

      assertEquals(Polarity.HIGHER_BETTER, pill.getPolarity());
      assertTrue(pill.isShowStateWord());

      badge.put("polarity", "sideways");

      assertNull(((BadgeRun) convert(badge)).getPolarity());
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
   void aTextRunKeepsItsDriver() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      draft.getCells().get(0).getRuns().get(0).setDriver("=a");
      RichTitle title = RichTitleDrafts.toRichTitle(draft);

      assertEquals("=a", title.getRuns().get(0).getDriver().getDValue());
      assertEquals("=a", RichTitleDrafts.fromRichTitle(title)
                    .getCells().get(0).getRuns().get(0).getDriver());
   }

   @Test
   void aNonAutoSymbolKeepsItsDriver() {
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
         assertEquals("=a", out.getDriver().getDValue(), shape);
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
   void aBadgeWithoutAnAutoLeadingSymbolKeepsItsDriver() {
      for(String shape : new String[] { null, "UP", "DOWN", "FLAT", "DOT" }) {
         RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
         RichTitleDraft.Run badge = run("r2", "ok");
         badge.setType("badge");
         badge.setShape(shape);
         badge.setDriver("=a");
         draft.getCells().get(0).getRuns().add(badge);

         BadgeRun out = (BadgeRun) RichTitleDrafts.toRichTitle(draft).getRuns().get(1);

         assertEquals(SymbolShape.of(shape, null), out.getLeading(), shape);
         assertEquals("=a", out.getDriver().getDValue(), shape);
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
      assertEquals("x", out.getDriver().getDValue());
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

   @Test
   void wrapAndValueRunRoundTrip() throws Exception {
      RichTitleDraft source = RichTitleDrafts.fromPlain("x");
      source.getCells().get(0).setWrap(true);
      source.getCells().get(0).getRuns().get(0).setValueRun(true);
      RichTitle original = RichTitleDrafts.toRichTitle(source);
      assertEquals(2, original.getCells().get(0).getMaxLines());
      assertTrue(((TextRun) original.getRuns().get(0)).isValueRun());

      ObjectMapper mapper = new ObjectMapper();
      String json = mapper.writeValueAsString(RichTitleDrafts.fromRichTitle(original));
      RichTitle back = RichTitleDrafts.toRichTitle(mapper.readValue(json, RichTitleDraft.class));

      assertTrue(json.contains("\"wrap\":true"), json);
      assertTrue(json.contains("\"valueRun\":true"), json);
      assertEquals(original, back);
   }

   @Test
   void aDraftWithoutWrapOrValueRunConverts() throws Exception {
      ObjectMapper mapper = new ObjectMapper();
      RichTitle pattern = RichTitleFixtures.pattern("gallery-s3.xml", "A");
      JsonNode tree = mapper.valueToTree(RichTitleDrafts.fromRichTitle(pattern));

      for(JsonNode cell : tree.get("cells")) {
         ((ObjectNode) cell).remove("wrap");

         for(JsonNode run : cell.get("runs")) {
            ((ObjectNode) run).remove("valueRun");
         }
      }

      RichTitle without = RichTitleDrafts.toRichTitle(mapper.treeToValue(tree, RichTitleDraft.class));

      for(JsonNode cell : tree.get("cells")) {
         ((ObjectNode) cell).put("wrap", false);

         for(JsonNode run : cell.get("runs")) {
            ((ObjectNode) run).put("valueRun", false);
         }
      }

      RichTitle explicit = RichTitleDrafts.toRichTitle(mapper.treeToValue(tree, RichTitleDraft.class));

      for(TitleCell cell : without.getCells()) {
         assertEquals(1, cell.getMaxLines());

         for(TitleRun run : cell.getRuns()) {
            if(run instanceof TextRun) {
               assertFalse(((TextRun) run).isValueRun());
            }
         }
      }

      assertEquals(explicit, without);
   }

   @Test
   void spaceBeforeRoundTrips() throws Exception {
      RichTitleDraft source = RichTitleDrafts.fromPlain("Weekly Active Base");
      RichTitleDraft.Run text = run("r2", "Text");
      text.setSpaceBefore(true);
      source.getCells().get(0).getRuns().add(text);
      RichTitle original = RichTitleDrafts.toRichTitle(source);
      assertFalse(((TextRun) original.getRuns().get(0)).isSpaceBefore());
      assertTrue(((TextRun) original.getRuns().get(1)).isSpaceBefore());

      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(original);
      assertFalse(draft.getCells().get(0).getRuns().get(0).isSpaceBefore());
      assertTrue(draft.getCells().get(0).getRuns().get(1).isSpaceBefore());

      String json = MAPPER.writeValueAsString(draft);
      RichTitle back = RichTitleDrafts.toRichTitle(MAPPER.readValue(json, RichTitleDraft.class));

      assertTrue(json.contains("\"spaceBefore\":true"), json);
      assertEquals(original, back);
      assertTrue(((TextRun) back.getRuns().get(1)).isSpaceBefore());
   }

   @Test
   void signedRoundTripsAndIsSentOnlyWhenSet() throws Exception {
      RichTitleDraft source = RichTitleDrafts.fromPlain("x");
      RichTitleDraft.Run text = run("r2", "=1");
      RichTitleDraft.Run badge = run("r3", "=2");
      badge.setType("badge");
      source.getCells().get(0).getRuns().add(text);
      source.getCells().get(0).getRuns().add(badge);
      RichTitle plain = RichTitleDrafts.toRichTitle(source);
      assertFalse(MAPPER.writeValueAsString(RichTitleDrafts.fromRichTitle(plain))
                     .contains("signed"));

      text.setSigned(true);
      badge.setSigned(true);
      RichTitle original = RichTitleDrafts.toRichTitle(source);
      assertFalse(((TextRun) original.getRuns().get(0)).isSigned());
      assertTrue(((TextRun) original.getRuns().get(1)).isSigned());
      assertTrue(((TextRun) original.getRuns().get(2)).isSigned());

      JsonNode json = MAPPER.valueToTree(RichTitleDrafts.fromRichTitle(original));
      JsonNode runs = json.path("cells").path(0).path("runs");
      assertFalse(runs.path(0).has("signed"));
      assertTrue(runs.path(1).path("signed").asBoolean());
      assertTrue(runs.path(2).path("signed").asBoolean());
      assertEquals(original, RichTitleDrafts.toRichTitle(
         MAPPER.treeToValue(json, RichTitleDraft.class)));
   }

   @Test
   void aBadgeDraftWithValueRunStoresNone() {
      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      RichTitleDraft.Run badge = run("r2", "ok");
      badge.setType("badge");
      badge.setValueRun(true);
      draft.getCells().get(0).getRuns().add(badge);

      BadgeRun out = (BadgeRun) RichTitleDrafts.toRichTitle(draft).getRuns().get(1);

      assertFalse(out.isValueRun());
      assertFalse(xml(out).contains("valueRun"));
   }

   @Test
   void infoTooltipAltTextAndFootnoteRoundTrip() throws Exception {
      RichTitle title = infoTitle();
      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(title);

      assertEquals(ALT_TEXT, draft.getAltText());
      assertTrue(draft.isInfoFootnote());
      RichTitleDraft.Run info = draft.getCells().get(0).getRuns().get(1);
      assertEquals("symbol", info.getType());
      assertEquals("INFO", info.getShape());
      assertEquals(TOOLTIP, info.getTooltip());
      assertNull(draft.getCells().get(0).getRuns().get(0).getTooltip());

      JsonNode json = MAPPER.valueToTree(draft);

      assertEquals(ALT_TEXT, json.path("altText").asText(), json.toString());
      assertTrue(json.path("infoFootnote").asBoolean(), json.toString());
      assertEquals(TOOLTIP, json.path("cells").path(0).path("runs").path(1).path("tooltip").asText());

      RichTitle back = RichTitleDrafts.toRichTitle(MAPPER.treeToValue(json, RichTitleDraft.class));

      assertEquals(title, back);
      assertEquals(ALT_TEXT, back.getAltTextValue());
      assertTrue(back.isInfoFootnote());
      SymbolRun symbol = (SymbolRun) back.getRuns().get(1);
      assertEquals(SymbolShape.INFO, symbol.getShape());
      assertEquals(TOOLTIP, symbol.getTooltipValue());

      // no alt text and the option off
      draft.setAltText(null);
      draft.setInfoFootnote(false);
      RichTitle plain = RichTitleDrafts.toRichTitle(draft);

      assertNull(plain.getAltText());
      assertFalse(plain.isInfoFootnote());
      assertNull(RichTitleDrafts.fromRichTitle(plain).getAltText());
   }

   @Test
   void seriesForegroundRoundTrips() throws Exception {
      SeriesKey value = SeriesKey.value(ODD_FIELD, ODD_VALUE);
      SeriesKey multi = SeriesKey.value("Sum(" + ODD_VALUE + ")", ODD_FIELD, ODD_VALUE);
      SeriesKey measure = SeriesKey.measure("Sum(Region=East;x)");
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      TextRun word = new TextRun("r1", "West");
      word.setForeground(RunColor.series(value));
      cell.getRuns().add(word);
      SymbolRun dot = new SymbolRun("r2", SymbolShape.DOT);
      dot.setForeground(RunColor.series(multi));
      cell.getRuns().add(dot);
      TextRun sales = new TextRun("r3", "Sales");
      sales.setForeground(RunColor.series(measure));
      sales.setHideWhenEmpty(true);
      cell.getRuns().add(sales);
      title.getCells().add(cell);

      RichTitleDraft draft = RichTitleDrafts.fromRichTitle(title);
      List<RichTitleDraft.Run> runs = draft.getCells().get(0).getRuns();

      // as written in XML
      assertEquals("series:" + value.toAttribute(), runs.get(0).getForeground());
      assertEquals("series:" + multi.toAttribute(), runs.get(1).getForeground());
      assertEquals("series:" + measure.toAttribute(), runs.get(2).getForeground());

      String json = MAPPER.writeValueAsString(draft);
      RichTitle back = RichTitleDrafts.toRichTitle(MAPPER.readValue(json, RichTitleDraft.class));

      assertEquals(title, back);
      assertEquals(value, back.getRuns().get(0).getSeries());
      assertEquals(ODD_FIELD, back.getRuns().get(0).getSeries().getField());
      assertEquals(ODD_VALUE, back.getRuns().get(0).getSeries().getValue());
      assertEquals(multi, back.getRuns().get(1).getSeries());
      assertEquals(measure, back.getRuns().get(2).getSeries());
      assertEquals(xml(title.getRuns().get(0)), xml(back.getRuns().get(0)));
   }

   @Test
   void aDraftWithoutSpeechFootnoteOrTooltipConverts() throws Exception {
      List<RichTitle> titles = new ArrayList<>();

      for(String name : new String[] { "A", "B", "C", "D" }) {
         titles.add(RichTitleFixtures.pattern(name));
         titles.add(RichTitleFixtures.pattern("gallery-s3.xml", name));
      }

      titles.add(ruledTitle());

      for(RichTitle title : titles) {
         ObjectNode tree = MAPPER.valueToTree(RichTitleDrafts.fromRichTitle(title));
         tree.remove(List.of("altText", "infoFootnote"));

         for(JsonNode cell : tree.get("cells")) {
            for(JsonNode run : cell.get("runs")) {
               ((ObjectNode) run).remove("tooltip");
            }
         }

         RichTitle back = RichTitleDrafts.toRichTitle(MAPPER.treeToValue(tree, RichTitleDraft.class));
         String xml = xml(back);
         ObjectNode explicit = tree.deepCopy();
         explicit.putNull("altText");
         explicit.put("infoFootnote", false);

         for(JsonNode cell : explicit.get("cells")) {
            for(JsonNode run : cell.get("runs")) {
               ((ObjectNode) run).putNull("tooltip");
            }
         }

         // a draft without these keys gives back the title itself
         assertEquals(title, back);
         assertEquals(xml(RichTitleDrafts.toRichTitle(
            MAPPER.treeToValue(explicit, RichTitleDraft.class))), xml);
         assertNull(back.getAltText());
         assertFalse(back.isInfoFootnote());
         assertFalse(xml.contains("infoFootnote"), xml);
         assertFalse(xml.contains("<altText"), xml);
         assertFalse(xml.contains("<tooltip"), xml);
      }
   }

   @Test
   void aTooltipOnANonInfoSymbolIsDropped() throws Exception {
      for(String shape : new String[] { "AUTO", "UP", "DOWN", "FLAT", "DOT" }) {
         ObjectNode symbol = runNode("symbol", "r2", "");
         symbol.put("shape", shape);
         symbol.put("tooltip", TOOLTIP);
         SymbolRun out = (SymbolRun) convert(symbol);

         assertNull(out.getTooltip(), shape);
         assertFalse(xml(out).contains("tooltip"), shape);
      }

      ObjectNode text = runNode("text", "r2", "a");
      text.put("tooltip", TOOLTIP);

      assertFalse(xml(convert(text)).contains("tooltip"));

      ObjectNode info = runNode("symbol", "r2", "");
      info.put("shape", "INFO");
      info.put("tooltip", TOOLTIP);

      assertEquals(TOOLTIP, ((SymbolRun) convert(info)).getTooltipValue());
   }

   @Test
   void aSeriesForegroundOnABadgeIsDropped() throws Exception {
      ObjectNode badge = runNode("badge", "r2", "12.4%");
      badge.put("foreground", SERIES);
      badge.put("background", SERIES);
      BadgeRun out = (BadgeRun) convert(badge);

      assertNull(out.getForeground());
      assertNull(out.getBackground());
      assertFalse(xml(out).contains("series:"), xml(out));

      badge.put("foreground", "tone:good");
      badge.put("background", "#112233");
      BadgeRun kept = (BadgeRun) convert(badge);

      assertEquals(RunColor.tone(Tone.GOOD), kept.getForeground());
      assertEquals("#112233", kept.getBackground().toAttribute());

      // a text run and a symbol keep theirs
      for(String type : new String[] { "text", "symbol" }) {
         ObjectNode run = runNode(type, "r2", "West");
         run.put("foreground", SERIES);

         assertEquals(RunColor.parse(SERIES), convert(run).getForeground(), type);
      }
   }

   @Test
   void aSeriesColourOnARuleOrACellBoxIsDropped() throws Exception {
      ObjectNode rule = (ObjectNode) seededPair().get(0);
      rule.put("foreground", SERIES);
      rule.put("background", SERIES);
      ObjectNode text = runNode("text", "r2", "a");
      text.put("driver", "=a");
      text.set("highlights", MAPPER.createArrayNode().add(rule));
      TitleRun run = convert(text);
      RunHighlight out = run.getHighlightGroup().getRules().get(0);

      assertNull(out.getRunForeground());
      assertNull(out.getRunBackground());
      assertFalse(xml(run).contains("series:"), xml(run));

      RichTitleDraft draft = RichTitleDrafts.fromPlain("x");
      RichTitleDraft.Box box = new RichTitleDraft.Box();
      box.setBackground(SERIES);
      box.setForeground(SERIES);
      draft.getCells().get(0).setBox(box);
      RichTitle title = RichTitleDrafts.toRichTitle(draft);
      CellBox cellBox = title.getCells().get(0).getBox();

      assertNotNull(cellBox);
      assertNull(cellBox.getBackground());
      assertNull(cellBox.getForeground());
      assertFalse(xml(title).contains("series:"), xml(title));
   }

   @Test
   void anInfoSymbolStoresNoDriverAndNoHideWhenEmpty() throws Exception {
      ObjectNode info = runNode("symbol", "r2", "");
      info.put("shape", "INFO");
      info.put("tooltip", TOOLTIP);
      info.put("driver", "=a");
      info.put("hideWhenEmpty", true);
      info.set("highlights", MAPPER.createArrayNode().add(seededPair().get(0)));
      SymbolRun out = (SymbolRun) convert(info);
      String xml = xml(out);

      assertEquals(SymbolShape.INFO, out.getShape());
      assertNull(out.getDriver());
      assertFalse(out.isHideWhenEmpty());
      assertFalse(xml.contains("<driver"), xml);
      assertFalse(xml.contains("hideWhenEmpty"), xml);
      assertEquals(TOOLTIP, out.getTooltipValue());

      // any other symbol keeps both
      info.put("shape", "DOT");
      SymbolRun dot = (SymbolRun) convert(info);

      assertEquals("=a", dot.getDriver().getDValue());
      assertTrue(dot.isHideWhenEmpty());
   }

   @Test
   void anInfoSymbolCarriesNoRules() throws Exception {
      ObjectNode info = runNode("symbol", "r2", "");
      info.put("shape", "INFO");
      info.put("tooltip", TOOLTIP);
      info.set("highlights", MAPPER.createArrayNode().add(seededPair().get(0)));
      SymbolRun out = (SymbolRun) convert(info);
      String xml = xml(out);

      assertNull(out.getHighlightGroup());
      assertFalse(xml.contains("HighlightGroup"), xml);
      assertNull(out.getDriver());

      // any other symbol keeps its rule
      info.put("shape", "DOT");

      assertNotNull(convert(info).getHighlightGroup());
   }

   @Test
   void aBadgeNeverLeadsWithAnInfoSymbol() throws Exception {
      ObjectNode badge = runNode("badge", "r2", "12.4%");
      badge.put("shape", "INFO");
      badge.put("tooltip", TOOLTIP);
      BadgeRun out = (BadgeRun) convert(badge);
      String xml = xml(out);

      assertNull(out.getLeading());
      assertFalse(xml.contains("leading="), xml);
      assertFalse(xml.contains("tooltip"), xml);

      badge.put("shape", "UP");

      assertEquals(SymbolShape.UP, ((BadgeRun) convert(badge)).getLeading());
   }

   // a label, an info symbol with its tooltip, the spoken sentence and the footnote option
   private static RichTitle infoTitle() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().add(new TextRun("r1", "Net revenue retention"));
      SymbolRun info = new SymbolRun("r2", SymbolShape.INFO);
      info.setTooltipValue(TOOLTIP);
      cell.getRuns().add(info);
      title.getCells().add(cell);
      title.setAltTextValue(ALT_TEXT);
      title.setInfoFootnote(true);
      return title;
   }

   private static String xml(RichTitle title) {
      StringWriter out = new StringWriter();
      PrintWriter writer = new PrintWriter(out);
      title.writeXML(writer);
      writer.flush();
      return out.toString();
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

   private static void assertDriver(boolean kept, String type, String shape, boolean rule,
                                    boolean hide) throws Exception
   {
      ObjectNode run = runNode(type, "r2", "v");
      run.put("shape", shape);
      run.put("driver", "=d");
      run.put("hideWhenEmpty", hide);

      if(rule) {
         run.set("highlights", MAPPER.createArrayNode().add(seededPair().get(0)));
      }

      TitleRun out = convert(run);
      String label = type + " " + shape + (rule ? " rule" : "") + (hide ? " hide" : "");

      assertEquals(kept ? "=d" : null, out.getDriver() == null ? null : out.getDriver().getDValue(),
                   label);

      if(!"INFO".equals(shape)) {
         assertEquals(hide, out.isHideWhenEmpty(), label);
         assertEquals(rule, out.getHighlightGroup() != null, label);
      }
   }

   // a draft of a plain title plus the run, converted; returns the run
   private static TitleRun convert(ObjectNode run) throws Exception {
      ObjectNode tree = MAPPER.valueToTree(RichTitleDrafts.fromPlain("x"));
      ((ArrayNode) tree.get("cells").get(0).get("runs")).add(run);
      RichTitleDraft draft = MAPPER.treeToValue(tree, RichTitleDraft.class);
      return RichTitleDrafts.toRichTitle(draft).getRuns().get(1);
   }

   private static ObjectNode runNode(String type, String id, String value) {
      ObjectNode run = MAPPER.createObjectNode();
      run.put("type", type);
      run.put("id", id);
      run.put("value", value);
      return run;
   }

   // the rules the browser sends for a higher-is-better badge
   private static ArrayNode seededPair() throws IOException {
      try(InputStream in = RichTitleDraftsTest.class.getResourceAsStream("seeded-pair.json")) {
         return (ArrayNode) MAPPER.readTree(in);
      }
   }

   private static List<String> names(RunHighlightGroup group) {
      return group.getRules().stream().map(RunHighlight::getName).toList();
   }

   // one column, one row and the given number of single-run cells in that row
   private static RichTitle alignedTitle(int cells) {
      RichTitle title = new RichTitle();
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));

      for(int i = 0; i < cells; i++) {
         title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
         TitleCell cell = new TitleCell(0, i);
         cell.getRuns().add(new TextRun("r" + i, "Revenue"));
         title.getCells().add(cell);
      }

      return title;
   }

   // a text run, a symbol and a badge, each with rules and the new settings
   private static RichTitle ruledTitle() {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);

      TextRun text = new TextRun("r1", "Revenue");
      text.setDriver("=actual - plan");
      text.setHideWhenEmpty(true);
      RunHighlight over = variableRule("Over", "limit");
      over.setRunForeground(RunColor.fixed(new Color(0xc0392b)));
      over.setFont(StyleFont.decode("Roboto-BOLD-13"));
      text.setHighlightGroup(group(over));
      cell.getRuns().add(text);

      SymbolRun symbol = new SymbolRun("r2", SymbolShape.DOT);
      symbol.setDriver("=growth");
      RunHighlight up = rule("Up", XSchema.DOUBLE, XCondition.GREATER_THAN, expression("1+1"));
      up.setRunForeground(RunColor.tone(Tone.GOOD));
      symbol.setHighlightGroup(group(up));
      cell.getRuns().add(symbol);

      BadgeRun badge = new BadgeRun("r3", "12.4%");
      badge.setLeading(SymbolShape.AUTO);
      badge.setDriver("=vsPlan");
      badge.setLeadingDriver("=vsLastQuarter");
      badge.setHighlightGroup(pair(Polarity.HIGHER_WORSE));
      badge.setPolarity(Polarity.HIGHER_WORSE);
      badge.setShowStateWord(true);
      badge.setHideWhenEmpty(true);
      cell.getRuns().add(badge);

      title.getCells().add(cell);
      return title;
   }

   private static RunHighlightGroup group(RunHighlight... rules) {
      RunHighlightGroup group = new RunHighlightGroup();

      for(RunHighlight rule : rules) {
         group.addHighlight(rule.getName(), rule);
      }

      return group;
   }

   // a $(variable) threshold, as the condition dialog stores it
   private static RunHighlight variableRule(String name, String variable) {
      ConditionModel condition = new ConditionModel();
      condition.setField(new ColumnRefModel(RunHighlightGroup.driverRef(XSchema.DOUBLE)));
      condition.setOperation(XCondition.GREATER_THAN);
      ConditionValueModel value = new ConditionValueModel();
      value.setType(ConditionValueModel.VARIABLE);
      value.setValue("$(" + variable + ")");
      condition.setValues(new ConditionValueModel[] { value });
      RunHighlight rule = new RunHighlight();
      rule.setName(name);

      try {
         rule.setConditionGroup(
            ConditionUtil.fromModelToConditionList(new Object[] { condition }, null, null, null));
      }
      catch(Exception ex) {
         throw new IllegalStateException(ex);
      }

      return rule;
   }

   private static ExpressionValue expression(String script) {
      ExpressionValue value = new ExpressionValue();
      value.setType(ExpressionValue.JAVASCRIPT);
      value.setExpression(script);
      return value;
   }

   private static final ObjectMapper MAPPER = new ObjectMapper();
   private static final List<String> NEW_RUN_KEYS =
      List.of("highlights", "hideWhenEmpty", "polarity", "showStateWord", "leadingDriver");
   private static final String TOOLTIP =
      "Revenue this month from customers active 12 months ago.\nExcludes new customers.";
   private static final String ALT_TEXT = "Revenue, $(total) (vs Q2) \\ ü";
   private static final String ODD_FIELD = "Region=East;x";
   private static final String ODD_VALUE = "a;b=c% ü";
   private static final String SERIES = "series:f=Region;v=West";
}
