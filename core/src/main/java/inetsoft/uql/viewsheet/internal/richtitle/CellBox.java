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

import inetsoft.report.filter.Highlight;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.DynamicValue;
import inetsoft.uql.viewsheet.DynamicValue2;

import java.awt.Insets;
import java.io.Serializable;
import java.util.List;
import java.util.Objects;

/**
 * The background box drawn behind the runs of a cell.
 */
public class CellBox implements Cloneable, Serializable {
   public RunColor getBackground() {
      return background;
   }

   public void setBackground(RunColor background) {
      this.background = background;
   }

   public RunColor getForeground() {
      return foreground;
   }

   public void setForeground(RunColor foreground) {
      this.foreground = foreground;
   }

   public int getRadius() {
      return radius;
   }

   public void setRadius(int radius) {
      this.radius = radius;
   }

   public Insets getPadding() {
      return padding;
   }

   public void setPadding(Insets padding) {
      this.padding = padding;
   }

   public boolean isFill() {
      return fill;
   }

   public void setFill(boolean fill) {
      this.fill = fill;
   }

   public String getId() {
      return id;
   }

   public void setId(String id) {
      this.id = id;
   }

   /**
    * @return the id of the run whose value the box follows, or null.
    */
   public String getFollow() {
      return follow;
   }

   public void setFollow(String follow) {
      this.follow = follow;
   }

   /**
    * @return the box's own driver, or null.
    */
   public DynamicValue2 getDriver() {
      return driver;
   }

   /**
    * Sets the driver's design value; null or empty clears it.
    */
   public void setDriver(String value) {
      driver = value == null || value.isEmpty() ? null : new DynamicValue2(value, XSchema.STRING);
   }

   /**
    * @return the highlight rules of the box, or null for none.
    */
   public RunHighlightGroup getHighlightGroup() {
      return highlightGroup;
   }

   public void setHighlightGroup(RunHighlightGroup highlightGroup) {
      this.highlightGroup = highlightGroup;
   }

   /**
    * @return true if at least one rule has a condition.
    */
   public boolean hasRules() {
      return highlightGroup != null && highlightGroup.hasRules();
   }

   /**
    * @return the name of the rule that matched at runtime, or null.
    */
   public String getMatchName() {
      return matchName;
   }

   public void setMatchName(String matchName) {
      this.matchName = matchName;
   }

   /**
    * @return the rule that matched at runtime, or null for none.
    */
   public RunHighlight getMatch() {
      if(highlightGroup == null || matchName == null) {
         return null;
      }

      Highlight rule = highlightGroup.getHighlight(matchName);
      return rule instanceof RunHighlight ? (RunHighlight) rule : null;
   }

   /**
    * @return the key of the cell's matched fill in the resolved content, which no run id can
    *         equal.
    */
   public static String contentKey(TitleCell cell) {
      return "box@" + cell.getRow() + "," + cell.getCol();
   }

   /**
    * @return true if a box can follow the run: a text run or badge with a driver or a value that
    *         is not literal, or a symbol other than info with a driver.
    */
   public static boolean isFollowable(TitleRun run) {
      if(run instanceof TextRun) {
         String value = ((TextRun) run).getValue().getDValue();
         return run.hasDriver() || value != null && !RichTitleLocalization.isLiteral(value);
      }

      return run instanceof SymbolRun && ((SymbolRun) run).getShape() != SymbolShape.INFO &&
         run.hasDriver();
   }

   /**
    * @return the run of the cell the box follows, or null when it is gone or can't be followed.
    */
   public TitleRun followed(TitleCell cell) {
      if(follow == null || cell == null) {
         return null;
      }

      for(TitleRun run : cell.getRuns()) {
         if(follow.equals(run.getId())) {
            return isFollowable(run) ? run : null;
         }
      }

      return null;
   }

   /**
    * @return the value the rules read: the own driver's, else the followed run's, else null.
    */
   public Object getDriverValue(TitleCell cell) {
      if(driverValue() != null) {
         return driver.getRuntimeValue(true);
      }

      TitleRun run = followed(cell);
      return run == null ? null : run.getDriverValue();
   }

   /**
    * @return the own driver when the box has rules and the driver is set, else none.
    */
   public List<DynamicValue> getDynamicValues() {
      return hasRules() && driverValue() != null ? List.of(driver) : List.of();
   }

   public void resetRuntimeValues() {
      if(driver != null) {
         driver.setRValue(null);
      }

      matchName = null;
   }

   // the driver's design value, null when unset or empty
   String driverValue() {
      String text = driver == null ? null : driver.getDValue();
      return text == null || text.isEmpty() ? null : text;
   }

   @Override
   public CellBox clone() {
      try {
         CellBox copy = (CellBox) super.clone();
         copy.padding = (Insets) padding.clone();
         copy.driver = driver == null ? null : (DynamicValue2) driver.clone();
         copy.highlightGroup =
            highlightGroup == null ? null : (RunHighlightGroup) highlightGroup.clone();
         return copy;
      }
      catch(CloneNotSupportedException ex) {
         throw new IllegalStateException(ex);
      }
   }

   @Override
   public boolean equals(Object obj) {
      if(!(obj instanceof CellBox)) {
         return false;
      }

      CellBox box = (CellBox) obj;
      return radius == box.radius && fill == box.fill && Objects.equals(background, box.background) &&
         Objects.equals(foreground, box.foreground) && Objects.equals(padding, box.padding) &&
         hasRules() == box.hasRules() &&
         (!hasRules() || Objects.equals(id, box.id) && Objects.equals(follow, box.follow) &&
            Objects.equals(driverValue(), box.driverValue()) &&
            Objects.equals(highlightGroup, box.highlightGroup));
   }

   @Override
   public int hashCode() {
      if(hasRules()) {
         return Objects.hash(background, foreground, radius, padding, fill, id, follow,
                             driverValue(), highlightGroup);
      }

      return Objects.hash(background, foreground, radius, padding, fill);
   }

   private RunColor background;
   private RunColor foreground;
   private int radius = 0;
   private boolean fill = false;
   private Insets padding = new Insets(3, 8, 3, 8);
   private String id;
   private String follow;
   private DynamicValue2 driver;
   private RunHighlightGroup highlightGroup;
   private String matchName;
}
