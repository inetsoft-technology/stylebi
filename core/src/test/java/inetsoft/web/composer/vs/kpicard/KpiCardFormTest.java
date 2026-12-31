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
package inetsoft.web.composer.vs.kpicard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.*;
import inetsoft.test.*;
import inetsoft.uql.Condition;
import inetsoft.uql.XCondition;
import inetsoft.uql.viewsheet.internal.TextVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizMark;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCardLayouts;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Tool;
import inetsoft.web.composer.vs.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.io.*;
import java.util.List;
import java.util.*;
import java.util.function.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What the form of a KPI card makes of its settings, and what stays of the author's own changes.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardFormTest {
   @Test
   void everySettingRoundTrips() throws Exception {
      for(KpiCard card : List.of(new KpiCard(), calculated(), row(), full())) {
         KpiCardModel model = json(KpiCardModel.of(card), KpiCardModel.class);
         assertEquals(card, model.toCard());
         KpiCard target = full();
         target.setLabel("before");
         model.applyTo(target);
         assertEquals(card, target, "a setting is never left as it was");
      }

      JsonNode node = mapper.valueToTree(KpiCardModel.of(full()));
      assertEquals(33, node.size());
      assertEquals("ROW", node.path("mode").asText());
      assertEquals("#102030", node.path("accent").asText());
      assertEquals("[\"TOP\",\"RIGHT\"]", node.path("stripes").toString());
      assertEquals("$(goal)", node.path("target").asText());
      assertTrue(mapper.valueToTree(KpiCardModel.of(new KpiCard())).path("targetPolarity").isNull());
   }

   @Test
   void whatIsOutOfRangeOrLeftOutIsNoFailure() throws Exception {
      KpiCard card = full();
      mapper.readValue("""
         {"count": 0, "trendPoints": 5000, "stripeWidth": null, "accent": "red",
          "comparison": "LAST_N", "comparisonUnit": "QUARTER", "unknown": 1}""",
                       KpiCardModel.class).applyTo(card);
      assertEquals(1, card.getCount());
      assertEquals(366, card.getTrendPoints());
      assertEquals(12, card.getStripeWidth(), "none sent, none changed");
      assertNull(card.getAccent());
      assertEquals(Period.MONTH, card.getComparisonUnit());
      assertEquals(Mode.ROW, card.getMode());
   }

   @Test
   void aTypedTextIsOnOneLineAndAnUntouchedOneStays() {
      KpiCard card = calculated();
      KpiCardModel.builder().from(KpiCardModel.of(card)).label("a\r\nb\n\nc").unit("  ")
         .compareLabel("='a' +\n'b'").build().applyTo(card);
      assertEquals("a b c", card.getLabel());
      assertNull(card.getUnit());
      assertEquals("='a' +\n'b'", card.getCompareLabel(), "a break can be a part of a script");

      card.setLabel("old\nbreak");
      card.setUnit("  ");
      KpiCardModel.of(card).applyTo(card);
      assertEquals("old\nbreak", card.getLabel());
      assertEquals("  ", card.getUnit());
   }

   @ParameterizedTest
   @CsvSource({ "MODERN_LIGHT, true, #0490ff", "MODERN_DARK, true, #4fa5ff", ", false, #0490ff" })
   void theFormOpensOnTheStoredCard(VizMark mark, boolean marked, String accent) throws Exception {
      TextVSAssemblyInfo info = info(calculated(), mark);
      KpiCardPaneModel pane = KpiCardForm.open(info);

      assertEquals(info.getKpiCard(), pane.card().toCard());
      assertEquals(pane.card(), pane.baseCard());
      assertEquals(info.getRichTitle(), RichTitleDrafts.toRichTitle(pane.title()));
      assertEquals(marked, pane.marked());
      assertEquals(accent, pane.defaultAccent(), "not the card's own accent");
      assertFalse(pane.edited());
      assertNotNull(pane.locale());
      JsonNode node = mapper.valueToTree(pane);
      assertEquals(Set.of("card", "baseCard", "title", "edited", "missing", "restored", "marked",
                          "defaultAccent", "locale"), names(node));
      assertEquals(node, mapper.valueToTree(json(pane, KpiCardPaneModel.class)));

      // what the browser doesn't send back is not answered with a guess
      node = mapper.valueToTree(KpiCardForm.rebase(KpiCardPaneModel.builder()
         .card(pane.card()).baseCard(pane.baseCard()).title(pane.title()).build(), null));
      assertEquals(Set.of("card", "baseCard", "title", "edited", "missing", "restored"),
                   names(node));

      info.setScript("title = 'x'; titleRun('change').value = 1");
      info.setScriptEnabled(true);
      pane = KpiCardForm.open(info);
      assertEquals(Boolean.TRUE, pane.scriptSetsTitle());
      assertEquals(List.of("change"), pane.scriptRunNames());
   }

   @Test
   void theDialogsDraftMakesNoFalseEdits() throws Exception {
      int count = 0;

      for(KpiCard card : variants()) {
         TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
         KpiCardPaneModel pane = json(KpiCardForm.open(info), KpiCardPaneModel.class);

         for(KpiCardPaneModel each : List.of(
            pane, KpiCardForm.rebase(pane, null), KpiCardForm.rebase(pane, pane.title())))
         {
            assertFalse(each.edited());
            assertEquals(List.of(), each.missing());
            assertEquals(List.of(), each.ownText());
            assertEquals(List.of(), each.ownRules());
            assertEquals(card, each.card().toCard());
            assertEquals(info.getRichTitle(), RichTitleDrafts.toRichTitle(each.title()));
         }

         count++;
      }

      assertTrue(count > 90, "cards " + count);
   }

   /** OK after OK, also with the dashboard saved between, and as the browser writes numbers. */
   @ParameterizedTest
   @ValueSource(booleans = { false, true })
   void okWithoutAChangeIsNeverAnEdit(boolean saved) throws Exception {
      for(KpiCard card : variants()) {
         TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);

         for(int i = 0; i < 5; i++) {
            info = saved ? load(info) : info;
            KpiCardPaneModel pane = browser(KpiCardForm.open(info));
            assertFalse(pane.edited(), "opened " + i + " " + card);
            assertEquals(List.of(), pane.ownRules());
            assertFalse(KpiCardForm.rebase(pane, null).edited());
            KpiCardForm.apply(pane, info);
         }
      }
   }

   /** What a card saved earlier has as its threshold: any kind of zero. */
   @Test
   void aRuleOfTheAuthorIsStillAnEdit() throws Exception {
      for(Object zero : new Object[] { 0, 0L, 0.0, "0", "0.0" }) {
         for(int i = 0; i < 3; i++) {
            assertFalse(edited(rule -> threshold(rule, zero), i), zero.getClass() + " " + i);
         }
      }

      List<Consumer<RunHighlight>> edits = List.of(
         rule -> threshold(rule, 1), rule -> threshold(rule, "0.1"),
         rule -> rule.setFont(new Font("Dialog", Font.BOLD, 9)),
         rule -> rule.setRunForeground(RunColor.fixed(Color.RED)),
         rule -> ((Condition) rule.getConditionGroup().getConditionItem(0).getXCondition())
            .setOperation(XCondition.EQUAL_TO));

      for(Consumer<RunHighlight> edit : edits) {
         for(int i = 0; i < 3; i++) {
            assertTrue(edited(edit, i), edits.indexOf(edit) + " " + i);
         }
      }

      TextVSAssemblyInfo renamed = info(calculated(), VizMark.MODERN_LIGHT);
      RunHighlightGroup group = new RunHighlightGroup();
      renamed.getRichTitle().getRun("change").getHighlightGroup().getRules()
         .forEach(rule -> {
            rule.setName(rule.getName() + "2");
            group.addHighlight(rule.getName(), rule);
         });
      renamed.getRichTitle().getRun("change").setHighlightGroup(group);
      assertTrue(KpiCardForm.open(renamed).edited(), "another name");

      // the pair of the other direction, on a piece that has rules and on one that has none
      KpiCard card = calculated();

      for(String id : List.of("change", "label")) {
         TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
         info.getRichTitle().getRun(id).setHighlightGroup(
            (card.getPolarity() == Polarity.HIGHER_BETTER ? Polarity.HIGHER_WORSE :
               Polarity.HIGHER_BETTER).seededRules());
         assertTrue(KpiCardForm.open(info).edited(), id);
         info.getRichTitle().getRun(id).setHighlightGroup(
            "label".equals(id) ? card.getPolarity().seededRules() : null);
         assertTrue(KpiCardForm.open(info).edited(), id);
      }
   }

   private static boolean edited(Consumer<RunHighlight> edit, int trips) throws Exception {
      TextVSAssemblyInfo info = info(calculated(), VizMark.MODERN_LIGHT);
      edit.accept(info.getRichTitle().getRun("change").getHighlightGroup().getRules().get(0));

      for(int i = 0; i < trips; i++) {
         KpiCardForm.apply(browser(KpiCardForm.open(info)), info);
      }

      return KpiCardForm.open(info).edited();
   }

   private static void threshold(RunHighlight rule, Object value) {
      ((Condition) rule.getConditionGroup().getConditionItem(0).getXCondition())
         .setValue(0, value);
   }

   // a browser writes 0.0 as 0
   private static KpiCardPaneModel browser(KpiCardPaneModel pane) throws IOException {
      return mapper.treeToValue(whole(mapper.valueToTree(pane)), KpiCardPaneModel.class);
   }

   private static JsonNode whole(JsonNode node) {
      if(node instanceof ObjectNode object) {
         object.properties().forEach(field -> field.setValue(whole(field.getValue())));
      }
      else if(node instanceof ArrayNode array) {
         for(int i = 0; i < array.size(); i++) {
            array.set(i, whole(array.get(i)));
         }
      }
      else if(node.isDouble() && node.doubleValue() == node.intValue()) {
         return IntNode.valueOf(node.intValue());
      }

      return node;
   }

   @Test
   void anUntouchedCardIsAlwaysThatOfItsSettings() {
      List<KpiCard> cards = variants();

      for(KpiCard before : cards) {
         for(KpiCard after : cards) {
            assertEquals(KpiCardLayouts.build(after), KpiCardForm.title(
               before, KpiCardLayouts.build(before), after, List.of()));
         }
      }
   }

   // which fields may touch which pieces, for each state a piece can be in after Advanced
   @Test
   void aFieldTouchesItsOwnPiecesOnly() {
      int all = 0;
      int run = 0;

      for(Layout layout : Layout.values()) {
         for(KpiCard base : List.of(calculated(), row())) {
            base.setLayout(layout);
            RichTitle fresh = KpiCardLayouts.build(base);
            assertEquals(PIECES, KpiCardLayouts.pieces(base), "premise: it has every piece");

            for(String id : PIECES) {
               for(String state : STATES) {
                  RichTitle title = fresh.clone();
                  all++;

                  if(!edit(title, id, state)) {
                     continue;
                  }

                  run++;
                  addOwnLine(title);

                  for(Map.Entry<String, Consumer<KpiCard>> field : fields(base).entrySet()) {
                     String where = layout + " " + base.getMode() + ", " + id + " " + state +
                        ", " + field.getKey();
                     KpiCard card = base.clone();
                     field.getValue().accept(card);
                     RichTitle result = KpiCardForm.title(base, title.clone(), card, List.of());
                     check(title, result, card, Set.of(field.getKey().split(": ")[0].split(" ")),
                           where);
                  }
               }
            }
         }
      }

      assertEquals(4 * 2 * 11 * STATES.size(), all);
      assertTrue(run >= all * 0.9, run + " of " + all);
   }

   private static void check(RichTitle before, RichTitle after, KpiCard card, Set<String> touched,
                             String where)
   {
      Set<String> ids = new HashSet<>();
      after.getRuns().forEach(each -> assertTrue(ids.add(each.getId()), where + ": two runs"));
      assertEquals(before.getRun("own"), after.getRun("own"), where);
      assertEquals(place(before, "own"), place(after, "own"), where);

      for(String id : PIECES) {
         TitleRun was = before.getRun(id);
         TitleRun now = after.getRun(id);

         if(!touched.contains(id)) {
            assertEquals(was, now, where + " changes " + id);
            assertEquals(place(before, id), place(after, id), where + " moves " + id);
         }
         else if(!KpiCardLayouts.pieces(card).contains(id) || was == null) {
            assertNull(now, where + ": " + id);
         }
         else {
            assertNotNull(now, where + ": " + id);
            assertEquals(was.getName(), now.getName(), where);

            if(was.getClass() == now.getClass()) {
               assertEquals(was.getFont(), now.getFont(), where);
               assertEquals(was.getForeground(), now.getForeground(), where);
            }
         }
      }
   }

   // the pieces a field may touch, then the field
   private static Map<String, Consumer<KpiCard>> fields(KpiCard base) {
      Map<String, Consumer<KpiCard>> fields = new LinkedHashMap<>();
      String line = "direction change percent compareLabel";
      String target = "target targetLabel";
      fields.put("label: text", c -> c.setLabel("Other"));
      fields.put("label: none", c -> c.setLabel(null));
      fields.put("unit: text", c -> c.setUnit("k"));
      fields.put("unit: none", c -> c.setUnit(null));
      fields.put(line + ": difference", c -> c.setChangeDisplay(ChangeDisplay.DIFFERENCE));
      fields.put(line + ": percent", c -> c.setChangeDisplay(ChangeDisplay.PERCENT));
      fields.put("direction change target: worse", c -> c.setPolarity(Polarity.HIGHER_WORSE));
      fields.put("compareLabel: text", c -> c.setCompareLabel("vs budget"));
      fields.put("compareLabel: automatic", c -> c.setCompareLabel(null));
      fields.put(target + ": progress", c -> c.setTargetDisplay(TargetDisplay.PROGRESS));
      fields.put("target: worse", c -> c.setTargetPolarity(Polarity.HIGHER_WORSE));
      fields.put("trend: bars", c -> c.setTrend(Trend.BARS));
      fields.put("trend: dot", c -> c.setTrendEndDot(false));
      fields.put("trend: none", c -> c.setTrend(Trend.NONE));
      fields.put("icon: name", c -> c.setIcon("cart"));
      fields.put("icon: circle", c -> c.setIconCircle(true));
      fields.put("icon: none", c -> c.setIcon(null));
      fields.put("none: range", c -> c.setTrendPoints(24));
      fields.put("none: trend unit", c -> c.setTrendUnit(Period.YEAR));
      fields.put("none: accent", c -> c.setAccent(Color.RED));
      fields.put("none: stripes", c -> c.setStripes(List.of(Side.LEFT)));
      fields.put("none: thickness", c -> c.setStripeWidth(9));
      fields.put("none: tint", c -> c.setTinted(true));

      if(base.getMode() == Mode.ROW) {
         fields.put("none: column", c -> c.setPreviousColumn("Other"));
         fields.put(line + ": none", c -> c.setPreviousColumn(null));
         fields.put("none: target column", c -> c.setTargetColumn("Other"));
         fields.put(target + ": none", c -> c.setTargetColumn(null));
         fields.put("none: trend table", c -> c.setTrendTable("Other"));
      }
      else {
         fields.put("none: comparison", c -> c.setComparison(Comparison.LAST_N));
         fields.put("none: unit", c -> c.setComparisonUnit(Period.QUARTER));
         fields.put("none: period", c -> c.setThisPeriod(ThisPeriod.TODAY));
         fields.put("none: like with like", c -> c.setLikeWithLike(false));
         fields.put("none: date field", c -> c.setDateField("Other"));
         fields.put(line + ": none", c -> c.setComparison(Comparison.NONE));
         fields.put("none: target number", c -> c.setTargetValue("7"));
         fields.put(target + ": none", c -> c.setTargetValue(null));
      }

      return fields;
   }

   // false when a piece of this kind has no such state
   private static boolean edit(RichTitle title, String id, String state) {
      TitleRun run = title.getRun(id);
      TitleCell cell = cell(title, id);

      switch(state) {
      case "untouched":
         return true;
      case "restyled":
         run.setFont(new Font("Arial", Font.ITALIC, 33));
         run.setForeground(RunColor.fixed(Color.MAGENTA));
         return true;
      case "reworded":
         if(run instanceof TextRun text) {
            text.setValue("=1 + 1");
         }
         else if(run instanceof ProgressRun bar) {
            bar.setValue("=2");
         }

         return run instanceof TextRun || run instanceof ProgressRun;
      case "moved":
         cell.getRuns().remove(run);
         TitleCell last = new TitleCell(title.getRows().size(), 0);
         last.getRuns().add(run);
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         title.getCells().add(last);
         return true;
      case "ruled":
         RunHighlightGroup rules = Polarity.HIGHER_BETTER.seededRules();
         rules.getRules().get(0).setFont(new Font("Arial", Font.BOLD, 20));
         run.setHighlightGroup(rules);
         return true;
      case "converted":
         TitleRun other = run instanceof SymbolRun ? new TextRun(id, "converted") :
            new SymbolRun(id, SymbolShape.DOT);
         cell.getRuns().set(cell.getRuns().indexOf(run), other);
         return true;
      case "renamed":
         run.setName("mine");
         return true;
      case "deleted":
         KpiCardLayouts.removePiece(title, id);
         return true;
      case "row deleted":
         title.getCells().removeIf(each -> each.getRow() == cell.getRow());
         return true;
      default:
         return fail(state);
      }
   }

   private static void addOwnLine(RichTitle title) {
      TitleCell own = new TitleCell(title.getRows().size(), 0);
      TextRun run = new TextRun("own", "Source: CRM");
      // as Advanced names it
      run.setName("source");
      own.getRuns().add(run);
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      title.getCells().add(own);
   }

   private static TitleCell cell(RichTitle title, String id) {
      return title.getCells().stream()
         .filter(cell -> cell.getRuns().stream().anyMatch(run -> id.equals(run.getId())))
         .findFirst().orElse(null);
   }

   private static String place(RichTitle title, String id) {
      TitleCell cell = cell(title, id);
      return cell == null ? null : cell.getRow() + "," + cell.getCol();
   }

   @ParameterizedTest
   @EnumSource(Layout.class)
   void aDeletedPieceComesBackWhenItIsAskedFor(Layout layout) throws Exception {
      for(KpiCard card : List.of(calculated(), row())) {
         card.setLayout(layout);
         RichTitle fresh = KpiCardLayouts.build(card);

         for(String id : PIECES) {
            RichTitle title = fresh.clone();
            KpiCardLayouts.removePiece(title, id);
            TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
            info.setRichTitle(title);
            KpiCardPaneModel pane = KpiCardForm.open(info);
            assertEquals(List.of(id), pane.missing());
            assertTrue(pane.edited());

            // another field leaves it away
            KpiCard changed = card.clone();
            changed.setTinted(true);
            KpiCardPaneModel other =
               KpiCardForm.rebase(change(pane, changed, List.of()), null);
            assertEquals(title, title(other));
            assertEquals(List.of(id), other.missing());

            KpiCardPaneModel back = KpiCardForm.rebase(change(pane, card, List.of(id)), null);
            assertEquals(fresh, title(back), layout + " " + id);
            assertEquals(List.of(), back.missing());
            assertEquals(List.of(), back.restored());
            assertFalse(back.edited());
         }
      }
   }

   @Test
   void onlyWhatTheSettingsAskForIsRestored() {
      KpiCard card = calculated();
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      addOwnLine(info.getRichTitle());
      KpiCardLayouts.removePiece(info.getRichTitle(), "trend");
      KpiCardPaneModel pane = KpiCardForm.open(info);
      KpiCard off = card.clone();
      off.setTrend(Trend.NONE);

      RichTitle title = title(KpiCardForm.rebase(
         change(pane, off, List.of("trend", "value", "noSuchPiece")), null));

      assertNull(title.getRun("trend"));
      assertEquals(info.getRichTitle(), title, "a piece that is there is not made twice");
      card.setChangeDisplay(ChangeDisplay.PERCENT);
      assertNull(title(KpiCardForm.rebase(change(pane, card, List.of("percent")), null))
                    .getRun("percent"));
   }

   @Test
   void offAndOnAgainKeepsWhatAdvancedChanged() {
      KpiCard card = calculated();
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      edit(info.getRichTitle(), "change", "restyled");
      edit(info.getRichTitle(), "trend", "moved");
      KpiCardPaneModel pane = KpiCardForm.open(info);
      KpiCard off = card.clone();
      off.setComparison(Comparison.NONE);
      off.setTrend(Trend.NONE);
      RichTitle without = title(KpiCardForm.rebase(change(pane, off, List.of()), null));
      assertNull(without.getRun("change"));
      assertNull(without.getRun("trend"));

      // the pane the browser holds still has the first title
      assertEquals(info.getRichTitle(), title(
         KpiCardForm.rebase(change(pane, card, List.of()), null)));
   }

   @Test
   void anotherLayoutIsTheUntouchedOneAndTheFirstBringsTheEditsBack() {
      KpiCard card = calculated();
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      edit(info.getRichTitle(), "change", "restyled");
      edit(info.getRichTitle(), "icon", "deleted");
      KpiCardPaneModel pane = KpiCardForm.open(info);
      KpiCard centred = card.clone();
      centred.setLayout(Layout.CENTRED);

      KpiCardPaneModel rebuilt = KpiCardForm.rebase(change(pane, centred, List.of()), null);
      assertEquals(KpiCardLayouts.build(centred), title(rebuilt), "a deleted piece returns too");
      assertFalse(rebuilt.edited());
      assertEquals(info.getRichTitle(), title(
         KpiCardForm.rebase(change(pane, card, List.of()), null)));
   }

   @Test
   void advancedPutsItsTextsIconAndTrendIntoTheSettings() {
      KpiCardPaneModel pane = KpiCardForm.open(info(calculated(), VizMark.MODERN_LIGHT));
      RichTitle title = title(pane);
      ((TextRun) title.getRun("label")).setValue("Net MRR");
      ((TextRun) title.getRun("unit")).setValue("=card.period");
      ((TextRun) title.getRun("compareLabel")).setValue("=card.compareLabel");
      ((IconRun) title.getRun("icon")).setIconName("cart");
      ((TrendRun) title.getRun("trend")).setType(TrendRun.Type.BARS);
      KpiCardPaneModel after = KpiCardForm.rebase(pane, RichTitleDrafts.fromRichTitle(title));

      assertEquals("Net MRR", after.card().label());
      assertEquals("=card.period", after.card().unit());
      assertNull(after.card().compareLabel());
      assertEquals("cart", after.card().icon());
      assertEquals(Trend.BARS, after.card().trend());
      assertEquals(after.card(), after.baseCard());
      assertFalse(after.edited(), "the form can say all of it");
      assertEquals(List.of(), after.ownText());
      assertEquals(pane.defaultAccent(), after.defaultAccent());
      assertEquals(pane.locale(), after.locale());
      assertTrue(after.marked());
   }

   @Test
   void theFormHearsWhatItWouldReplace() {
      assertMarks(title -> edit(title, "change", "reworded"), "change", "");
      assertMarks(title -> ((TextRun) title.getRun("change"))
         .setFormat(new inetsoft.uql.XFormatInfo("DecimalFormat", "0")), "change", "");
      assertMarks(title -> title.getRun("direction").setDriver("5"), "direction", "");
      assertMarks(title -> edit(title, "target", "converted"), "target", "target");
      assertMarks(title -> edit(title, "targetLabel", "reworded"), "targetLabel", "");
      assertMarks(title -> edit(title, "label", "converted"), "label", "");
      assertMarks(title -> edit(title, "label", "reworded"), "", "");
      assertMarks(title -> edit(title, "change", "ruled"), "", "change");
      assertMarks(title -> title.getRun("direction").setHighlightGroup(null), "", "direction");
      assertMarks(title -> edit(title, "targetLabel", "ruled"), "", "targetLabel");
      assertMarks(title -> edit(title, "change", "deleted"), "", "");
      assertMarks(title -> edit(title, "change", "restyled"), "", "");
      assertMarks(title -> edit(title, "value", "reworded"), "", "");
      assertMarks(title -> edit(title, "percent", "ruled"), "", "");
      // no field replaces it
      assertMarks(title -> title.getRun("unit").setDriver("5"), "", "");
      KpiCard bar = calculated();
      bar.setTargetDisplay(TargetDisplay.PROGRESS);
      assertMarks(bar, title -> edit(title, "target", "reworded"), "target", "");
      assertMarks(bar, title -> ((ProgressRun) title.getRun("target")).setTarget("9"),
                  "target", "");
      // the target's own direction seeds its rules
      KpiCard worse = calculated();
      worse.setTargetPolarity(Polarity.HIGHER_WORSE);
      assertMarks(worse, title -> edit(title, "target", "ruled"), "", "target");
   }

   private static void assertMarks(Consumer<RichTitle> advanced, String text, String rules) {
      assertMarks(calculated(), advanced, text, rules);
   }

   private static void assertMarks(KpiCard card, Consumer<RichTitle> advanced, String text,
                                   String rules)
   {
      KpiCardPaneModel pane = KpiCardForm.open(info(card, VizMark.MODERN_LIGHT));
      RichTitle title = title(pane);
      advanced.accept(title);
      pane = KpiCardForm.rebase(pane, RichTitleDrafts.fromRichTitle(title));
      assertEquals(text.isEmpty() ? List.of() : List.of(text), pane.ownText());
      assertEquals(rules.isEmpty() ? List.of() : List.of(rules), pane.ownRules());
   }

   @Test
   void theSettingsOfTheOtherSourceStay() {
      TextVSAssemblyInfo info = info(calculated(), VizMark.MODERN_LIGHT);
      KpiCard row = info.getKpiCard().clone();
      row.setMode(Mode.ROW);
      row.setPreviousColumn("Prev");
      KpiCardForm.apply(change(KpiCardForm.open(info), row, List.of()), info);

      assertEquals(row, info.getKpiCard());
      assertEquals("Signup", info.getKpiCard().getDateField());
      assertEquals(Comparison.PREVIOUS_PERIOD, info.getKpiCard().getComparison());
      assertEquals(KpiCardLayouts.build(row), info.getRichTitle());
   }

   @Test
   void aFormWithoutACardOrATitleLosesNothing() {
      TextVSAssemblyInfo info = info(calculated(), VizMark.MODERN_LIGHT);
      edit(info.getRichTitle(), "change", "restyled");
      TextVSAssemblyInfo before = info.clone(false);
      KpiCardForm.apply(null, info);
      KpiCardForm.apply(KpiCardPaneModel.builder().build(), info);
      assertEquals(before.getKpiCard(), info.getKpiCard());
      assertEquals(before.getRichTitle(), info.getRichTitle());

      KpiCard card = calculated();
      card.setLabel("Other");
      KpiCardForm.apply(KpiCardPaneModel.builder().card(KpiCardModel.of(card)).build(), info);
      assertEquals("Other", ((TextRun) info.getRichTitle().getRun("label")).getValue().getDValue());
      assertEquals(before.getRichTitle().getRun("change"), info.getRichTitle().getRun("change"));

      TextVSAssemblyInfo text = new TextVSAssemblyInfo();
      KpiCardForm.apply(KpiCardForm.open(info), text);
      assertFalse(text.isCard(), "a text turned back meanwhile stays one");
      assertNull(text.getRichTitle());
   }

   @Test
   void aScriptsChangesStay() {
      TextVSAssemblyInfo info = info(calculated(), VizMark.MODERN_LIGHT);
      info.getRichTitle().overrideRun("value", TitleProperty.VALUE, "written");
      KpiCard card = calculated();
      card.setLabel("Other");

      KpiCardForm.apply(change(KpiCardForm.open(info), card, List.of()), info);

      assertEquals("written", ((TextRun) info.getRichTitle().runtimeTitle().getRun("value"))
         .getValue().getRuntimeValue(true));
   }

   // form changes, Advanced, deleted and restored pieces and saving in any order
   @Test
   void aLongSessionLosesNothing() throws Exception {
      for(int seed = 0; seed < 200; seed++) {
         Random random = new Random(seed);
         KpiCard card = random.nextBoolean() ? calculated() : row();
         card.setLayout(pick(random, Layout.values()));
         TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
         addOwnLine(info.getRichTitle());
         KpiCardPaneModel pane = KpiCardForm.open(info);

         for(int step = 0; step < 30; step++) {
            String where = "seed " + seed + ", step " + step;
            String id = PIECES.stream().skip(random.nextInt(PIECES.size())).findFirst().orElseThrow();

            switch(random.nextInt(4)) {
            case 0:
               KpiCard changed = pane.card().toCard();
               pick(random, fields(changed).values().toArray(new Consumer[0])).accept(changed);
               pane = change(pane, changed, pane.restored());
               break;
            case 1:
               pane = json(KpiCardForm.rebase(pane, null), KpiCardPaneModel.class);
               RichTitle title = title(pane);

               if(title.getRun(id) != null) {
                  edit(title, id, pick(random, STATES.toArray(new String[0])));
               }

               pane = KpiCardForm.rebase(pane, RichTitleDrafts.fromRichTitle(title));
               break;
            case 2:
               pane = change(pane, pane.card().toCard(), pane.missing());
               break;
            default:
               KpiCardForm.apply(pane, info);
               info = load(info);
               pane = json(KpiCardForm.open(info), KpiCardPaneModel.class);
            }

            RichTitle title = title(KpiCardForm.rebase(pane, null));
            Set<String> ids = new HashSet<>();
            title.getRuns().forEach(run -> assertTrue(ids.add(run.getId()), where));
            assertEquals(info.getRichTitle().getRun("own"), title.getRun("own"), where);
         }
      }
   }

   private static <T> T pick(Random random, T[] values) {
      return values[random.nextInt(values.length)];
   }

   private static TextVSAssemblyInfo load(TextVSAssemblyInfo info) throws Exception {
      StringWriter buffer = new StringWriter();

      try(PrintWriter writer = new PrintWriter(buffer)) {
         info.writeXML(writer);
      }

      TextVSAssemblyInfo copy = new TextVSAssemblyInfo();
      copy.parseXML(Tool.parseXML(new StringReader(buffer.toString())).getDocumentElement());
      assertEquals(info.getRichTitle(), copy.getRichTitle());
      assertEquals(info.getKpiCard(), copy.getKpiCard());
      return copy;
   }

   private static KpiCardPaneModel change(KpiCardPaneModel pane, KpiCard card,
                                          List<String> restored)
   {
      return KpiCardPaneModel.builder().from(pane).card(KpiCardModel.of(card)).restored(restored)
         .build();
   }

   private static RichTitle title(KpiCardPaneModel pane) {
      return RichTitleDrafts.toRichTitle(pane.title());
   }

   private static TextVSAssemblyInfo info(KpiCard card, VizMark mark) {
      TextVSAssemblyInfo info = new TextVSAssemblyInfo();
      info.setName("Card1");
      info.setVizMark(mark);
      info.setPixelSize(new Dimension(220, 100));
      info.setKpiCard(card.clone());
      info.setRichTitle(KpiCardLayouts.build(card));
      return info;
   }

   // both have every piece
   private static KpiCard calculated() {
      KpiCard card = new KpiCard();
      card.setLabel("New MRR");
      card.setUnit("h");
      card.setDateField("Signup");
      card.setComparison(Comparison.PREVIOUS_PERIOD);
      card.setChangeDisplay(ChangeDisplay.BOTH);
      card.setCompareLabel("vs plan");
      card.setTargetValue("50000");
      card.setTargetDisplay(TargetDisplay.DIFFERENCE);
      card.setTrend(Trend.AREA);
      card.setIcon("star");
      card.setAccent(new Color(0x102030));
      return card;
   }

   private static KpiCard row() {
      KpiCard card = calculated();
      card.setMode(Mode.ROW);
      card.setDateField(null);
      card.setComparison(Comparison.NONE);
      card.setTargetValue(null);
      card.setPreviousColumn("Prev");
      card.setTargetColumn("Goal");
      return card;
   }

   // every setting off its default
   private static KpiCard full() {
      KpiCard card = row();
      card.setLayout(Layout.CENTRED);
      card.setDateField("a 'b' \"c\" <d>");
      card.setComparison(Comparison.LAST_N);
      card.setComparisonUnit(Period.WEEK);
      card.setCount(999);
      card.setThisPeriod(ThisPeriod.DATE);
      card.setDateValue("=new Date()");
      card.setLikeWithLike(false);
      card.setPolarity(Polarity.HIGHER_WORSE);
      card.setTargetValue("$(goal)");
      card.setTargetPolarity(Polarity.HIGHER_BETTER);
      card.setTrendUnit(Period.QUARTER);
      card.setTrendPoints(366);
      card.setTrendEndDot(false);
      card.setTrendTable("Query1");
      card.setTrendDateField("Day");
      card.setTrendMeasure("Amount");
      card.setTrendAggregate("Average");
      card.setStripes(List.of(Side.RIGHT, Side.TOP));
      card.setStripeWidth(12);
      card.setTinted(true);
      card.setIconCircle(true);
      return card;
   }

   private static List<KpiCard> variants() {
      List<KpiCard> cards = new ArrayList<>();

      for(Layout layout : Layout.values()) {
         for(ChangeDisplay change : ChangeDisplay.values()) {
            for(TargetDisplay target : TargetDisplay.values()) {
               for(int kind = 0; kind < 5; kind++) {
                  KpiCard card = kind == 1 ? row() : calculated();
                  card.setLayout(layout);
                  card.setChangeDisplay(change);
                  card.setTargetDisplay(target);
                  card.setTrend(Trend.values()[kind == 4 ? 0 : 1 + kind % 3]);

                  if(kind == 2) {
                     card.setPolarity(Polarity.HIGHER_WORSE);
                     card.setTargetPolarity(Polarity.HIGHER_BETTER);
                     card.setCompareLabel(null);
                     card.setIcon(null);
                  }
                  else if(kind == 3) {
                     card.setComparison(Comparison.NONE);
                     card.setUnit(null);
                     card.setIconCircle(true);
                     card.setTrendEndDot(false);
                  }
                  else if(kind == 4) {
                     card.setTargetValue(null);
                     card.setLabel(null);
                  }

                  cards.add(card);
               }
            }
         }
      }

      return cards;
   }

   private static Set<String> names(JsonNode node) {
      Set<String> names = new HashSet<>();
      ((ObjectNode) node).fieldNames().forEachRemaining(names::add);
      return names;
   }

   private static <T> T json(T value, Class<T> type) throws IOException {
      return mapper.readValue(mapper.writeValueAsString(value), type);
   }

   private static final ObjectMapper mapper = new ObjectMapper();
   private static final Set<String> PIECES = new LinkedHashSet<>(List.of(
      "icon", "label", "value", "unit", "direction", "change", "percent", "compareLabel", "trend",
      "target", "targetLabel"));
   private static final List<String> STATES = List.of(
      "untouched", "restyled", "reworded", "moved", "ruled", "converted", "renamed", "deleted",
      "row deleted");
}
