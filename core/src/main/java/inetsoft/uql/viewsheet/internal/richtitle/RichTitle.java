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

import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.DynamicValue2;
import inetsoft.uql.viewsheet.Viewsheet;
import inetsoft.uql.viewsheet.internal.VSUtil;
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
    * @return the first run with the id, or null.
    */
   public TitleRun getRun(String id) {
      for(TitleRun run : getRuns()) {
         if(Objects.equals(run.getId(), id)) {
            return run;
         }
      }

      return null;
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

      for(TitleCell cell : cells) {
         if(cell.getBox() != null) {
            values.addAll(cell.getBox().getDynamicValues());
         }
      }

      if(altText != null) {
         values.add(altText);
      }

      return values;
   }

   /**
    * @return the spoken sentence, or null when unset.
    */
   public DynamicValue2 getAltText() {
      return altText;
   }

   /**
    * Sets the spoken sentence's design value; null or empty clears it.
    */
   public void setAltTextValue(String value) {
      altText = value == null || value.isEmpty() ? null : new DynamicValue2(value, XSchema.STRING);
   }

   /**
    * @return the spoken sentence's design value, or null when unset.
    */
   public String getAltTextValue() {
      return altText == null ? null : altText.getDValue();
   }

   /**
    * @return the spoken sentence's runtime value as text, or null.
    */
   public String getAltTextText() {
      Object value = altText == null ? null : altText.getRuntimeValue(true);
      return value == null ? null : value.toString();
   }

   /**
    * @return true if exports add the info text as a footnote.
    */
   public boolean isInfoFootnote() {
      return infoFootnote;
   }

   public void setInfoFootnote(boolean infoFootnote) {
      this.infoFootnote = infoFootnote;
   }

   /**
    * @return true if some symbol run has the info shape.
    */
   public boolean hasInfo() {
      for(TitleRun run : getRuns()) {
         if(run instanceof SymbolRun && ((SymbolRun) run).getShape() == SymbolShape.INFO) {
            return true;
         }
      }

      return false;
   }

   /**
    * @return true if some run's foreground follows a series.
    */
   public boolean hasSeries() {
      for(TitleRun run : getRuns()) {
         if(run.getForeground() != null && run.getForeground().getSeries() != null) {
            return true;
         }
      }

      return false;
   }

   /**
    * @return true if some run is a key.
    */
   public boolean hasKey() {
      for(TitleRun run : getRuns()) {
         if(run instanceof KeyRun) {
            return true;
         }
      }

      return false;
   }

   /**
    * @return true if any run has a rule with a condition.
    */
   public boolean hasRules() {
      for(TitleRun run : getRuns()) {
         if(run.getHighlightGroup() != null && run.getHighlightGroup().hasRules()) {
            return true;
         }
      }

      for(TitleCell cell : cells) {
         if(cell.getBox() != null && cell.getBox().hasRules()) {
            return true;
         }
      }

      return false;
   }

   /**
    * @return the variables of every run's rules, merged in run order.
    */
   public UserVariable[] getAllVariables() {
      List<UserVariable> list = new ArrayList<>();

      for(TitleRun run : getRuns()) {
         if(run.getHighlightGroup() != null) {
            Viewsheet.mergeVariables(list, run.getHighlightGroup().getAllVariables());
         }
      }

      for(TitleCell cell : cells) {
         CellBox box = cell.getBox();

         if(box != null && box.getHighlightGroup() != null) {
            Viewsheet.mergeVariables(list, box.getHighlightGroup().getAllVariables());
         }
      }

      return list.toArray(new UserVariable[0]);
   }

   /**
    * Renames an assembly in every expression and rule of the title.
    */
   public void renameDepended(String oname, String nname, Viewsheet vs) {
      for(TitleRun run : getRuns()) {
         rename(oname, nname, run.getDriver(), vs);

         if(run instanceof TextRun) {
            rename(oname, nname, ((TextRun) run).getValue(), vs);
         }

         if(run instanceof ProgressRun) {
            rename(oname, nname, ((ProgressRun) run).getValue(), vs);
            rename(oname, nname, ((ProgressRun) run).getTarget(), vs);
         }

         if(run instanceof BadgeRun) {
            rename(oname, nname, ((BadgeRun) run).getLeadingDriver(), vs);
         }

         if(run instanceof SymbolRun) {
            rename(oname, nname, ((SymbolRun) run).getTooltip(), vs);
         }

         VSUtil.renameHighlightDependeds(oname, nname, run.getHighlightGroup(), vs);
      }

      for(TitleCell cell : cells) {
         CellBox box = cell.getBox();

         if(box != null) {
            rename(oname, nname, box.getDriver(), vs);
            VSUtil.renameHighlightDependeds(oname, nname, box.getHighlightGroup(), vs);
         }
      }

      rename(oname, nname, altText, vs);
   }

   private static void rename(String oname, String nname, DynamicValue value, Viewsheet vs) {
      if(value != null) {
         VSUtil.renameDynamicValueDepended(oname, nname, value, vs);
      }
   }

   public void resetRuntimeValues() {
      for(TitleRun run : getRuns()) {
         run.resetRuntimeValues();
      }

      for(TitleCell cell : cells) {
         if(cell.getBox() != null) {
            cell.getBox().resetRuntimeValues();
         }
      }

      if(altText != null) {
         altText.setRValue(null);
      }

      clearOverrides();
   }

   /**
    * @return the highest run id number ever issued, or 0 when none.
    */
   public int getRunIdMark() {
      return runIdMark;
   }

   public void setRunIdMark(int runIdMark) {
      this.runIdMark = Math.max(0, runIdMark);
   }

   /**
    * @return the larger of the mark and the highest {@code rN} id in use.
    */
   public int getEffectiveRunIdMark() {
      return Math.max(runIdMark, Math.max(highestRunId(getRuns()), highestBoxId()));
   }

   private int highestBoxId() {
      int max = 0;

      for(String id : boxIds()) {
         max = Math.max(max, idNumber(id));
      }

      return max;
   }

   // ids of the boxes that have rules
   private List<String> boxIds() {
      List<String> ids = new ArrayList<>();

      for(TitleCell cell : cells) {
         CellBox box = cell.getBox();

         if(box != null && box.hasRules() && box.getId() != null) {
            ids.add(box.getId());
         }
      }

      return ids;
   }

   private static int idNumber(String id) {
      Matcher matcher = RUN_ID.matcher(id);

      if(matcher.matches()) {
         try {
            return Integer.parseInt(matcher.group(1));
         }
         catch(NumberFormatException ex) {
            // too large to be one this method made
         }
      }

      return 0;
   }

   private static int highestRunId(List<TitleRun> runs) {
      int max = 0;

      for(TitleRun run : runs) {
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

      return max;
   }

   /**
    * @return an id above every one issued so far, and records it in the mark.
    */
   public String nextRunId() {
      int max = getEffectiveRunIdMark();

      if(max == Integer.MAX_VALUE) {
         Set<String> used = new HashSet<>();

         for(TitleRun run : getRuns()) {
            used.add(run.getId());
         }

         used.addAll(boxIds());

         for(int k = 1; ; k++) {
            if(!used.contains("r" + k)) {
               return "r" + k;
            }
         }
      }

      runIdMark = max + 1;
      return "r" + runIdMark;
   }

   /**
    * Keeps the first run with each valid id, gives every other run a fresh one, and raises the
    * mark to the highest {@code rN}.
    */
   public void repairRunIds() {
      List<TitleRun> runs = getRuns();
      Set<String> ids = new HashSet<>();
      List<TitleRun> bad = new ArrayList<>();

      for(TitleRun run : runs) {
         String id = run.getId();

         if(id == null || !VALID_RUN_ID.matcher(id).matches() || !ids.add(id)) {
            bad.add(run);
         }
      }

      List<CellBox> badBoxes = new ArrayList<>();

      for(TitleCell cell : cells) {
         CellBox box = cell.getBox();

         if(box != null && box.hasRules()) {
            String id = box.getId();

            if(id == null || !VALID_RUN_ID.matcher(id).matches() || !ids.add(id)) {
               badBoxes.add(box);
            }
         }
      }

      runIdMark = Math.max(runIdMark, Math.max(highestRunId(runs), highestBoxId()));

      for(TitleRun run : bad) {
         String id = nextRunId();
         run.setId(id);
         ids.add(id);
      }

      for(CellBox box : badBoxes) {
         String id = nextRunId();
         box.setId(id);
         ids.add(id);
      }

      runIdMark = Math.max(runIdMark, Math.max(highestRunId(runs), highestBoxId()));
   }

   @Override
   public void writeXML(PrintWriter writer) {
      writeXML(writer, "richTitle");
   }

   /**
    * Writes the title as an element of a given name.
    */
   public void writeXML(PrintWriter writer, String tag) {
      int mark = getEffectiveRunIdMark();
      writer.println("<" + tag +
                     (mark > Math.max(highestRunId(getRuns()), highestBoxId()) ? " runIdMark=\"" + mark + "\"" : "") +
                     (infoFootnote ? " infoFootnote=\"true\"" : "") + ">");

      if(altText != null) {
         writer.println("<altText><![CDATA[" + Tool.cdataText(altText.getDValue()) +
                        "]]></altText>");
      }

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

      writer.println("</" + tag + ">");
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

      if(cell.getMaxLines() == 2) {
         writer.print(" maxLines=\"2\"");
      }

      if(cell.getAlign() != null) {
         writer.print(" align=\"" + lower(cell.getAlign()) + "\"");
      }

      if(cell.getVAlign() != null) {
         writer.print(" vAlign=\"" + lower(cell.getVAlign()) + "\"");
      }

      writer.println(">");
      CellBox box = cell.getBox();

      if(box != null) {
         boolean rules = box.hasRules();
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

         if(!rules) {
            writer.println("/>");
         }
         else {
            if(box.getId() != null) {
               writer.print(" id=\"" + Tool.escape(box.getId()) + "\"");
            }

            if(box.getFollow() != null) {
               writer.print(" follow=\"" + Tool.escape(box.getFollow()) + "\"");
            }

            writer.println(">");

            if(box.driverValue() != null) {
               writer.print("<driver><![CDATA[" + Tool.cdataText(box.driverValue()) +
                            "]]></driver>");
            }

            box.getHighlightGroup().writeXML(writer);
            writer.println("</box>");
         }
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

      runIdMark = Math.max(0, parseInt(elem, "runIdMark", 0));
      infoFootnote = "true".equals(Tool.getAttribute(elem, "infoFootnote"));
      setAltTextValue(Tool.getChildValueByTagName(elem, "altText"));
      repairRunIds();
   }

   private TitleCell parseCell(Element node) throws Exception {
      TitleCell cell = new TitleCell(parseInt(node, "row", 0), parseInt(node, "col", 0));
      cell.setRowSpan(parseInt(node, "rowSpan", 1));
      cell.setColSpan(parseInt(node, "colSpan", 1));
      cell.setHideWhenNarrow("true".equals(Tool.getAttribute(node, "hideWhenNarrow")));
      cell.setMaxLines(parseInt(node, "maxLines", 1));
      cell.setAlign(parseEnum(TitleColumn.Align.class, Tool.getAttribute(node, "align"), null));
      cell.setVAlign(parseEnum(TitleCell.VAlign.class, Tool.getAttribute(node, "vAlign"), null));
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

         box.setId(Tool.getAttribute(bnode, "id"));
         box.setFollow(Tool.getAttribute(bnode, "follow"));
         box.setDriver(Tool.getChildValueByTagName(bnode, "driver"));
         Element gnode = Tool.getChildNodeByTagName(bnode, "HighlightGroup");

         if(gnode != null) {
            RunHighlightGroup group = new RunHighlightGroup();
            group.parseXML(gnode);
            box.setHighlightGroup(group);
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
         copy.altText = altText == null ? null : (DynamicValue2) altText.clone();
         copy.overrides = overrides == null ? null : overrides.copy();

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
         cells.equals(title.cells) && getEffectiveRunIdMark() == title.getEffectiveRunIdMark() &&
         infoFootnote == title.infoFootnote &&
         Objects.equals(getAltTextValue(), title.getAltTextValue());
   }

   @Override
   public int hashCode() {
      return Objects.hash(columns, rows, cells, getEffectiveRunIdMark(), infoFootnote,
                          getAltTextValue());
   }

   /**
    * @return the name of every run, by identity: its stored name, or a default one numbered in
    *         reading order. The first run with a stored name keeps it. The same stored title
    *         always gives the same names.
    */
   public Map<TitleRun, String> runNames() {
      List<TitleRun> runs = getRuns();
      Set<String> used = new HashSet<>();
      Map<TitleRun, String> names = new IdentityHashMap<>();

      for(TitleRun run : runs) {
         if(run.getName() != null && used.add(run.getName())) {
            names.put(run, run.getName());
         }
      }

      for(TitleRun run : runs) {
         if(RichTitleLocalization.TITLE_RUN_ID.equals(run.getId()) && !names.containsKey(run) &&
            used.add(RichTitleLocalization.TITLE_RUN_ID))
         {
            names.put(run, RichTitleLocalization.TITLE_RUN_ID);
         }
      }

      for(TitleRun run : runs) {
         for(int i = 1; !names.containsKey(run); i++) {
            String name = run.getNamePrefix() + i;

            if(used.add(name)) {
               names.put(run, name);
            }
         }
      }

      return names;
   }

   /**
    * @return the run with the name, matched exactly, or null.
    */
   public TitleRun getRunByName(String name) {
      if(name != null) {
         for(Map.Entry<TitleRun, String> entry : runNames().entrySet()) {
            if(name.equals(entry.getValue())) {
               return entry.getKey();
            }
         }
      }

      return null;
   }

   /**
    * @return the cell that starts at the position, or null when none does.
    */
   public TitleCell getCell(int row, int col) {
      for(TitleCell cell : cells) {
         if(cell.getRow() == row && cell.getCol() == col && isInGrid(cell)) {
            return cell;
         }
      }

      return null;
   }

   /**
    * Starts a run of the host's own script on this thread: its writes replace those of the last
    * run when it ends. Always pair with {@link #endScript}. A host whose script can write to
    * other titles uses {@link TitleScript}.
    */
   public void beginScript() {
      TitleScript.begin(null, this);
   }

   public void endScript() {
      TitleOverrides current = overrides;
      TitleScript script = current == null ? null : TitleScript.currentOf(current);

      if(script != null) {
         script.end(List::of);
      }
   }

   /**
    * Drops what the host's own script wrote, when it has no script any more.
    */
   public void clearScript() {
      TitleOverrides current = overrides;

      if(current != null) {
         current.clearOwn();
      }
   }

   /**
    * Sets a run's property at runtime, over the design. A null means no value, or goes back to
    * the design where that has no meaning; INHERIT always goes back.
    * @return false when the value is not of the property's type; it is ignored then.
    */
   public boolean overrideRun(String runId, TitleProperty prop, Object value) {
      return override(TitleOverrides.Key.run(runId, prop), value);
   }

   /**
    * Sets a cell's property at runtime, as for a run.
    */
   public boolean overrideCell(int row, int col, TitleProperty prop, Object value) {
      return override(TitleOverrides.Key.cell(row, col, prop), value);
   }

   /**
    * Sets the spoken sentence at runtime; null goes back to the design, blank to the automatic
    * one.
    */
   public boolean overrideAltText(Object value) {
      return override(TitleOverrides.Key.title(TitleProperty.ALT_TEXT), value);
   }

   /**
    * Writes what a script sets as the component's title to the title run, over what an earlier
    * write to the run gave it. A symbol or no such run ignores it.
    */
   public void writeTitleRun(String value) {
      if(getRun(RichTitleLocalization.TITLE_RUN_ID) instanceof TextRun run) {
         // the later write wins
         if(isRunOverridden(run.getId(), TitleProperty.VALUE)) {
            overrideRun(run.getId(), TitleProperty.VALUE, INHERIT);
         }

         run.getValue().setRValue(value);
         titleWritten = true;
      }
   }

   private boolean override(TitleOverrides.Key key, Object value) {
      if(!key.prop().accepts(value)) {
         return false;
      }

      writableOverrides().put(key, value == null && !key.prop().isNullMissing() ? INHERIT : value);
      return true;
   }

   /**
    * @return true if a script's value stands in for the run's design one, as the running script
    *         reads it.
    */
   public boolean isRunOverridden(String runId, TitleProperty prop) {
      TitleOverrides current = overrides;
      return current != null &&
         current.readable().containsKey(TitleOverrides.Key.run(runId, prop));
   }

   /**
    * @return true if a script may have written to the title since its last reset.
    */
   public boolean isScriptable() {
      return overrides != null;
   }

   /**
    * @return true if any script value differs from going by the design.
    */
   public boolean hasOverrides() {
      TitleOverrides current = overrides;
      return current != null && !current.visible().isEmpty();
   }

   /**
    * @return true if scripts wrote or dropped a value, or wrote the title run, since the last
    *         call.
    */
   public boolean takeWritten() {
      TitleOverrides current = overrides;
      boolean overridden = current != null && current.takeWritten();
      boolean written = titleWritten;
      titleWritten = false;
      return written || overridden;
   }

   /**
    * @return the title to draw and read: this title when no script changed it, else a copy
    *         with the scripts' values in place. Never store or save the copy.
    */
   public RichTitle runtimeTitle() {
      TitleOverrides current = overrides;
      return withValues(current == null ? Map.of() : current.visible());
   }

   /**
    * @return the title the script running on this thread reads: the runtime title, without what
    *         stronger scripts made of the values the script changes itself.
    */
   public RichTitle scriptTitle() {
      TitleOverrides current = overrides;
      return withValues(current == null ? Map.of() : current.readable());
   }

   private RichTitle withValues(Map<TitleOverrides.Key, Object> values) {
      if(values.isEmpty()) {
         return this;
      }

      RichTitle copy = clone();
      copy.overrides = null;
      List<TitleOverrides.Key> keys = new ArrayList<>(values.keySet());
      keys.sort(Comparator.comparing(TitleOverrides.Key::prop));

      for(TitleOverrides.Key key : keys) {
         copy.applyScript(key, values.get(key));
      }

      return copy;
   }

   private void applyScript(TitleOverrides.Key key, Object value) {
      if(key.runId() != null) {
         TitleRun run = getRun(key.runId());

         if(run != null) {
            run.applyScript(key.prop(), value);
         }
      }
      else if(key.row() >= 0) {
         TitleCell cell = getCell(key.row(), key.col());

         if(cell != null) {
            cell.applyScript(key.prop(), value);
         }
      }
      else if(key.prop() == TitleProperty.ALT_TEXT) {
         altText = TitleRun.scriptedValue(value);
      }
   }

   /**
    * Copies back what was matched and looked up on the runtime title.
    */
   public void takeRuntimeState(RichTitle runtime) {
      if(runtime == this) {
         return;
      }

      List<TitleRun> runs = getRuns();
      List<TitleRun> others = runtime.getRuns();

      for(int i = 0; i < runs.size() && i < others.size(); i++) {
         runs.get(i).setMatchName(others.get(i).getMatchName());
         runs.get(i).setSeriesPresent(others.get(i).getSeriesPresent());
      }

      for(int i = 0; i < cells.size() && i < runtime.cells.size(); i++) {
         CellBox box = cells.get(i).getBox();
         CellBox other = runtime.cells.get(i).getBox();

         if(box != null) {
            box.setMatchName(other == null ? null : other.getMatchName());
         }
      }
   }

   /**
    * Clears what the rules of the runs and boxes matched.
    */
   public void clearMatches() {
      getRuns().forEach(run -> run.setMatchName(null));
      cells.stream().map(TitleCell::getBox).filter(Objects::nonNull)
         .forEach(box -> box.setMatchName(null));
   }

   /**
    * Takes over what scripts gave an earlier version of this title, the host's own script aside,
    * which has to run again. A value or target that was edited since shows its design.
    */
   public void takeOverrides(RichTitle previous) {
      if(previous.overrides != null) {
         writableOverrides().copyOthers(previous.overrides, key -> {
            if(key.prop() != TitleProperty.VALUE && key.prop() != TitleProperty.TARGET) {
               return true;
            }

            DynamicValue2 value = scriptableValue(getRun(key.runId()), key.prop());
            DynamicValue2 old = scriptableValue(previous.getRun(key.runId()), key.prop());
            return value != null && old != null &&
               Objects.equals(value.getDValue(), old.getDValue());
         });
      }
   }

   // the run's value or target, or null when its kind has none
   private static DynamicValue2 scriptableValue(TitleRun run, TitleProperty prop) {
      if(run instanceof ProgressRun bar) {
         return prop == TitleProperty.TARGET ? bar.getTarget() : bar.getValue();
      }

      return prop == TitleProperty.VALUE && run instanceof TextRun text ? text.getValue() : null;
   }

   /**
    * Moves what an assembly's script wrote to its new name.
    */
   public void renameWriter(String oname, String nname) {
      if(overrides != null) {
         overrides.rename(oname, nname);
      }
   }

   TitleOverrides getOverrides() {
      return overrides;
   }

   private void clearOverrides() {
      TitleOverrides current = overrides;

      if(current != null) {
         current.clear();
      }
   }

   synchronized TitleOverrides writableOverrides() {
      if(overrides == null) {
         overrides = new TitleOverrides();
      }

      return overrides;
   }

   /**
    * The script value that goes back to the design.
    */
   public static final Object INHERIT = new Object();

   /**
    * The script value of a badge's polarity that sets none.
    */
   public static final Object NO_POLARITY = new Object();

   private static final Pattern RUN_ID = Pattern.compile("r(\\d+)");
   private static final Pattern VALID_RUN_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
   private static final Insets DEFAULT_PADDING = new Insets(3, 8, 3, 8);

   private List<TitleColumn> columns = new ArrayList<>();
   private List<TitleRow> rows = new ArrayList<>();
   private List<TitleCell> cells = new ArrayList<>();
   private int runIdMark;
   private boolean infoFootnote;
   private DynamicValue2 altText;
   // runtime only, never saved or compared
   private transient volatile TitleOverrides overrides;
   // a script wrote the title run; a clone carries it
   private transient boolean titleWritten;
}
