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

import inetsoft.uql.ConditionItem;
import inetsoft.uql.ConditionList;
import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.adhoc.model.FontInfo;
import inetsoft.web.adhoc.model.FormatInfoModel;
import inetsoft.web.binding.drm.AttributeRefModel;
import inetsoft.web.binding.drm.ColumnRefModel;
import inetsoft.web.binding.service.DataRefModelFactoryService;
import inetsoft.web.composer.model.condition.ConditionUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Font;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Converts between the stored rich title and its editable draft.
 */
public final class RichTitleDrafts {
   private RichTitleDrafts() {
   }

   public static RichTitleDraft fromRichTitle(RichTitle title) {
      RichTitleDraft draft = new RichTitleDraft();
      draft.setRunIdMark(title.getEffectiveRunIdMark());
      draft.setAltText(title.getAltTextValue());
      draft.setInfoFootnote(title.isInfoFootnote());

      for(TitleColumn column : title.getColumns()) {
         RichTitleDraft.Column c = new RichTitleDraft.Column();
         c.setWidth(column.getWidth().name());
         c.setAlign(column.getAlign().name());
         draft.getColumns().add(c);
      }

      for(TitleRow row : title.getRows()) {
         RichTitleDraft.Row r = new RichTitleDraft.Row();
         r.setHeight(row.getHeight());
         r.setVAlign(row.getVAlign().name());
         draft.getRows().add(r);
      }

      Map<TitleRun, String> names = title.runNames();

      for(TitleCell cell : title.getCells()) {
         draft.getCells().add(fromCell(cell, names));
      }

      return draft;
   }

   private static RichTitleDraft.Cell fromCell(TitleCell cell, Map<TitleRun, String> names) {
      RichTitleDraft.Cell c = new RichTitleDraft.Cell();
      c.setRow(cell.getRow());
      c.setCol(cell.getCol());
      c.setRowSpan(cell.getRowSpan());
      c.setColSpan(cell.getColSpan());
      c.setHideWhenNarrow(cell.isHideWhenNarrow());
      c.setWrap(cell.getMaxLines() == 2);
      c.setAlign(cell.getAlign() == null ? null : cell.getAlign().name());
      c.setVAlign(cell.getVAlign() == null ? null : cell.getVAlign().name());
      CellBox box = cell.getBox();

      if(box != null) {
         RichTitleDraft.Box b = new RichTitleDraft.Box();
         b.setBackground(box.getBackground() == null ? null : box.getBackground().toAttribute());
         b.setForeground(box.getForeground() == null ? null : box.getForeground().toAttribute());
         b.setRadius(box.getRadius());
         b.setFill(box.isFill());
         Insets p = box.getPadding();
         RichTitleDraft.Padding padding = new RichTitleDraft.Padding();
         padding.setTop(p.top);
         padding.setLeft(p.left);
         padding.setBottom(p.bottom);
         padding.setRight(p.right);
         b.setPadding(padding);
         b.setId(box.getId());
         b.setFollow(box.getFollow());
         b.setDriver(box.getDriver() == null ? null : box.getDriver().getDValue());
         b.setHighlights(fromRules(box.getHighlightGroup()));
         c.setBox(b);
      }

      for(TitleRun run : cell.getRuns()) {
         RichTitleDraft.Run r = run instanceof TextRun ? fromRun((TextRun) run) :
            run instanceof SymbolRun ? fromSymbol((SymbolRun) run) :
            run instanceof KeyRun ? fromKey((KeyRun) run) :
            run instanceof ProgressRun ? fromProgress((ProgressRun) run) :
            run instanceof IconRun ? fromIcon((IconRun) run) :
            run instanceof TrendRun ? fromTrend((TrendRun) run) : null;

         if(r != null) {
            r.setName(names.get(run));
            c.getRuns().add(r);
         }
      }

      return c;
   }

   // a key's colour is never a series
   private static RichTitleDraft.Run fromKey(KeyRun run) {
      RichTitleDraft.Run r = new RichTitleDraft.Run();
      r.setType("key");
      r.setId(run.getId());
      r.setFont(run.getFont() == null ? null : new FontInfo(run.getFont()));
      RunColor color = run.getForeground();
      r.setForeground(color == null || color.getSeries() != null ? null : color.toAttribute());
      r.setBreakBefore(run.isBreakBefore());
      return r;
   }

   // the bar's fill is its foreground
   private static RichTitleDraft.Run fromProgress(ProgressRun run) {
      RichTitleDraft.Run r = new RichTitleDraft.Run();
      copyCommon(run, r);
      r.setType("progress");
      r.setValue(run.getValue().getDValue() == null ? "" : run.getValue().getDValue());
      r.setTarget(run.getTarget().getDValue() == null ? "" : run.getTarget().getDValue());
      r.setBarWidth(run.getBarWidth());
      r.setBarHeight(run.getBarHeight());
      r.setTrack(attribute(run.getTrack()));
      String nullText = run.getNullText();
      r.setNullText(TextRun.DEFAULT_NULL_TEXT.equals(nullText) ? null : nullText);
      return r;
   }

   // the stored name, also one that draws nothing
   private static RichTitleDraft.Run fromIcon(IconRun run) {
      RichTitleDraft.Run r = new RichTitleDraft.Run();
      copyCommon(run, r);
      r.setType("icon");
      r.setIcon(run.getIconName());
      r.setIconSize(run.getSize());
      r.setIconCircle(run.isCircle());
      return r;
   }

   private static RichTitleDraft.Run fromTrend(TrendRun run) {
      RichTitleDraft.Run r = new RichTitleDraft.Run();
      copyCommon(run, r);
      r.setType("trend");
      r.setTrendType(run.getType().name());
      r.setEndDot(run.isEndDot());
      r.setTrendWidth(run.getWidth());
      r.setTrendHeight(run.getHeight());
      return r;
   }

   private static RichTitleDraft.Run fromSymbol(SymbolRun run) {
      RichTitleDraft.Run r = new RichTitleDraft.Run();
      r.setType("symbol");
      r.setId(run.getId());
      r.setValue("");
      r.setShape(run.getShape().name());
      r.setTooltip(run.getTooltipValue());
      copyCommon(run, r);
      return r;
   }

   private static void copyCommon(TitleRun run, RichTitleDraft.Run r) {
      r.setId(run.getId());
      r.setDriver(run.getDriver() == null ? null : run.getDriver().getDValue());
      r.setFont(run.getFont() == null ? null : new FontInfo(run.getFont()));
      r.setForeground(run.getForeground() == null ? null : run.getForeground().toAttribute());
      r.setBreakBefore(run.isBreakBefore());
      r.setHideWhenEmpty(run.isHideWhenEmpty());
      r.setHighlights(fromRules(run.getHighlightGroup()));
   }

   private static List<RichTitleDraft.Rule> fromRules(RunHighlightGroup group) {
      List<RichTitleDraft.Rule> rules = new ArrayList<>();

      if(group != null) {
         for(RunHighlight rule : group.getRules()) {
            RichTitleDraft.Rule r = new RichTitleDraft.Rule();
            r.setName(rule.getName());
            r.setConditions(toModel(rule));
            r.setForeground(attribute(rule.getRunForeground()));
            r.setBackground(attribute(rule.getRunBackground()));
            r.setFont(rule.getFont() == null ? null : new FontInfo(rule.getFont()));
            rules.add(r);
         }
      }

      return rules;
   }

   // a list the dialog can't show, such as a malformed one, goes as no condition
   private static Object[] toModel(RunHighlight rule) {
      ConditionList list = rule.getConditionGroup();

      if(list == null) {
         return new Object[0];
      }

      try {
         return ConditionUtil.fromConditionListToModel(list, REFS);
      }
      catch(RuntimeException ex) {
         LOG.warn("Rich title rule \"{}\" could not be written", rule.getName(), ex);
         return new Object[0];
      }
   }

   private static String attribute(RunColor color) {
      return color == null ? null : color.toAttribute();
   }

   /**
    * Fills what every run kind shares. The driver is kept whenever set; info symbols clear it
    * afterwards.
    */
   private static void applyCommon(RichTitleDraft.Run r, TitleRun run) {
      run.setName(r.getName());
      RunHighlightGroup group = toRules(r.getHighlights());
      run.setHighlightGroup(group);
      run.setHideWhenEmpty(r.isHideWhenEmpty());
      run.setDriver(r.getDriver());
      run.setBreakBefore(r.isBreakBefore());
      run.setForeground(run instanceof BadgeRun || run instanceof KeyRun ||
                           run instanceof ProgressRun || run instanceof IconRun ||
                           run instanceof TrendRun ?
                           plainColor(r.getForeground()) : RunColor.parse(r.getForeground()));
      run.setFont(toFont(r.getFont()));
   }

   /**
    * @return the colour, or null when it is missing, unrecognised or follows a series, which
    *         only a text run's or a symbol's own colour may.
    */
   private static RunColor plainColor(String text) {
      RunColor color = RunColor.parse(text);
      return color == null || color.getSeries() != null ? null : color;
   }

   /**
    * @return the rules that have a condition, the first of each name, or null for none.
    */
   private static RunHighlightGroup toRules(List<RichTitleDraft.Rule> rules) {
      if(rules == null) {
         return null;
      }

      RunHighlightGroup group = new RunHighlightGroup();

      for(RichTitleDraft.Rule r : rules) {
         RunHighlight rule = r == null ? null : toRule(r);

         if(rule != null && group.getHighlight(rule.getName()) == null) {
            group.addHighlight(rule.getName(), rule);
         }
      }

      return group.isEmpty() ? null : group;
   }

   /**
    * @return the rule, or null when it has no name or no condition that converts.
    */
   private static RunHighlight toRule(RichTitleDraft.Rule r) {
      Object[] conditions = r.getConditions();

      if(r.getName() == null || conditions == null || conditions.length == 0) {
         return null;
      }

      ConditionList list;

      try {
         list = ConditionUtil.fromModelToConditionList(conditions, null, null, null);
      }
      catch(Exception ex) {
         LOG.warn("Rich title rule \"{}\" could not be read", r.getName(), ex);
         return null;
      }

      if(list == null || list.getSize() == 0) {
         return null;
      }

      // every condition tests the driver, whatever field the draft names
      for(int i = 0; i < list.getSize(); i++) {
         if(list.getItem(i) instanceof ConditionItem item && item.getXCondition() != null) {
            item.setAttribute(RunHighlightGroup.driverRef(item.getXCondition().getType()));
         }
      }

      RunHighlight rule = new RunHighlight();
      rule.setName(r.getName());
      rule.setConditionGroup(list);
      rule.setRunForeground(plainColor(r.getForeground()));
      rule.setRunBackground(plainColor(r.getBackground()));
      rule.setFont(toFont(r.getFont()));
      return rule;
   }

   private static RichTitleDraft.Run fromRun(TextRun run) {
      RichTitleDraft.Run r = new RichTitleDraft.Run();
      copyCommon(run, r);

      if(run instanceof BadgeRun) {
         BadgeRun badge = (BadgeRun) run;
         r.setType("badge");
         r.setShape(badge.getLeading() == null ? null : badge.getLeading().name());
         r.setBackground(badge.getBackground() == null ? null : badge.getBackground().toAttribute());
         r.setPolarity(badge.getPolarity() == null ? null : badge.getPolarity().name());
         r.setShowStateWord(badge.isShowStateWord());
         r.setLeadingDriver(badge.getLeadingDriver() == null ?
                               null : badge.getLeadingDriver().getDValue());
      }
      else {
         r.setType("text");
         r.setSource(run.getSource());
      }

      r.setValueRun(run.isValueRun());
      r.setSpaceBefore(run.isSpaceBefore());
      r.setSigned(run.isSigned());
      r.setValue(run.getValue().getDValue() == null ? "" : run.getValue().getDValue());
      String nullText = run.getNullText();
      r.setNullText(TextRun.DEFAULT_NULL_TEXT.equals(nullText) ? null : nullText);
      XFormatInfo format = run.getFormat();

      if(format != null) {
         FormatInfoModel m = new FormatInfoModel();
         m.setFormat(format.getFormat());
         m.setFormatSpec(format.getFormatSpec());
         m.fixDateSpec(format.getFormat(), format.getFormatSpec());
         r.setFormat(m);
      }

      return r;
   }

   /**
    * Converts a title's draft. Negative sizes become 0, and a draft past the size bounds loses its
    * excess columns, rows, cells and runs. Only a footer has runs with a source.
    */
   public static RichTitle toRichTitle(RichTitleDraft draft) {
      RichTitle title = convert(draft);

      for(TitleRun run : title.getRuns()) {
         if(run instanceof TextRun text) {
            text.setSource(null);
         }
      }

      return title;
   }

   private static RichTitle convert(RichTitleDraft draft) {
      RichTitle title = new RichTitle();

      if(draft == null) {
         return title;
      }

      if(draft.getColumns() != null) {
         for(RichTitleDraft.Column c : draft.getColumns()) {
            if(c != null && title.getColumns().size() < MAX_COLUMNS) {
               title.getColumns().add(new TitleColumn(
                  parseEnum(TitleColumn.Width.class, c.getWidth(), TitleColumn.Width.AUTO),
                  parseEnum(TitleColumn.Align.class, c.getAlign(), TitleColumn.Align.START)));
            }
         }
      }

      if(draft.getRows() != null) {
         for(RichTitleDraft.Row r : draft.getRows()) {
            if(r != null && title.getRows().size() < MAX_ROWS) {
               title.getRows().add(new TitleRow(
                  Math.max(0, r.getHeight()),
                  parseEnum(TitleRow.VAlign.class, r.getVAlign(), TitleRow.VAlign.BASELINE)));
            }
         }
      }

      if(draft.getCells() != null) {
         int runs = 0;

         for(RichTitleDraft.Cell c : draft.getCells()) {
            if(c != null && title.getCells().size() < MAX_CELLS) {
               TitleCell cell = toCell(c, MAX_RUNS - runs);
               runs += cell.getRuns().size();
               title.getCells().add(cell);
            }
         }
      }

      title.setRunIdMark(draft.getRunIdMark());
      title.setAltTextValue(draft.getAltText());
      title.setInfoFootnote(draft.isInfoFootnote());
      title.repairRunIds();
      settleNames(title);
      return title;
   }

   /**
    * Leaves a repeated name to its first run, and clears every name when the runs would have the
    * same names without them.
    */
   private static void settleNames(RichTitle title) {
      List<TitleRun> runs = title.getRuns();
      List<String> stored = new ArrayList<>();
      Set<String> used = new HashSet<>();

      for(TitleRun run : runs) {
         if(run.getName() != null && !used.add(run.getName())) {
            run.setName(null);
         }

         stored.add(run.getName());
      }

      List<String> names = effectiveNames(title);
      runs.forEach(run -> run.setName(null));

      if(!names.equals(effectiveNames(title))) {
         for(int i = 0; i < runs.size(); i++) {
            runs.get(i).setName(stored.get(i));
         }
      }
   }

   private static List<String> effectiveNames(RichTitle title) {
      Map<TitleRun, String> names = title.runNames();
      return title.getRuns().stream().map(names::get).toList();
   }

   private static TitleCell toCell(RichTitleDraft.Cell c, int maxRuns) {
      TitleCell cell = new TitleCell(c.getRow(), c.getCol());
      cell.setRowSpan(Math.max(1, c.getRowSpan()));
      cell.setColSpan(Math.max(1, c.getColSpan()));
      cell.setHideWhenNarrow(c.isHideWhenNarrow());
      cell.setMaxLines(c.isWrap() ? 2 : 1);
      cell.setAlign(parseEnum(TitleColumn.Align.class, c.getAlign(), null));
      cell.setVAlign(parseEnum(TitleCell.VAlign.class, c.getVAlign(), null));
      RichTitleDraft.Box b = c.getBox();

      if(b != null) {
         CellBox box = new CellBox();
         box.setBackground(plainColor(b.getBackground()));
         box.setForeground(plainColor(b.getForeground()));
         box.setRadius(Math.max(0, b.getRadius()));
         box.setFill(b.isFill());
         box.setId(b.getId());
         box.setFollow(b.getFollow());
         box.setDriver(b.getDriver());
         box.setHighlightGroup(toRules(b.getHighlights()));

         if(b.getPadding() != null) {
            RichTitleDraft.Padding p = b.getPadding();
            box.setPadding(new Insets(Math.max(0, p.getTop()), Math.max(0, p.getLeft()),
                                      Math.max(0, p.getBottom()), Math.max(0, p.getRight())));
         }

         cell.setBox(box);
      }

      if(c.getRuns() != null) {
         for(RichTitleDraft.Run r : c.getRuns()) {
            if(cell.getRuns().size() >= maxRuns) {
               break;
            }

            if(r == null) {
               continue;
            }

            if("badge".equals(r.getType())) {
               BadgeRun badge = new BadgeRun(r.getId(), r.getValue() == null ? "" : r.getValue());
               SymbolShape leading = SymbolShape.of(r.getShape(), null);
               // an info symbol never leads a badge
               badge.setLeading(leading == SymbolShape.INFO ? null : leading);
               badge.setBackground(plainColor(r.getBackground()));
               boolean auto = badge.getLeading() == SymbolShape.AUTO;
               badge.setPolarity(parseEnum(Polarity.class, r.getPolarity(), null));
               badge.setShowStateWord(r.isShowStateWord());
               badge.setLeadingDriver(auto ? r.getLeadingDriver() : null);
               cell.getRuns().add(fillText(badge, r));
            }
            else if("symbol".equals(r.getType())) {
               SymbolRun symbol = new SymbolRun(r.getId(), SymbolShape.of(r.getShape(),
                                                                          SymbolShape.AUTO));
               applyCommon(r, symbol);

               // only an info symbol has a tooltip; it has no driver, so no rule either
               if(symbol.getShape() == SymbolShape.INFO) {
                  symbol.setTooltipValue(r.getTooltip());
                  symbol.setDriver(null);
                  symbol.setHideWhenEmpty(false);
                  symbol.setHighlightGroup(null);
               }

               cell.getRuns().add(symbol);
            }
            else if("text".equals(r.getType())) {
               cell.getRuns().add(fillText(
                  new TextRun(r.getId(), r.getValue() == null ? "" : r.getValue()), r));
            }
            else if("key".equals(r.getType())) {
               KeyRun key = new KeyRun(r.getId());
               applyCommon(r, key);
               cell.getRuns().add(key);
            }
            else if("progress".equals(r.getType())) {
               ProgressRun bar = new ProgressRun(r.getId(),
                                                 r.getValue() == null ? "" : r.getValue(),
                                                 r.getTarget() == null ? "" : r.getTarget());
               applyCommon(r, bar);
               // the setters keep the sizes in range
               bar.setBarWidth(r.getBarWidth() == null ? ProgressRun.FILL : r.getBarWidth());
               bar.setBarHeight(r.getBarHeight() == null ?
                                   ProgressRun.DEFAULT_HEIGHT : r.getBarHeight());
               bar.setTrack(plainColor(r.getTrack()));
               bar.setNullText(r.getNullText());
               cell.getRuns().add(bar);
            }
            else if("icon".equals(r.getType())) {
               IconRun icon = new IconRun(r.getId(), r.getIcon());
               applyCommon(r, icon);
               // the setter keeps the size in range
               icon.setSize(r.getIconSize() == null ? IconRun.DEFAULT_SIZE : r.getIconSize());
               icon.setCircle(Boolean.TRUE.equals(r.getIconCircle()));
               cell.getRuns().add(icon);
            }
            else if("trend".equals(r.getType())) {
               TrendRun trend = new TrendRun(r.getId(), parseEnum(
                  TrendRun.Type.class, r.getTrendType(), TrendRun.Type.AREA));
               applyCommon(r, trend);
               trend.setEndDot(!Boolean.FALSE.equals(r.getEndDot()));
               // the setters keep the sizes in range
               trend.setWidth(r.getTrendWidth() == null ? TrendRun.FILL : r.getTrendWidth());
               trend.setHeight(r.getTrendHeight() == null ?
                                  TrendRun.DEFAULT_HEIGHT : r.getTrendHeight());
               cell.getRuns().add(trend);
            }
         }
      }

      return cell;
   }

   private static TextRun fillText(TextRun run, RichTitleDraft.Run r) {
      applyCommon(r, run);
      run.setNullText(r.getNullText());
      run.setValueRun(r.isValueRun());
      run.setSpaceBefore(r.isSpaceBefore());
      run.setSigned(r.isSigned());
      run.setSource(r.getSource());
      FormatInfoModel m = r.getFormat();

      if(m != null && m.getFormat() != null && !m.getFormat().isEmpty()) {
         String spec = XConstants.DATE_FORMAT.equals(m.getFormat()) && m.getDateSpec() != null &&
            !"Custom".equals(m.getDateSpec()) ? m.getDateSpec() : m.getFormatSpec();
         run.setFormat(new XFormatInfo(
            FormatInfoModel.getDurationFormat(m.getFormat(), m.isDurationPadZeros()), spec));
      }

      return run;
   }

   /**
    * @return a draft of a single text run called "title" holding the plain value.
    */
   public static RichTitleDraft fromPlain(String titleValue) {
      RichTitleDraft draft = new RichTitleDraft();
      RichTitleDraft.Column column = new RichTitleDraft.Column();
      column.setWidth(TitleColumn.Width.FILL.name());
      column.setAlign(TitleColumn.Align.START.name());
      draft.getColumns().add(column);
      RichTitleDraft.Row row = new RichTitleDraft.Row();
      row.setHeight(0);
      row.setVAlign(TitleRow.VAlign.BASELINE.name());
      draft.getRows().add(row);
      RichTitleDraft.Cell cell = new RichTitleDraft.Cell();
      RichTitleDraft.Run run = new RichTitleDraft.Run();
      run.setId("title");
      run.setName("title");
      run.setValue(titleValue == null ? "" : titleValue);
      cell.getRuns().add(run);
      draft.getCells().add(cell);
      return draft;
   }

   /**
    * @param footer a chart's footer, or null for none.
    * @return the draft of the footer, or of a new one that holds an empty text run.
    */
   public static RichTitleDraft fromFooter(RichTitle footer) {
      RichTitle copy = footer == null ? new RichTitle() : footer.clone();

      if(footer == null) {
         copy.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
         TitleCell cell = new TitleCell(0, 0);
         cell.getRuns().add(new TextRun("r1", ""));
         copy.getCells().add(cell);
      }

      limitFooter(copy);
      return fromRichTitle(copy);
   }

   /**
    * Converts a draft to a footer, without what a footer can't have.
    * @return the footer, or null when it would show nothing.
    */
   public static RichTitle toFooter(RichTitleDraft draft) {
      RichTitle footer = convert(draft);
      limitFooter(footer);
      return footer.getRuns().stream().allMatch(RichTitleDrafts::isBlank) ? null : footer;
   }

   private static boolean isBlank(TitleRun run) {
      String value = run instanceof TextRun text && text.getSource() == null ?
         text.getValue().getDValue() : null;
      return value != null && value.isBlank();
   }

   /**
    * Leaves a footer at most two rows of text and symbols, at the start and at the end.
    */
   private static void limitFooter(RichTitle footer) {
      // a cut run's id isn't used again
      footer.setRunIdMark(footer.getEffectiveRunIdMark());
      footer.getColumns().clear();
      footer.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      footer.getColumns().add(new TitleColumn(TitleColumn.Width.AUTO, TitleColumn.Align.END));
      List<TitleRow> rows = footer.getRows();

      if(rows.size() > TitleFooter.MAX_ROWS) {
         rows.subList(TitleFooter.MAX_ROWS, rows.size()).clear();
      }

      footer.getCells().removeIf(cell -> !footer.isInGrid(cell));

      for(TitleCell cell : footer.getCells()) {
         cell.setRowSpan(Math.min(cell.getRowSpan(), rows.size() - cell.getRow()));
         cell.setColSpan(Math.min(cell.getColSpan(),
                                  footer.getColumns().size() - cell.getCol()));
         cell.setAlign(null);
         cell.setBox(null);
         cell.setHideWhenNarrow(false);
         cell.getRuns().removeIf(run -> !TitleFooter.isShown(run));

         for(TitleRun run : cell.getRuns()) {
            // scripts can't reach a footer
            run.setName(null);
            run.setBreakBefore(false);

            if(run.getSeries() != null) {
               run.setForeground(null);
            }

            if("title".equals(run.getId())) {
               run.setId(null);
            }
         }
      }

      footer.setInfoFootnote(false);
      footer.repairRunIds();
   }

   /**
    * @return the font, or null when there is none or it is malformed.
    */
   private static Font toFont(FontInfo info) {
      if(info == null) {
         return null;
      }

      try {
         return info.toFont();
      }
      catch(RuntimeException ex) {
         return null;
      }
   }

   private static <E extends Enum<E>> E parseEnum(Class<E> type, String text, E def) {
      if(text == null) {
         return def;
      }

      try {
         return Enum.valueOf(type, text.toUpperCase(Locale.ROOT));
      }
      catch(IllegalArgumentException ex) {
         return def;
      }
   }

   // writes the models of a rule's driver field
   private static DataRefModelFactoryService refs() {
      ColumnRefModel.ColumnRefModelFactory columns = new ColumnRefModel.ColumnRefModelFactory();
      DataRefModelFactoryService refs = new DataRefModelFactoryService(
         List.of(columns, new AttributeRefModel.AttributeRefModelFactory()));
      columns.setDataRefModelFactoryService(refs);
      return refs;
   }

   // far above the dialog's caps; only guard the server against an oversized request
   private static final int MAX_ROWS = 100;
   private static final int MAX_COLUMNS = 100;
   private static final int MAX_CELLS = 1000;
   private static final int MAX_RUNS = 1000;
   private static final DataRefModelFactoryService REFS = refs();
   private static final Logger LOG = LoggerFactory.getLogger(RichTitleDrafts.class);
}
