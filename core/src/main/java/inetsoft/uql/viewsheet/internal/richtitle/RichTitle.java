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

import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.util.Tool;
import inetsoft.util.XMLSerializable;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.awt.Insets;
import java.io.PrintWriter;
import java.io.Serializable;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The stored model of a rich chart title: a grid of cells holding runs.
 */
public class RichTitle implements XMLSerializable, Cloneable, Serializable {
   /**
    * @return the live list of columns.
    */
   public List<TitleColumn> getColumns() {
      return columns;
   }

   /**
    * @return the live list of rows.
    */
   public List<TitleRow> getRows() {
      return rows;
   }

   /**
    * @return the live list of cells.
    */
   public List<TitleCell> getCells() {
      return cells;
   }

   /**
    * @return the runs in reading order: cells by row, then column; runs in order.
    */
   public List<TitleRun> getRuns() {
      List<TitleCell> sorted = new ArrayList<>(cells);
      sorted.sort(Comparator.comparingInt(TitleCell::getRow).thenComparingInt(TitleCell::getCol));
      List<TitleRun> runs = new ArrayList<>();

      for(TitleCell cell : sorted) {
         runs.addAll(cell.getRuns());
      }

      return runs;
   }

   /**
    * @return true if the cell's row and column lie inside the grid.
    */
   public boolean isInGrid(TitleCell cell) {
      return cell.getRow() >= 0 && cell.getRow() < rows.size() && cell.getCol() >= 0 &&
         cell.getCol() < columns.size();
   }

   public List<DynamicValue> getDynamicValues() {
      List<DynamicValue> values = new ArrayList<>();

      for(TitleRun run : getRuns()) {
         values.addAll(run.getDynamicValues());
      }

      return values;
   }

   public void resetRuntimeValues() {
      for(TitleRun run : getRuns()) {
         run.resetRuntimeValues();
      }
   }

   /**
    * @return an id one past the highest {@code rN} id in use.
    */
   public String nextRunId() {
      int max = 0;

      for(TitleRun run : getRuns()) {
         if(run.getId() != null) {
            Matcher matcher = RUN_ID.matcher(run.getId());

            if(matcher.matches()) {
               try {
                  max = Math.max(max, Integer.parseInt(matcher.group(1)));
               }
               catch(NumberFormatException ex) {
                  // too large to be one this method made
               }
            }
         }
      }

      return "r" + (max + 1);
   }

   @Override
   public void writeXML(PrintWriter writer) {
      writer.println("<richTitle>");

      for(TitleColumn column : columns) {
         writer.println("<column width=\"" + lower(column.getWidth()) + "\" align=\"" +
                        lower(column.getAlign()) + "\"/>");
      }

      for(TitleRow row : rows) {
         writer.println("<row height=\"" + row.getHeight() + "\" vAlign=\"" +
                        lower(row.getVAlign()) + "\"/>");
      }

      for(TitleCell cell : cells) {
         writeCell(cell, writer);
      }

      writer.println("</richTitle>");
   }

   private void writeCell(TitleCell cell, PrintWriter writer) {
      writer.print("<cell row=\"" + cell.getRow() + "\" col=\"" + cell.getCol() + "\"");

      if(cell.getRowSpan() != 1) {
         writer.print(" rowSpan=\"" + cell.getRowSpan() + "\"");
      }

      if(cell.getColSpan() != 1) {
         writer.print(" colSpan=\"" + cell.getColSpan() + "\"");
      }

      if(cell.isHideWhenNarrow()) {
         writer.print(" hideWhenNarrow=\"true\"");
      }

      writer.println(">");
      CellBox box = cell.getBox();

      if(box != null) {
         writer.print("<box");

         if(box.getBackground() != null) {
            writer.print(" bg=\"" + box.getBackground().toAttribute() + "\"");
         }

         if(box.getForeground() != null) {
            writer.print(" fg=\"" + box.getForeground().toAttribute() + "\"");
         }

         if(box.getRadius() != 0) {
            writer.print(" radius=\"" + box.getRadius() + "\"");
         }

         if(!DEFAULT_PADDING.equals(box.getPadding())) {
            Insets p = box.getPadding();
            writer.print(" padding=\"" + p.top + "," + p.left + "," + p.bottom + "," + p.right +
                         "\"");
         }

         if(box.isFill()) {
            writer.print(" fill=\"true\"");
         }

         writer.println("/>");
      }

      for(TitleRun run : cell.getRuns()) {
         run.writeXML(writer);
      }

      writer.println("</cell>");
   }

   @Override
   public void parseXML(Element elem) throws Exception {
      columns.clear();
      rows.clear();
      cells.clear();

      NodeList list = Tool.getChildNodesByTagName(elem, "column");

      for(int i = 0; i < list.getLength(); i++) {
         Element node = (Element) list.item(i);
         columns.add(new TitleColumn(
            parseEnum(TitleColumn.Width.class, Tool.getAttribute(node, "width"),
                      TitleColumn.Width.AUTO),
            parseEnum(TitleColumn.Align.class, Tool.getAttribute(node, "align"),
                      TitleColumn.Align.START)));
      }

      list = Tool.getChildNodesByTagName(elem, "row");

      for(int i = 0; i < list.getLength(); i++) {
         Element node = (Element) list.item(i);
         rows.add(new TitleRow(
            parseInt(node, "height", 0),
            parseEnum(TitleRow.VAlign.class, Tool.getAttribute(node, "vAlign"),
                      TitleRow.VAlign.BASELINE)));
      }

      list = Tool.getChildNodesByTagName(elem, "cell");

      for(int i = 0; i < list.getLength(); i++) {
         cells.add(parseCell((Element) list.item(i)));
      }

      Set<String> ids = new HashSet<>();

      for(TitleRun run : getRuns()) {
         // a missing id, or one an earlier run has, gets a fresh one
         if(run.getId() == null || run.getId().isEmpty() || !ids.add(run.getId())) {
            run.setId(nextRunId());
            ids.add(run.getId());
         }
      }
   }

   private TitleCell parseCell(Element node) throws Exception {
      TitleCell cell = new TitleCell(parseInt(node, "row", 0), parseInt(node, "col", 0));
      cell.setRowSpan(parseInt(node, "rowSpan", 1));
      cell.setColSpan(parseInt(node, "colSpan", 1));
      cell.setHideWhenNarrow("true".equals(Tool.getAttribute(node, "hideWhenNarrow")));
      Element bnode = Tool.getChildNodeByTagName(node, "box");

      if(bnode != null) {
         CellBox box = new CellBox();
         box.setBackground(RunColor.parse(Tool.getAttribute(bnode, "bg")));
         box.setForeground(RunColor.parse(Tool.getAttribute(bnode, "fg")));
         box.setRadius(parseInt(bnode, "radius", 0));
         box.setFill("true".equals(Tool.getAttribute(bnode, "fill")));
         String padding = Tool.getAttribute(bnode, "padding");

         if(padding != null) {
            String[] parts = padding.split(",");

            if(parts.length == 4) {
               try {
                  box.setPadding(new Insets(Integer.parseInt(parts[0].trim()),
                                            Integer.parseInt(parts[1].trim()),
                                            Integer.parseInt(parts[2].trim()),
                                            Integer.parseInt(parts[3].trim())));
               }
               catch(NumberFormatException ex) {
                  // keep the default padding
               }
            }
         }

         cell.setBox(box);
      }

      NodeList children = node.getChildNodes();

      for(int i = 0; i < children.getLength(); i++) {
         if(children.item(i) instanceof Element) {
            TitleRun run = TitleRun.parse((Element) children.item(i));

            if(run != null) {
               cell.getRuns().add(run);
            }
         }
      }

      return cell;
   }

   /**
    * @return the attribute's number, or the default when it is missing or malformed.
    */
   private static int parseInt(Element node, String name, int def) {
      String value = Tool.getAttribute(node, name);

      if(value == null) {
         return def;
      }

      try {
         return Integer.parseInt(value.trim());
      }
      catch(NumberFormatException ex) {
         return def;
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

   private static String lower(Enum<?> value) {
      return value.name().toLowerCase(Locale.ROOT);
   }

   @Override
   public RichTitle clone() {
      try {
         RichTitle copy = (RichTitle) super.clone();
         copy.columns = new ArrayList<>();
         copy.rows = new ArrayList<>();
         copy.cells = new ArrayList<>();

         for(TitleColumn column : columns) {
            copy.columns.add(column.clone());
         }

         for(TitleRow row : rows) {
            copy.rows.add(row.clone());
         }

         for(TitleCell cell : cells) {
            copy.cells.add(cell.clone());
         }

         return copy;
      }
      catch(CloneNotSupportedException ex) {
         throw new IllegalStateException(ex);
      }
   }

   @Override
   public boolean equals(Object obj) {
      if(!(obj instanceof RichTitle)) {
         return false;
      }

      RichTitle title = (RichTitle) obj;
      return columns.equals(title.columns) && rows.equals(title.rows) &&
         cells.equals(title.cells);
   }

   @Override
   public int hashCode() {
      return Objects.hash(columns, rows, cells);
   }

   private static final Pattern RUN_ID = Pattern.compile("r(\\d+)");
   private static final Insets DEFAULT_PADDING = new Insets(3, 8, 3, 8);

   private List<TitleColumn> columns = new ArrayList<>();
   private List<TitleRow> rows = new ArrayList<>();
   private List<TitleCell> cells = new ArrayList<>();
}
