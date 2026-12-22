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
package inetsoft.report.script.viewsheet;

import inetsoft.uql.viewsheet.internal.richtitle.*;

import java.util.List;

import static inetsoft.uql.viewsheet.internal.richtitle.TitleProperty.*;

/**
 * A cell of a rich title in a script.
 */
public class RichTitleCellScriptable extends RichTitleScriptable {
   RichTitleCellScriptable(RichTitleHost host, int row, int col) {
      super(host);
      this.row = row;
      this.col = col;
   }

   @Override
   List<TitleProperty> getProperties() {
      return CELL;
   }

   @Override
   boolean isIn(RichTitle title) {
      return title.getCell(row, col) != null;
   }

   @Override
   Object read(RichTitle title, TitleProperty prop) {
      TitleCell cell = title.getCell(row, col);
      CellBox box = cell.getBox();

      switch(prop) {
      case VISIBLE:
         return !cell.isScriptHidden();
      case BACKGROUND:
         return box == null ? null : RichTitleValues.colorText(box.getBackground(), host);
      case FOREGROUND:
         return box == null ? null : RichTitleValues.colorText(box.getForeground(), host);
      case MAX_LINES:
         return cell.getMaxLines();
      default:
         return null;
      }
   }

   @Override
   boolean write(RichTitle title, TitleProperty prop, Object value) {
      return title.overrideCell(row, col, prop, value);
   }

   @Override
   String describe() {
      return "titleCell(" + row + ", " + col + ")";
   }

   private static final List<TitleProperty> CELL =
      List.of(VISIBLE, BACKGROUND, FOREGROUND, MAX_LINES);
   private final int row;
   private final int col;
}
