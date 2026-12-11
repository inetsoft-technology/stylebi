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

import inetsoft.uql.XConstants;
import inetsoft.uql.XFormatInfo;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.web.adhoc.model.FontInfo;
import inetsoft.web.adhoc.model.FormatInfoModel;

import java.awt.Font;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Converts between the stored rich title and its editable draft.
 */
public final class RichTitleDrafts {
   private RichTitleDrafts() {
   }

   public static RichTitleDraft fromRichTitle(RichTitle title) {
      RichTitleDraft draft = new RichTitleDraft();
      draft.setRunIdMark(title.getEffectiveRunIdMark());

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

      for(TitleCell cell : title.getCells()) {
         draft.getCells().add(fromCell(cell));
      }

      return draft;
   }

   private static RichTitleDraft.Cell fromCell(TitleCell cell) {
      RichTitleDraft.Cell c = new RichTitleDraft.Cell();
      c.setRow(cell.getRow());
      c.setCol(cell.getCol());
      c.setRowSpan(cell.getRowSpan());
      c.setColSpan(cell.getColSpan());
      c.setHideWhenNarrow(cell.isHideWhenNarrow());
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
         c.setBox(b);
      }

      for(TitleRun run : cell.getRuns()) {
         if(run instanceof TextRun) {
            c.getRuns().add(fromRun((TextRun) run));
         }
         else if(run instanceof SymbolRun) {
            c.getRuns().add(fromSymbol((SymbolRun) run));
         }
      }

      return c;
   }

   private static RichTitleDraft.Run fromSymbol(SymbolRun run) {
      RichTitleDraft.Run r = new RichTitleDraft.Run();
      r.setType("symbol");
      r.setId(run.getId());
      r.setValue("");
      r.setShape(run.getShape().name());
      copyCommon(run, r);
      return r;
   }

   private static void copyCommon(TitleRun run, RichTitleDraft.Run r) {
      r.setId(run.getId());
      r.setDriver(run.getDriver() == null ? null : run.getDriver().getDValue());
      r.setFont(run.getFont() == null ? null : new FontInfo(run.getFont()));
      r.setForeground(run.getForeground() == null ? null : run.getForeground().toAttribute());
      r.setBreakBefore(run.isBreakBefore());
   }

   /**
    * @param driven true when the run's kind reads a driver; else none is stored.
    */
   private static void applyCommon(RichTitleDraft.Run r, TitleRun run, boolean driven) {
      run.setDriver(driven ? r.getDriver() : null);
      run.setBreakBefore(r.isBreakBefore());
      run.setForeground(RunColor.parse(r.getForeground()));
      run.setFont(toFont(r.getFont()));
   }

   private static RichTitleDraft.Run fromRun(TextRun run) {
      RichTitleDraft.Run r = new RichTitleDraft.Run();
      copyCommon(run, r);

      if(run instanceof BadgeRun) {
         BadgeRun badge = (BadgeRun) run;
         r.setType("badge");
         r.setShape(badge.getLeading() == null ? null : badge.getLeading().name());
         r.setBackground(badge.getBackground() == null ? null : badge.getBackground().toAttribute());
      }
      else {
         r.setType("text");
      }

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
    * Converts a draft. Negative sizes become 0, and a draft past the size bounds loses its
    * excess columns, rows, cells and runs.
    */
   public static RichTitle toRichTitle(RichTitleDraft draft) {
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
      title.repairRunIds();
      return title;
   }

   private static TitleCell toCell(RichTitleDraft.Cell c, int maxRuns) {
      TitleCell cell = new TitleCell(c.getRow(), c.getCol());
      cell.setRowSpan(Math.max(1, c.getRowSpan()));
      cell.setColSpan(Math.max(1, c.getColSpan()));
      cell.setHideWhenNarrow(c.isHideWhenNarrow());
      RichTitleDraft.Box b = c.getBox();

      if(b != null) {
         CellBox box = new CellBox();
         box.setBackground(RunColor.parse(b.getBackground()));
         box.setForeground(RunColor.parse(b.getForeground()));
         box.setRadius(Math.max(0, b.getRadius()));
         box.setFill(b.isFill());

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

            // only an auto symbol, or a badge led by one, keeps the draft's driver
            if("badge".equals(r.getType())) {
               BadgeRun badge = new BadgeRun(r.getId(), r.getValue() == null ? "" : r.getValue());
               badge.setLeading(SymbolShape.of(r.getShape(), null));
               badge.setBackground(RunColor.parse(r.getBackground()));
               cell.getRuns().add(fillText(badge, r, badge.getLeading() == SymbolShape.AUTO));
            }
            else if("symbol".equals(r.getType())) {
               SymbolRun symbol = new SymbolRun(r.getId(), SymbolShape.of(r.getShape(),
                                                                          SymbolShape.AUTO));
               applyCommon(r, symbol, symbol.getShape() == SymbolShape.AUTO);
               cell.getRuns().add(symbol);
            }
            else if("text".equals(r.getType())) {
               cell.getRuns().add(fillText(
                  new TextRun(r.getId(), r.getValue() == null ? "" : r.getValue()), r, false));
            }
         }
      }

      return cell;
   }

   private static TextRun fillText(TextRun run, RichTitleDraft.Run r, boolean driven) {
      applyCommon(r, run, driven);
      run.setNullText(r.getNullText());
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
      run.setValue(titleValue == null ? "" : titleValue);
      cell.getRuns().add(run);
      draft.getCells().add(cell);
      return draft;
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

   // far above the dialog's caps; only guard the server against an oversized request
   private static final int MAX_ROWS = 100;
   private static final int MAX_COLUMNS = 100;
   private static final int MAX_CELLS = 1000;
   private static final int MAX_RUNS = 1000;
}
