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
package inetsoft.uql.viewsheet.internal.kpicard;

import inetsoft.report.StyleFont;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;

import java.awt.Font;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

import static inetsoft.uql.viewsheet.internal.kpicard.KpiCardNames.*;

/**
 * Builds the pieces of a KPI card from its settings, and changes them one by one.
 */
public final class KpiCardLayouts {
   private KpiCardLayouts() {
   }

   /**
    * Builds the untouched card of the settings.
    */
   public static RichTitle build(KpiCard card) {
      Map<String, TitleRun> runs = new LinkedHashMap<>();

      for(String id : pieces(card)) {
         TitleRun run = run(card, id);

         if(run != null) {
            runs.put(id, run);
         }
      }

      Layout layout = card.getLayout();
      boolean change = runs.containsKey(CHANGE_RUN);
      boolean trend = runs.containsKey(TREND_RUN);
      // the second column is there only for what stands in it
      boolean beside = layout == Layout.TREND_BESIDE && trend ||
         layout == Layout.CHANGE_BESIDE && change;
      int columns = beside ? 2 : 1;
      RichTitle title = new RichTitle();

      if(beside) {
         title.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.START));
         title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.END));
      }
      else {
         title.getColumns().add(new TitleColumn(
            TitleColumn.Width.FILL, layout == Layout.CENTRED ? TitleColumn.Align.CENTER :
            TitleColumn.Align.START));
      }

      addRow(title, columns, runs, HEAD);
      TitleCell value = addRow(title, 1, runs, MAIN);

      if(layout == Layout.CHANGE_BESIDE) {
         addCell(title, value.getRow(), 1, runs, CHANGE_LINE);
      }
      else {
         addRow(title, 1, runs, CHANGE_LINE);
      }

      if(layout == Layout.TREND_BESIDE) {
         TitleCell cell = addCell(title, value.getRow(), 1, runs, TREND_LINE);

         if(cell != null) {
            cell.setRowSpan(change ? 2 : 1);
            cell.setVAlign(TitleCell.VAlign.CENTER);
         }
      }

      addRow(title, columns, runs, TARGET_LINES);

      if(layout != Layout.TREND_BESIDE) {
         addRow(title, columns, runs, TREND_LINE);
      }

      return title;
   }

   // a new last row with the pieces of a cell, or null when none of them is there
   private static TitleCell addRow(RichTitle title, int colSpan, Map<String, TitleRun> runs,
                                   List<String> ids)
   {
      TitleCell cell = addCell(title, title.getRows().size(), 0, runs, ids);

      if(cell != null) {
         cell.setColSpan(colSpan);
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      }

      return cell;
   }

   private static TitleCell addCell(RichTitle title, int row, int col,
                                    Map<String, TitleRun> runs, List<String> ids)
   {
      TitleCell cell = new TitleCell(row, col);
      ids.stream().map(runs::get).filter(Objects::nonNull).forEach(cell.getRuns()::add);

      if(cell.getRuns().isEmpty()) {
         return null;
      }

      title.getCells().add(cell);
      return cell;
   }

   /**
    * Applies a change of the settings. An untouched title becomes the one of the new settings. In
    * an edited one only the pieces the change concerns get their new content and options, and no
    * font, colour, author's rule or other run changes. A piece the author deleted stays away
    * until the settings ask for it anew. A
    * changed layout is ignored: that needs {@link #build}.
    */
   public static void update(RichTitle title, KpiCard before, KpiCard after) {
      KpiCard next = after.clone();
      next.setLayout(before.getLayout());

      if(!isEdited(title, before)) {
         replace(title, build(next));
         return;
      }

      Set<String> old = pieces(before);
      Set<String> asked = pieces(next);

      for(String id : old) {
         if(!asked.contains(id)) {
            removePiece(title, id);
         }
      }

      for(String id : asked) {
         if(hasPiece(title, id)) {
            updatePiece(title, id, before, next);
         }
         else if(!old.contains(id)) {
            addPiece(title, next, id);
         }
      }
   }

   private static void replace(RichTitle title, RichTitle fresh) {
      title.getColumns().clear();
      title.getColumns().addAll(fresh.getColumns());
      title.getRows().clear();
      title.getRows().addAll(fresh.getRows());
      title.getCells().clear();
      title.getCells().addAll(fresh.getCells());
   }

   // what differs between the pieces of the two settings goes into the title's piece
   private static void updatePiece(RichTitle title, String id, KpiCard before, KpiCard after) {
      TitleRun was = run(before, id);
      TitleRun now = run(after, id);
      TitleRun run = title.getRun(id);

      if(was == null || now == null || was.equals(now)) {
         return;
      }

      if(was.getClass() != now.getClass()) {
         if(run.getClass() != now.getClass()) {
            now.setName(run.getName());
            now.setBreakBefore(run.isBreakBefore());

            for(TitleCell cell : title.getCells()) {
               cell.getRuns().replaceAll(other -> other == run ? now : other);
            }
         }

         return;
      }

      change(was, now, r -> r.getDriver() == null ? null : r.getDriver().getDValue(),
             run::setDriver);
      change(was, now, TitleRun::isBreakBefore, run::setBreakBefore);

      if(now instanceof TextRun && run instanceof TextRun text) {
         change(was, now, r -> ((TextRun) r).getValue().getDValue(), text::setValue);
         change(was, now, r -> ((TextRun) r).getFormat(), text::setFormat);
         change(was, now, r -> ((TextRun) r).isSigned(), text::setSigned);
      }
      else if(now instanceof IconRun && run instanceof IconRun icon) {
         change(was, now, r -> ((IconRun) r).getIconName(), icon::setIconName);
         change(was, now, r -> ((IconRun) r).isCircle(), icon::setCircle);
      }
      else if(now instanceof TrendRun && run instanceof TrendRun trend) {
         change(was, now, r -> ((TrendRun) r).getType(), trend::setType);
         change(was, now, r -> ((TrendRun) r).isEndDot(), trend::setEndDot);
      }

      Polarity polarity = polarity(before, id);

      if(polarity != polarity(after, id) && polarity.isSeeded(run.getHighlightGroup())) {
         run.setHighlightGroup(now.getHighlightGroup());
      }
   }

   private static <T> void change(TitleRun was, TitleRun now, Function<TitleRun, T> get,
                                  Consumer<T> set)
   {
      if(!Objects.equals(get.apply(was), get.apply(now))) {
         set.accept(get.apply(now));
      }
   }

   /**
    * @return true if the title is not the one {@link #build} makes.
    */
   public static boolean isEdited(RichTitle title, KpiCard card) {
      RichTitle fresh = build(card);

      if(fresh.equals(title)) {
         return false;
      }

      // a browser sends the zero of a seeded rule back as another type of number
      RichTitle same = title.clone();

      for(TitleRun run : same.getRuns()) {
         TitleRun other = run.getId() == null ? null : fresh.getRun(run.getId());
         Polarity polarity = polarity(card, run.getId());

         if(other != null && polarity.isSeeded(other.getHighlightGroup()) &&
            polarity.isSeeded(run.getHighlightGroup()))
         {
            run.setHighlightGroup(other.getHighlightGroup());
         }
      }

      return !fresh.equals(same);
   }

   /**
    * @return the IDs of the pieces the settings ask for, in the order they are built.
    */
   public static Set<String> pieces(KpiCard card) {
      Set<String> ids = new LinkedHashSet<>();
      boolean row = card.getMode() == Mode.ROW;
      boolean compared = row ? card.getPreviousColumn() != null :
         card.getComparison() != Comparison.NONE;
      boolean target = row && card.getTargetColumn() != null || card.isTargetTyped();
      add(ids, ICON_RUN, card.getIcon() != null);
      add(ids, LABEL_RUN, card.getLabel() != null);
      add(ids, VALUE_RUN, true);
      add(ids, UNIT_RUN, card.getUnit() != null);
      add(ids, DIRECTION_RUN, compared);
      add(ids, CHANGE_RUN, compared);
      add(ids, PERCENT_RUN, compared && card.getChangeDisplay() == ChangeDisplay.BOTH);
      add(ids, COMPARE_LABEL_RUN, compared);
      add(ids, TREND_RUN, card.getTrend() != Trend.NONE);
      add(ids, TARGET_RUN, target);
      add(ids, TARGET_LABEL_RUN, target);
      return ids;
   }

   private static void add(Set<String> ids, String id, boolean asked) {
      if(asked) {
         ids.add(id);
      }
   }

   public static boolean hasPiece(RichTitle title, String id) {
      return title.getRun(id) != null;
   }

   /**
    * Adds a piece the title doesn't have, at the place the layout gives it: with the pieces of
    * its cell, else in its own empty cell, else in a new last row. Does nothing when the title
    * has the piece or there is no run for it.
    */
   public static void addPiece(RichTitle title, KpiCard card, String id) {
      TitleRun run = hasPiece(title, id) ? null : run(card, id);

      if(run == null) {
         return;
      }

      RichTitle fresh = build(card);
      TitleCell place = cellOf(fresh, id);
      List<String> ids = place == null ? List.of(id) :
         place.getRuns().stream().map(TitleRun::getId).toList();

      for(String mate : ids) {
         TitleCell cell = cellOf(title, mate);

         if(cell != null) {
            insert(cell, run, ids);
            return;
         }
      }

      TitleCell cell = place == null ? null : freeCell(title, fresh, place);

      if(cell == null) {
         cell = new TitleCell(title.getRows().size(), 0);
         cell.setColSpan(Math.max(1, title.getColumns().size()));
         title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         title.getCells().add(cell);
      }

      cell.getRuns().add(run);
   }

   // before the next piece of the cell that is there
   private static void insert(TitleCell cell, TitleRun run, List<String> ids) {
      List<String> after = ids.subList(ids.indexOf(run.getId()) + 1, ids.size());
      int last = -1;

      for(int i = 0; i < cell.getRuns().size(); i++) {
         String id = cell.getRuns().get(i).getId();

         if(after.contains(id)) {
            cell.getRuns().add(i, run);
            return;
         }

         if(ids.contains(id)) {
            last = i;
         }
      }

      cell.getRuns().add(last + 1, run);
   }

   // the cell of the place when nothing is in it, or a new one there beside its row's pieces
   private static TitleCell freeCell(RichTitle title, RichTitle fresh, TitleCell place) {
      TitleCell cell = title.getCell(place.getRow(), place.getCol());

      if(cell != null && cell.getRuns().isEmpty()) {
         return cell;
      }

      for(TitleCell mate : fresh.getCells()) {
         TitleCell beside = mate == place || mate.getRow() != place.getRow() ? null :
            cellOf(title, mate.getRuns().get(0).getId());

         if(beside == null) {
            continue;
         }

         int row = beside.getRow();
         cell = title.getCell(row, place.getCol());

         if(cell != null) {
            return cell.getRuns().isEmpty() ? cell : null;
         }

         if(place.getCol() < title.getColumns().size() && !isCovered(title, row, place.getCol())) {
            cell = new TitleCell(row, place.getCol());
            cell.setVAlign(place.getVAlign());
            title.getCells().add(cell);
            return cell;
         }
      }

      return null;
   }

   private static boolean isCovered(RichTitle title, int row, int col) {
      return title.getCells().stream().anyMatch(
         cell -> cell.getRow() <= row && row < cell.getRow() + cell.getRowSpan() &&
            cell.getCol() <= col && col < cell.getCol() + cell.getColSpan());
   }

   private static TitleCell cellOf(RichTitle title, String id) {
      return title.getCells().stream()
         .filter(cell -> cell.getRuns().stream().anyMatch(run -> id.equals(run.getId())))
         .findFirst().orElse(null);
   }

   /**
    * Removes a piece and leaves its cell.
    */
   public static void removePiece(RichTitle title, String id) {
      for(TitleCell cell : title.getCells()) {
         cell.getRuns().removeIf(run -> id.equals(run.getId()));
      }
   }

   /**
    * Takes what an author changed in the pieces into the settings: texts, the icon and the trend.
    */
   public static void readBack(KpiCard card, RichTitle title) {
      if(title.getRun(LABEL_RUN) instanceof TextRun label) {
         card.setLabel(label.getValue().getDValue());
      }

      if(title.getRun(UNIT_RUN) instanceof TextRun unit) {
         card.setUnit(unit.getValue().getDValue());
      }

      if(title.getRun(COMPARE_LABEL_RUN) instanceof TextRun compare) {
         String text = compare.getValue().getDValue();
         card.setCompareLabel(cardValue(COMPARE_LABEL).equals(text) ? null : text);
      }

      if(title.getRun(ICON_RUN) instanceof IconRun icon) {
         card.setIcon(icon.getIconName());
         card.setIconCircle(icon.isCircle());
      }

      if(title.getRun(TREND_RUN) instanceof TrendRun trend) {
         card.setTrend(Trend.valueOf(trend.getType().name()));
         card.setTrendEndDot(trend.isEndDot());
      }
   }

   // null for a piece that can't be made
   private static TitleRun run(KpiCard card, String id) {
      TitleRun run = content(card, id);

      if(run != null) {
         // the name scripts and the dialog know the piece by
         run.setName(id);
      }

      return run;
   }

   private static TitleRun content(KpiCard card, String id) {
      boolean percent = card.getChangeDisplay() == ChangeDisplay.PERCENT;

      switch(id) {
      case ICON_RUN:
         IconRun icon = new IconRun(id, card.getIcon());
         icon.setFont(font(Font.PLAIN, TEXT_SIZE));
         icon.setCircle(card.isIconCircle());
         return icon;
      case LABEL_RUN:
         return text(id, card.getLabel(), Tone.MUTED, null);
      case VALUE_RUN:
         TextRun value = text(id, cardValue(VALUE), null, null);
         value.setFont(font(Font.BOLD, VALUE_SIZE));
         value.setValueRun(true);
         return value;
      case UNIT_RUN:
         return spaced(text(id, card.getUnit(), Tone.MUTED, cardValue(VALUE)));
      case DIRECTION_RUN:
         SymbolRun direction = new SymbolRun(id, SymbolShape.AUTO);
         direction.setFont(font(Font.PLAIN, TEXT_SIZE));
         direction.setDriver(changeDriver(card));
         direction.setHideWhenEmpty(true);
         return ruled(direction, card);
      case CHANGE_RUN:
         TextRun change =
            text(id, cardValue(percent ? PERCENT_CHANGE : CHANGE), null, changeDriver(card));
         change.setFont(font(Font.BOLD, TEXT_SIZE));
         change.setSigned(!percent);
         change.setValueRun(true);
         change.setFormat(percent ? new XFormatInfo(XConstants.DECIMAL_FORMAT, PERCENT) : null);
         return ruled(change, card);
      case PERCENT_RUN:
         TextRun both = text(id, cardValue(PERCENT_CHANGE), Tone.MUTED, null);
         both.setFormat(new XFormatInfo(XConstants.DECIMAL_FORMAT, PERCENT_IN_BRACKETS));
         both.setHideWhenEmpty(true);
         both.setValueRun(true);
         return spaced(both);
      case COMPARE_LABEL_RUN:
         return spaced(text(id, card.getCompareLabel() == null ? cardValue(COMPARE_LABEL) :
                               card.getCompareLabel(), Tone.MUTED, changeDriver(card)));
      case TREND_RUN:
         return trend(card);
      case TARGET_RUN:
         return target(card);
      case TARGET_LABEL_RUN:
         boolean progress = card.getTargetDisplay() == TargetDisplay.PROGRESS;
         TextRun label = text(id, cardValue(TARGET_LABEL), Tone.MUTED,
                              cardValue(progress ? TARGET_PERCENT : TARGET_CHANGE));
         label.setBreakBefore(progress);
         return spaced(label);
      default:
         return null;
      }
   }

   // the colour is the accent, so none is set here
   private static TitleRun trend(KpiCard card) {
      if(card.getTrend() == Trend.NONE) {
         return null;
      }

      TrendRun run = new TrendRun(TREND_RUN, TrendRun.Type.valueOf(card.getTrend().name()));
      run.setFont(font(Font.PLAIN, TEXT_SIZE));
      run.setEndDot(card.isTrendEndDot());
      return run;
   }

   // the bar hides itself without a value or a positive target
   private static TitleRun target(KpiCard card) {
      TitleRun run;

      if(card.getTargetDisplay() == TargetDisplay.PROGRESS) {
         run = new ProgressRun(TARGET_RUN, cardValue(VALUE), cardValue(TARGET));
      }
      else {
         TextRun difference = text(TARGET_RUN, cardValue(TARGET_CHANGE), null, null);
         difference.setSigned(true);
         difference.setValueRun(true);
         run = ruled(difference, card);
      }

      run.setHideWhenEmpty(true);
      return run;
   }

   private static TextRun text(String id, String value, Tone tone, String driver) {
      TextRun run = new TextRun(id, value == null ? "" : value);
      run.setFont(font(Font.PLAIN, TEXT_SIZE));
      run.setForeground(RunColor.tone(tone));
      run.setDriver(driver);
      run.setHideWhenEmpty(driver != null);
      return run;
   }

   private static TextRun spaced(TextRun run) {
      run.setSpaceBefore(true);
      return run;
   }

   // neutral until a rule makes it good or bad
   private static <T extends TitleRun> T ruled(T run, KpiCard card) {
      run.setForeground(RunColor.tone(Tone.NEUTRAL));
      run.setHighlightGroup(polarity(card, run.getId()).seededRules());
      return run;
   }

   private static Polarity polarity(KpiCard card, String id) {
      return TARGET_RUN.equals(id) && card.getTargetPolarity() != null ?
         card.getTargetPolarity() : card.getPolarity();
   }

   // the change, not the percentage, gives the direction; a percentage that can't be calculated
   // hides the line
   private static String changeDriver(KpiCard card) {
      return card.getChangeDisplay() == ChangeDisplay.PERCENT ?
         "=" + CARD + "." + PERCENT_CHANGE + " == null ? null : " + CARD + "." + CHANGE :
         cardValue(CHANGE);
   }

   // the default family stands for the object's
   private static Font font(int style, int size) {
      return new StyleFont(StyleFont.DEFAULT_FONT_FAMILY, style, size);
   }

   private static final int TEXT_SIZE = 12;
   private static final int VALUE_SIZE = 24;
   private static final String PERCENT = "#,##0.0%";
   // the second half keeps the minus sign inside the brackets
   private static final String PERCENT_IN_BRACKETS = "(#,##0.0%);(-#,##0.0%)";
   // the pieces that share a cell, in their order
   private static final List<String> HEAD = List.of(ICON_RUN, LABEL_RUN);
   private static final List<String> MAIN = List.of(VALUE_RUN, UNIT_RUN);
   private static final List<String> CHANGE_LINE =
      List.of(DIRECTION_RUN, CHANGE_RUN, PERCENT_RUN, COMPARE_LABEL_RUN);
   private static final List<String> TREND_LINE = List.of(TREND_RUN);
   private static final List<String> TARGET_LINES = List.of(TARGET_RUN, TARGET_LABEL_RUN);
}
