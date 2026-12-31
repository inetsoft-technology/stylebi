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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.report.StyleFont;
import inetsoft.test.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;

import java.awt.*;
import java.util.List;
import java.util.stream.Collectors;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The pieces the four layouts make, and how a change of the settings reaches a title the author
 * has edited.
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = BaseTestConfiguration.class,
                      initializers = ConfigurationContextInitializer.class)
@SreeHome
@Tag("core")
class KpiCardLayoutsTest {
   @ParameterizedTest
   @CsvSource(delimiter = '|', value = {
      "TREND_BESIDE | FILL START | 0,0:label 1,0:value,unit 2,0:direction,change,compareLabel 3,0:target,targetLabel",
      "TREND_BELOW | FILL START | 0,0:label 1,0:value,unit 2,0:direction,change,compareLabel 3,0:target,targetLabel",
      "CHANGE_BESIDE | AUTO START FILL END | 0,0x2:label 1,0:value,unit 1,1:direction,change,compareLabel 2,0x2:target,targetLabel",
      "CENTRED | FILL CENTER | 0,0:label 1,0:value,unit 2,0:direction,change,compareLabel 3,0:target,targetLabel" })
   void eachLayoutPlacesItsPieces(Layout layout, String columns, String cells) {
      RichTitle title = KpiCardLayouts.build(compared(layout));
      assertEquals(columns, title.getColumns().stream()
         .map(c -> c.getWidth() + " " + c.getAlign()).collect(Collectors.joining(" ")));
      assertEquals(cells, cells(title));
      assertEquals(title.getCells().stream().mapToInt(TitleCell::getRow).max().orElse(0) + 1,
                   title.getRows().size());
   }

   @ParameterizedTest
   @CsvSource(delimiter = '|', value = {
      "TREND_BESIDE | AUTO START FILL END | 0,0x2:icon,label 1,0:value,unit 2,0:direction,change,compareLabel 1,1:trend 3,0x2:target,targetLabel",
      "TREND_BELOW | FILL START | 0,0:icon,label 1,0:value,unit 2,0:direction,change,compareLabel 3,0:target,targetLabel 4,0:trend",
      "CHANGE_BESIDE | AUTO START FILL END | 0,0x2:icon,label 1,0:value,unit 1,1:direction,change,compareLabel 2,0x2:target,targetLabel 3,0x2:trend",
      "CENTRED | FILL CENTER | 0,0:icon,label 1,0:value,unit 2,0:direction,change,compareLabel 3,0:target,targetLabel 4,0:trend" })
   void eachLayoutPlacesItsIconAndTrend(Layout layout, String columns, String cells)
      throws Exception
   {
      KpiCard card = pictured(layout);
      RichTitle title = KpiCardLayouts.build(card);
      assertEquals(columns, title.getColumns().stream()
         .map(c -> c.getWidth() + " " + c.getAlign()).collect(Collectors.joining(" ")));
      assertEquals(cells, cells(title));
      assertEquals(title.getCells().stream().mapToInt(TitleCell::getRow).max().orElse(0) + 1,
                   title.getRows().size());

      TitleCell trend = title.getCells().stream()
         .filter(cell -> "trend".equals(ids(cell))).findFirst().orElseThrow();
      boolean beside = layout == Layout.TREND_BESIDE;
      assertEquals(beside ? 2 : 1, trend.getRowSpan());
      assertEquals(beside, trend.getVAlign() == TitleCell.VAlign.CENTER);

      // drawn at its defaults and in the accent
      TrendRun run = (TrendRun) title.getRun("trend");
      assertEquals(TrendRun.Type.AREA, run.getType());
      assertTrue(run.isFill() && run.isEndDot());
      assertEquals(TrendRun.DEFAULT_HEIGHT, run.getHeight());
      assertNull(run.getForeground());
      IconRun icon = (IconRun) title.getRun("icon");
      assertEquals(IconShape.STAR, icon.getIcon());
      assertEquals(IconRun.DEFAULT_SIZE, icon.getSize());
      assertFalse(icon.isCircle());
      assertNull(icon.getForeground());

      RichTitle loaded = new RichTitle();
      loaded.parseXML(element(write(title)));
      assertFalse(KpiCardLayouts.isEdited(loaded, card), "a saved title is still untouched");

      // no comparison: the trend stands beside the value only
      card.setComparison(Comparison.NONE);
      assertTrue(KpiCardLayouts.build(card).getCells().stream()
         .allMatch(cell -> cell.getRowSpan() == 1));
   }

   private static String cells(RichTitle title) {
      return title.getCells().stream().map(
         c -> c.getRow() + "," + c.getCol() + (c.getColSpan() > 1 ? "x" + c.getColSpan() : "") +
            ":" + ids(c)).collect(Collectors.joining(" "));
   }

   private static String ids(TitleCell cell) {
      return cell.getRuns().stream().map(TitleRun::getId).collect(Collectors.joining(","));
   }

   @ParameterizedTest
   @EnumSource(Layout.class)
   void onlyWhatHasContentIsBuilt(Layout layout) throws Exception {
      KpiCard card = new KpiCard();
      card.setLayout(layout);
      assertEquals("0,0:value", cells(KpiCardLayouts.build(card)));
      assertEquals(1, KpiCardLayouts.build(card).getColumns().size());

      card.setMode(Mode.ROW);
      card.setComparison(Comparison.LAST_YEAR);
      assertEquals("0,0:value", cells(KpiCardLayouts.build(card)), "a row has mapped columns");
      card.setPreviousColumn("p");
      card.setTargetColumn("t");
      assertTrue(cells(KpiCardLayouts.build(card)).contains("direction,change,compareLabel"));
      assertTrue(cells(KpiCardLayouts.build(card)).contains("target,targetLabel"));

      RichTitle title = KpiCardLayouts.build(card);
      assertFalse(KpiCardLayouts.hasPiece(title, "icon") ||
                     KpiCardLayouts.hasPiece(title, "trend"));
      assertTrue(title.getCells().stream().noneMatch(cell -> cell.getRuns().isEmpty()));
      KpiCardLayouts.addPiece(title, card, "trend");
      assertEquals(KpiCardLayouts.build(card), title, "no trend is asked for");

      RichTitle loaded = new RichTitle();
      loaded.parseXML(element(write(title)));
      assertFalse(KpiCardLayouts.isEdited(loaded, card), "a saved title is still untouched");
   }

   // a run's text and place, one line each
   private static String drawn(TextVSAssemblyInfo info, int width) {
      return info.resolveRichTitle(width).getCells().stream()
         .flatMap(cell -> cell.getLines().stream().flatMap(line -> line.getRuns().stream()
            .map(run -> cell.getRow() + "," + cell.getCol() + " " + line.getTop() + " " +
               run.getX() + "+" + run.getWidth() + " " + run.getText())))
         .collect(Collectors.joining("\n"));
   }

   @ParameterizedTest
   @EnumSource(Layout.class)
   void aNumberOfTheCardIsNeverCutInItsDigits(Layout layout) {
      KpiCard card = compared(layout);
      card.setChangeDisplay(ChangeDisplay.BOTH);
      card.setTargetDisplay(TargetDisplay.DIFFERENCE);
      card.setUnit(null);
      TextVSAssemblyInfo info = info(card, VizMark.MODERN_LIGHT);
      TextVSAssemblyInfo plain = info(card, VizMark.MODERN_LIGHT);
      List<String> numbers = List.of("change", "percent", "target");

      for(String id : numbers) {
         assertTrue(((TextRun) info.getRichTitle().getRun(id)).isValueRun(), id);
         ((TextRun) plain.getRichTitle().getRun(id)).setValueRun(false);
      }

      run(info, data().build());
      run(plain, data().build());

      for(int width : new int[] { 194, 260, 400 }) {
         assertEquals(drawn(plain, width), drawn(info, width), "the usual look, " + width);
      }

      for(int width = 20; width < 194; width += 6) {
         assertFalse(drawn(info, width).matches("(?s).* [+(-][0-9.,]+\u2026.*"),
                     width + ":\n" + drawn(info, width));
      }
   }

   @Test
   void aPieceIsNamedAfterItsId() throws Exception {
      KpiCard card = compared(Layout.CHANGE_BESIDE);
      card.setChangeDisplay(ChangeDisplay.BOTH);
      RichTitle title = KpiCardLayouts.build(card);

      for(TitleRun run : title.getRuns()) {
         assertEquals(run.getId(), run.getName());
         assertSame(run, title.getRunByName(run.getId()));
      }

      // a name the author gave stays
      title.getRun("target").setName("goal");
      KpiCard after = card.clone();
      after.setTargetDisplay(TargetDisplay.DIFFERENCE);
      KpiCardLayouts.update(title, card, after);
      assertInstanceOf(TextRun.class, title.getRun("target"));
      assertEquals("goal", title.getRun("target").getName());
   }

   @Test
   void aTextEmptiedInAdvancedComesBackWithTheSetting() {
      KpiCard card = compared(Layout.TREND_BESIDE);
      RichTitle title = KpiCardLayouts.build(card);
      Font font = new Font("Arial", Font.PLAIN, 17);
      title.getRun("label").setFont(font);

      for(String id : List.of("label", "unit")) {
         ((TextRun) title.getRun(id)).setValue("");
      }

      KpiCardLayouts.readBack(card, title);
      assertNull(card.getLabel());
      KpiCard after = card.clone();
      after.setLabel("Sales");
      after.setUnit("km");
      KpiCardLayouts.update(title, card, after);
      assertEquals("Sales", value(title, "label"));
      assertEquals("km", value(title, "unit"));
      assertEquals(font, title.getRun("label").getFont());
      assertEquals(1, title.getRuns().stream().filter(r -> "label".equals(r.getId())).count());
   }

   @Test
   void aTypedTargetCountsForARowWithoutATargetColumn() {
      KpiCard card = new KpiCard();
      card.setMode(Mode.ROW);
      assertFalse(KpiCardLayouts.pieces(card).contains("target"));
      card.setTargetValue("5");
      assertTrue(KpiCardLayouts.pieces(card).containsAll(List.of("target", "targetLabel")));
      card.setTargetValue(null);
      card.setTargetColumn("t");
      assertTrue(KpiCardLayouts.pieces(card).contains("target"));
      card.setMode(Mode.CALCULATE);
      assertFalse(KpiCardLayouts.pieces(card).contains("target"));
   }

   @Test
   void thePiecesHaveTheirSizesAndTones() {
      KpiCard card = compared(Layout.TREND_BESIDE);
      card.setChangeDisplay(ChangeDisplay.BOTH);
      card.setTargetDisplay(TargetDisplay.DIFFERENCE);
      RichTitle title = KpiCardLayouts.build(card);

      for(TitleRun run : title.getRuns()) {
         assertTrue(StyleFont.isDefaultFont(run.getFont()), run.getId());
         assertEquals("value".equals(run.getId()) ? 24 : 12, run.getFont().getSize());
         assertEquals(List.of("value", "change").contains(run.getId()),
                      (run.getFont().getStyle() & Font.BOLD) != 0, run.getId());
         assertEquals(!List.of("label", "value").contains(run.getId()), run.isHideWhenEmpty());
      }

      assertNull(title.getRun("value").getForeground(), "the object's colour");
      assertTrue(((TextRun) title.getRun("value")).isValueRun());
      assertEquals(RunColor.tone(Tone.NEUTRAL), title.getRun("change").getForeground());
      assertEquals(RunColor.tone(Tone.MUTED), title.getRun("label").getForeground());
      assertTrue(Polarity.HIGHER_BETTER.isSeeded(title.getRun("direction").getHighlightGroup()));
   }

   @Test
   void aChangeOfAnUntouchedCardIsANewOne() {
      KpiCard before = new KpiCard();
      before.setLayout(Layout.CHANGE_BESIDE);
      KpiCard after = compared(Layout.CHANGE_BESIDE);
      RichTitle title = KpiCardLayouts.build(before);
      KpiCardLayouts.update(title, before, after);
      assertEquals(KpiCardLayouts.build(after), title);

      after.setLayout(Layout.CENTRED);
      KpiCardLayouts.update(title, compared(Layout.CHANGE_BESIDE), after);
      assertEquals(KpiCardLayouts.build(compared(Layout.CHANGE_BESIDE)), title,
                   "another layout needs a rebuild");
   }

   @Test
   void aChangeOfAnEditedCardTouchesItsPiecesOnly() {
      KpiCard before = compared(Layout.TREND_BESIDE);
      RichTitle title = KpiCardLayouts.build(before);
      TextRun mine = new TextRun("r1", "mine");
      title.getCells().get(0).getRuns().add(mine);
      Font font = new Font("Arial", Font.PLAIN, 17);
      title.getRun("change").setFont(font);
      title.getRun("change").setForeground(RunColor.fixed(Color.PINK));
      title.getRun("direction").setHighlightGroup(null);
      KpiCardLayouts.removePiece(title, "compareLabel");
      assertTrue(KpiCardLayouts.isEdited(title, before));

      KpiCard after = before.clone();
      after.setLabel("Sales");
      after.setPolarity(Polarity.HIGHER_WORSE);
      after.setChangeDisplay(ChangeDisplay.BOTH);
      after.setCompareLabel("vs plan");
      after.setTargetDisplay(TargetDisplay.DIFFERENCE);
      KpiCardLayouts.update(title, before, after);

      assertEquals("Sales", value(title, "label"));
      assertEquals("=card.change", value(title, "change"));
      assertNull(((TextRun) title.getRun("change")).getFormat());
      assertTrue(((TextRun) title.getRun("change")).isSigned());
      assertEquals("=card.change", title.getRun("direction").getDriver().getDValue());
      assertEquals(font, title.getRun("change").getFont());
      assertEquals(RunColor.fixed(Color.PINK), title.getRun("change").getForeground());
      assertTrue(Polarity.HIGHER_WORSE.isSeeded(title.getRun("change").getHighlightGroup()));
      assertNull(title.getRun("direction").getHighlightGroup(), "the author's");
      assertFalse(KpiCardLayouts.hasPiece(title, "compareLabel"), "deleted by the author");
      assertSame(mine, title.getRun("r1"));
      assertInstanceOf(TextRun.class, title.getRun("target"));
      assertFalse(title.getRun("targetLabel").isBreakBefore());
      assertEquals("0,0:label,r1 1,0:value,unit 2,0:direction,change,percent " +
                      "3,0:target,targetLabel", cells(title));

      KpiCardLayouts.addPiece(title, after, "compareLabel");
      assertEquals("vs plan", value(title, "compareLabel"));
      KpiCardLayouts.addPiece(title, after, "compareLabel");
      assertTrue(cells(title).contains("direction,change,percent,compareLabel"), cells(title));

      KpiCard none = after.clone();
      none.setComparison(Comparison.NONE);
      none.setTargetValue(null);
      KpiCardLayouts.update(title, after, none);
      assertEquals("0,0:label,r1 1,0:value,unit 2,0: 3,0:", cells(title));
      KpiCardLayouts.update(title, none, after);
      assertEquals("0,0:label,r1 1,0:value,unit 2,0:direction,change,percent,compareLabel " +
                      "3,0:target,targetLabel", cells(title));
   }

   @ParameterizedTest
   @EnumSource(Layout.class)
   void theFormReachesTheIconAndTheTrendOfAnEditedCard(Layout layout) {
      KpiCard before = pictured(layout);
      RichTitle title = KpiCardLayouts.build(before);
      IconRun icon = (IconRun) title.getRun("icon");
      icon.setSize(24);
      icon.setForeground(RunColor.fixed(Color.PINK));
      TrendRun trend = (TrendRun) title.getRun("trend");
      trend.setWidth(80);
      trend.setHeight(20);

      KpiCard after = before.clone();
      after.setIcon("bell");
      after.setIconCircle(true);
      after.setTrend(Trend.BARS);
      after.setTrendEndDot(false);
      KpiCardLayouts.update(title, before, after);
      assertSame(icon, title.getRun("icon"));
      assertEquals("bell", icon.getIconName());
      assertTrue(icon.isCircle());
      assertEquals(24, icon.getSize());
      assertEquals(RunColor.fixed(Color.PINK), icon.getForeground());
      assertSame(trend, title.getRun("trend"));
      assertEquals(TrendRun.Type.BARS, trend.getType());
      assertFalse(trend.isEndDot());
      assertEquals("80x20", trend.getWidth() + "x" + trend.getHeight());

      // one the author changed stays until its own setting changes
      trend.setType(TrendRun.Type.LINE);
      KpiCard labeled = after.clone();
      labeled.setIcon("flag");
      KpiCardLayouts.update(title, after, labeled);
      assertEquals("flag", icon.getIconName());
      assertEquals(TrendRun.Type.LINE, trend.getType());

      String full = cells(title);
      KpiCard none = labeled.clone();
      none.setIcon(null);
      none.setTrend(Trend.NONE);
      KpiCardLayouts.update(title, labeled, none);
      assertFalse(KpiCardLayouts.hasPiece(title, "icon") ||
                     KpiCardLayouts.hasPiece(title, "trend"));
      KpiCardLayouts.update(title, none, labeled);
      assertEquals(full, cells(title), "back in their places");
   }

   @Test
   void anUntouchedCardFollowsTheIconAndTheTrend() {
      KpiCard before = pictured(Layout.TREND_BESIDE);
      RichTitle title = KpiCardLayouts.build(before);
      KpiCard after = before.clone();
      after.setTrend(Trend.NONE);
      after.setIcon("no-such-icon");
      KpiCardLayouts.update(title, before, after);
      assertEquals(KpiCardLayouts.build(after), title);
      assertEquals(1, title.getColumns().size());
      assertEquals("no-such-icon", ((IconRun) title.getRun("icon")).getIconName());
   }

   @Test
   void advancedIconAndTrendGoBackIntoTheSettings() {
      KpiCard card = pictured(Layout.TREND_BELOW);
      RichTitle title = KpiCardLayouts.build(card);
      KpiCardLayouts.readBack(card, title);
      assertEquals(pictured(Layout.TREND_BELOW), card, "nothing was changed");

      IconRun icon = (IconRun) title.getRun("icon");
      icon.setIconName("heart");
      icon.setCircle(true);
      TrendRun trend = (TrendRun) title.getRun("trend");
      trend.setEndDot(false);

      for(Trend type : List.of(Trend.LINE, Trend.AREA, Trend.BARS)) {
         trend.setType(TrendRun.Type.valueOf(type.name()));
         KpiCardLayouts.readBack(card, title);
         assertEquals(type, card.getTrend());
      }

      assertEquals("heart", card.getIcon());
      assertTrue(card.isIconCircle());
      assertFalse(card.isTrendEndDot());
      assertFalse(KpiCardLayouts.isEdited(title, card), "both agree");

      // a deleted piece says nothing about its setting
      KpiCardLayouts.removePiece(title, "icon");
      KpiCardLayouts.removePiece(title, "trend");
      KpiCardLayouts.readBack(card, title);
      assertEquals("heart", card.getIcon());
      assertEquals(Trend.BARS, card.getTrend());

      // an icon taken away in Advanced can be chosen again
      KpiCard before = pictured(Layout.TREND_BELOW);
      title = KpiCardLayouts.build(before);
      ((IconRun) title.getRun("icon")).setIconName("");
      KpiCardLayouts.readBack(before, title);
      assertNull(before.getIcon());
      KpiCard after = before.clone();
      after.setIcon("bell");
      KpiCardLayouts.update(title, before, after);
      assertEquals("bell", ((IconRun) title.getRun("icon")).getIconName());
   }

   private static String value(RichTitle title, String id) {
      return ((TextRun) title.getRun(id)).getValue().getDValue();
   }

   @Test
   void aPieceWithoutAPlaceGetsALastRow() {
      KpiCard before = new KpiCard();
      RichTitle title = KpiCardLayouts.build(before);
      title.getCells().get(0).getRuns().add(new TextRun("r1", "mine"));
      KpiCard after = compared(Layout.TREND_BESIDE);
      KpiCardLayouts.update(title, before, after);
      assertEquals("0,0:value,unit,r1 1,0:label 2,0:direction,change,compareLabel " +
                      "3,0:target,targetLabel", cells(title));
      assertEquals(4, title.getRows().size());

      // beside the value when the column is there
      before = compared(Layout.CHANGE_BESIDE);
      title = KpiCardLayouts.build(before);
      title.getCells().removeIf(cell -> cell.getCol() == 1);
      KpiCardLayouts.addPiece(title, before, "change");
      assertTrue(cells(title).endsWith("1,1:change"), cells(title));
      title.getColumns().remove(1);
      title.getCells().removeIf(cell -> cell.getCol() == 1);
      KpiCardLayouts.addPiece(title, before, "change");
      assertTrue(cells(title).endsWith("3,0:change"), cells(title));
   }

   @Test
   void advancedTextsGoBackIntoTheSettings() {
      KpiCard card = compared(Layout.CENTRED);
      RichTitle title = KpiCardLayouts.build(card);
      KpiCardLayouts.readBack(card, title);
      assertEquals(compared(Layout.CENTRED), card);
      ((TextRun) title.getRun("label")).setValue("$(p)");
      ((TextRun) title.getRun("unit")).setValue("");
      ((TextRun) title.getRun("compareLabel")).setValue("vs plan");
      KpiCardLayouts.readBack(card, title);
      assertEquals("$(p)", card.getLabel());
      assertNull(card.getUnit());
      assertEquals("vs plan", card.getCompareLabel());
   }
}
