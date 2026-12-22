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
package inetsoft.uql.viewsheet.internal.richtitle;

import java.awt.Insets;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A cell of a rich title, holding its runs.
 */
public class TitleCell implements Cloneable, Serializable {
   public TitleCell(int row, int col) {
      this.row = row;
      this.col = col;
   }

   public int getRow() {
      return row;
   }

   public int getCol() {
      return col;
   }

   public int getRowSpan() {
      return rowSpan;
   }

   public void setRowSpan(int rowSpan) {
      this.rowSpan = rowSpan;
   }

   public int getColSpan() {
      return colSpan;
   }

   public void setColSpan(int colSpan) {
      this.colSpan = colSpan;
   }

   public boolean isHideWhenNarrow() {
      return hideWhenNarrow;
   }

   public void setHideWhenNarrow(boolean hideWhenNarrow) {
      this.hideWhenNarrow = hideWhenNarrow;
   }

   /**
    * @return the most lines the cell may wrap to, 1 or 2.
    */
   public int getMaxLines() {
      return maxLines;
   }

   /**
    * Sets the most lines the cell may wrap to; below 2 stores 1, else 2.
    */
   public void setMaxLines(int maxLines) {
      this.maxLines = maxLines < 2 ? 1 : 2;
   }

   /**
    * @return the cell's own horizontal alignment, or null to follow its column.
    */
   public TitleColumn.Align getAlign() {
      return align;
   }

   public void setAlign(TitleColumn.Align align) {
      this.align = align;
   }

   /**
    * @return the cell's own vertical alignment, or null to follow its row.
    */
   public VAlign getVAlign() {
      return vAlign;
   }

   public void setVAlign(VAlign vAlign) {
      this.vAlign = vAlign;
   }

   /**
    * @return the box, or null for no box.
    */
   public CellBox getBox() {
      return box;
   }

   public void setBox(CellBox box) {
      this.box = box;
   }

   /**
    * @return the live list of runs.
    */
   public List<TitleRun> getRuns() {
      return runs;
   }

   @Override
   public TitleCell clone() {
      try {
         TitleCell copy = (TitleCell) super.clone();
         copy.box = box == null ? null : box.clone();
         copy.runs = new ArrayList<>();

         for(TitleRun run : runs) {
            copy.runs.add(run.clone());
         }

         return copy;
      }
      catch(CloneNotSupportedException ex) {
         throw new IllegalStateException(ex);
      }
   }

   @Override
   public boolean equals(Object obj) {
      if(!(obj instanceof TitleCell)) {
         return false;
      }

      TitleCell cell = (TitleCell) obj;
      return row == cell.row && col == cell.col && rowSpan == cell.rowSpan &&
         colSpan == cell.colSpan && hideWhenNarrow == cell.hideWhenNarrow &&
         maxLines == cell.maxLines && align == cell.align && vAlign == cell.vAlign &&
         Objects.equals(box, cell.box) && runs.equals(cell.runs);
   }

   @Override
   public int hashCode() {
      return Objects.hash(row, col, rowSpan, colSpan, hideWhenNarrow, maxLines, align, vAlign, box,
                          runs);
   }

   /**
    * Puts a script's value in place of the design one; only used on a runtime copy.
    */
   void applyScript(TitleProperty prop, Object value) {
      switch(prop) {
      case VISIBLE:
         if(Boolean.FALSE.equals(value)) {
            scriptHidden = true;

            // a cell with no visible run draws nothing
            for(TitleRun run : runs) {
               run.applyScript(prop, value);
            }
         }

         break;
      case BACKGROUND:
         if(box == null) {
            box = new CellBox();
         }

         box.setBackground((RunColor) value);
         break;
      case FOREGROUND:
         if(box == null) {
            box = new CellBox();
            // colours the runs without moving them
            box.setPadding(new Insets(0, 0, 0, 0));
         }

         box.setForeground((RunColor) value);
         break;
      case MAX_LINES:
         setMaxLines((Integer) value);
         break;
      default:
         break;
      }
   }

   /**
    * @return true if a script hid the cell on this runtime copy.
    */
   public boolean isScriptHidden() {
      return scriptHidden;
   }

   /**
    * The vertical position of a cell's content within its rows.
    */
   public enum VAlign {
      START, CENTER, END
   }

   private final int row;
   private final int col;
   private int rowSpan = 1;
   private int colSpan = 1;
   private boolean hideWhenNarrow;
   private int maxLines = 1;
   private TitleColumn.Align align;
   private VAlign vAlign;
   private CellBox box;
   private List<TitleRun> runs = new ArrayList<>();
   private transient boolean scriptHidden;
}
