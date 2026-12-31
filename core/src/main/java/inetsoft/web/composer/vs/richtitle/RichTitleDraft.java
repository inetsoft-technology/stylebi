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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import inetsoft.web.adhoc.model.FontInfo;
import inetsoft.web.adhoc.model.FormatInfoModel;
import inetsoft.web.composer.model.condition.ConditionModel;
import inetsoft.web.composer.model.condition.JunctionOperatorModel;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/**
 * The editable JSON form of a rich title, as the dialog sends and receives it.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class RichTitleDraft implements Serializable {
   public List<Column> getColumns() {
      return columns;
   }

   public void setColumns(List<Column> columns) {
      this.columns = columns;
   }

   public List<Row> getRows() {
      return rows;
   }

   public void setRows(List<Row> rows) {
      this.rows = rows;
   }

   public List<Cell> getCells() {
      return cells;
   }

   public void setCells(List<Cell> cells) {
      this.cells = cells;
   }

   public int getRunIdMark() {
      return runIdMark;
   }

   public void setRunIdMark(int runIdMark) {
      this.runIdMark = runIdMark;
   }

   /**
    * @return the spoken sentence's design value, or null for the generated one.
    */
   public String getAltText() {
      return altText;
   }

   public void setAltText(String altText) {
      this.altText = altText;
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

   private List<Column> columns = new ArrayList<>();
   private List<Row> rows = new ArrayList<>();
   private List<Cell> cells = new ArrayList<>();
   private int runIdMark;
   private String altText;
   private boolean infoFootnote;

   @JsonIgnoreProperties(ignoreUnknown = true)
   public static class Column implements Serializable {
      public String getWidth() {
         return width;
      }

      public void setWidth(String width) {
         this.width = width;
      }

      public String getAlign() {
         return align;
      }

      public void setAlign(String align) {
         this.align = align;
      }

      private String width = "AUTO";
      private String align = "START";
   }

   @JsonIgnoreProperties(ignoreUnknown = true)
   public static class Row implements Serializable {
      public int getHeight() {
         return height;
      }

      public void setHeight(int height) {
         this.height = height;
      }

      @JsonProperty("vAlign")
      public String getVAlign() {
         return vAlign;
      }

      @JsonProperty("vAlign")
      public void setVAlign(String vAlign) {
         this.vAlign = vAlign;
      }

      private int height;
      private String vAlign = "BASELINE";
   }

   @JsonIgnoreProperties(ignoreUnknown = true)
   public static class Cell implements Serializable {
      public int getRow() {
         return row;
      }

      public void setRow(int row) {
         this.row = row;
      }

      public int getCol() {
         return col;
      }

      public void setCol(int col) {
         this.col = col;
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
       * @return true when the cell may break to a second line.
       */
      public boolean isWrap() {
         return wrap;
      }

      public void setWrap(boolean wrap) {
         this.wrap = wrap;
      }

      public Box getBox() {
         return box;
      }

      public void setBox(Box box) {
         this.box = box;
      }

      public List<Run> getRuns() {
         return runs;
      }

      public void setRuns(List<Run> runs) {
         this.runs = runs;
      }

      public String getAlign() {
         return align;
      }

      public void setAlign(String align) {
         this.align = align;
      }

      @JsonProperty("vAlign")
      public String getVAlign() {
         return vAlign;
      }

      @JsonProperty("vAlign")
      public void setVAlign(String vAlign) {
         this.vAlign = vAlign;
      }

      private int row;
      private int col;
      private String align;
      private String vAlign;
      private int rowSpan = 1;
      private int colSpan = 1;
      private boolean hideWhenNarrow;
      private boolean wrap;
      private Box box;
      private List<Run> runs = new ArrayList<>();
   }

   @JsonIgnoreProperties(ignoreUnknown = true)
   public static class Box implements Serializable {
      public String getBackground() {
         return background;
      }

      public void setBackground(String background) {
         this.background = background;
      }

      public String getForeground() {
         return foreground;
      }

      public void setForeground(String foreground) {
         this.foreground = foreground;
      }

      public int getRadius() {
         return radius;
      }

      public void setRadius(int radius) {
         this.radius = radius;
      }

      public Padding getPadding() {
         return padding;
      }

      public void setPadding(Padding padding) {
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

      public String getFollow() {
         return follow;
      }

      public void setFollow(String follow) {
         this.follow = follow;
      }

      public String getDriver() {
         return driver;
      }

      public void setDriver(String driver) {
         this.driver = driver;
      }

      public List<Rule> getHighlights() {
         return highlights;
      }

      public void setHighlights(List<Rule> highlights) {
         this.highlights = highlights == null ? new ArrayList<>() : highlights;
      }

      private String background;
      private String foreground;
      private int radius;
      private Padding padding = new Padding();
      private boolean fill;
      private String id;
      private String follow;
      private String driver;
      private List<Rule> highlights = new ArrayList<>();
   }

   @JsonIgnoreProperties(ignoreUnknown = true)
   public static class Padding implements Serializable {
      public int getTop() {
         return top;
      }

      public void setTop(int top) {
         this.top = top;
      }

      public int getLeft() {
         return left;
      }

      public void setLeft(int left) {
         this.left = left;
      }

      public int getBottom() {
         return bottom;
      }

      public void setBottom(int bottom) {
         this.bottom = bottom;
      }

      public int getRight() {
         return right;
      }

      public void setRight(int right) {
         this.right = right;
      }

      private int top = 3;
      private int left = 8;
      private int bottom = 3;
      private int right = 8;
   }

   @JsonIgnoreProperties(ignoreUnknown = true)
   public static class Run implements Serializable {
      public String getType() {
         return type;
      }

      public void setType(String type) {
         this.type = type;
      }

      public String getId() {
         return id;
      }

      public void setId(String id) {
         this.id = id;
      }

      /**
       * @return the name scripts use for the run; null for its default name.
       */
      public String getName() {
         return name;
      }

      public void setName(String name) {
         this.name = name;
      }

      public String getValue() {
         return value;
      }

      public void setValue(String value) {
         this.value = value;
      }

      public String getNullText() {
         return nullText;
      }

      public void setNullText(String nullText) {
         this.nullText = nullText;
      }

      public FormatInfoModel getFormat() {
         return format;
      }

      public void setFormat(FormatInfoModel format) {
         this.format = format;
      }

      public FontInfo getFont() {
         return font;
      }

      public void setFont(FontInfo font) {
         this.font = font;
      }

      public String getForeground() {
         return foreground;
      }

      public void setForeground(String foreground) {
         this.foreground = foreground;
      }

      public boolean isBreakBefore() {
         return breakBefore;
      }

      public void setBreakBefore(boolean breakBefore) {
         this.breakBefore = breakBefore;
      }

      /**
       * @return a symbol's shape or a badge's leading symbol, or null for none.
       */
      public String getShape() {
         return shape;
      }

      public void setShape(String shape) {
         this.shape = shape;
      }

      /**
       * @return the expression or value the run's rules and auto symbol follow, or null for
       * none.
       */
      public String getDriver() {
         return driver;
      }

      public void setDriver(String driver) {
         this.driver = driver;
      }

      /**
       * @return a badge's pill colour, or null for the default.
       */
      public String getBackground() {
         return background;
      }

      public void setBackground(String background) {
         this.background = background;
      }

      /**
       * @return the highlight rules, top to bottom, empty for none; null only when a
       *         received draft leaves them out.
       */
      public List<Rule> getHighlights() {
         return highlights;
      }

      public void setHighlights(List<Rule> highlights) {
         this.highlights = highlights;
      }

      public boolean isHideWhenEmpty() {
         return hideWhenEmpty;
      }

      public void setHideWhenEmpty(boolean hideWhenEmpty) {
         this.hideWhenEmpty = hideWhenEmpty;
      }

      /**
       * @return a badge's polarity, {@code HIGHER_BETTER} or {@code HIGHER_WORSE}, or null.
       */
      public String getPolarity() {
         return polarity;
      }

      public void setPolarity(String polarity) {
         this.polarity = polarity;
      }

      public boolean isShowStateWord() {
         return showStateWord;
      }

      public void setShowStateWord(boolean showStateWord) {
         this.showStateWord = showStateWord;
      }

      /**
       * @return the driver of a badge's leading symbol, or null for the badge's driver.
       */
      public String getLeadingDriver() {
         return leadingDriver;
      }

      public void setLeadingDriver(String leadingDriver) {
         this.leadingDriver = leadingDriver;
      }

      /**
       * @return true when the run is a value run, which a narrow cell never shrinks past its
       * floor; only a text run has it.
       */
      public boolean isValueRun() {
         return valueRun;
      }

      public void setValueRun(boolean valueRun) {
         this.valueRun = valueRun;
      }

      /**
       * @return true when one space sets the run off from a text run before it on its line;
       * only a text run has it.
       */
      public boolean isSpaceBefore() {
         return spaceBefore;
      }

      public void setSpaceBefore(boolean spaceBefore) {
         this.spaceBefore = spaceBefore;
      }

      /**
       * @return true if a number above zero shows a plus sign; sent only when true.
       */
      @JsonInclude(JsonInclude.Include.NON_DEFAULT)
      public boolean isSigned() {
         return signed;
      }

      public void setSigned(boolean signed) {
         this.signed = signed;
      }

      /**
       * @return an info symbol's tooltip design value, or null for none.
       */
      public String getTooltip() {
         return tooltip;
      }

      public void setTooltip(String tooltip) {
         this.tooltip = tooltip;
      }

      /**
       * @return a progress bar's target design value, or null for any other run.
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public String getTarget() {
         return target;
      }

      public void setTarget(String target) {
         this.target = target;
      }

      /**
       * @return a progress bar's fixed width in px, 0 for one that takes the rest of its line,
       *         or null for any other run.
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public Integer getBarWidth() {
         return barWidth;
      }

      public void setBarWidth(Integer barWidth) {
         this.barWidth = barWidth;
      }

      /**
       * @return a progress bar's height in px, or null for any other run.
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public Integer getBarHeight() {
         return barHeight;
      }

      public void setBarHeight(Integer barHeight) {
         this.barHeight = barHeight;
      }

      /**
       * @return a progress bar's track colour, or null for the default or any other run.
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public String getTrack() {
         return track;
      }

      public void setTrack(String track) {
         this.track = track;
      }

      /**
       * @return where a footer's text run takes its value from, or null for its own value.
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public String getSource() {
         return source;
      }

      public void setSource(String source) {
         this.source = source;
      }

      /**
       * @return an icon's stored name, or null for any other run.
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public String getIcon() {
         return icon;
      }

      public void setIcon(String icon) {
         this.icon = icon;
      }

      /**
       * @return an icon's size in px without its circle, or null for any other run.
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public Integer getIconSize() {
         return iconSize;
      }

      public void setIconSize(Integer iconSize) {
         this.iconSize = iconSize;
      }

      /**
       * @return true when an icon has a tinted circle, or null for any other run.
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public Boolean getIconCircle() {
         return iconCircle;
      }

      public void setIconCircle(Boolean iconCircle) {
         this.iconCircle = iconCircle;
      }

      /**
       * @return a trend's type, {@code LINE}, {@code AREA} or {@code BARS}, or null for any other run.
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public String getTrendType() {
         return trendType;
      }

      public void setTrendType(String trendType) {
         this.trendType = trendType;
      }

      /**
       * @return true when a trend marks its last point, or null for any other run.
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public Boolean getEndDot() {
         return endDot;
      }

      public void setEndDot(Boolean endDot) {
         this.endDot = endDot;
      }

      /**
       * @return a trend's fixed width in px, 0 for one that takes the rest of its line, or null for
       *         any other run.
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public Integer getTrendWidth() {
         return trendWidth;
      }

      public void setTrendWidth(Integer trendWidth) {
         this.trendWidth = trendWidth;
      }

      /**
       * @return a trend's height in px, or null for any other run.
       */
      @JsonInclude(JsonInclude.Include.NON_NULL)
      public Integer getTrendHeight() {
         return trendHeight;
      }

      public void setTrendHeight(Integer trendHeight) {
         this.trendHeight = trendHeight;
      }

      private String type = "text";
      private String source;
      private boolean valueRun;
      private boolean spaceBefore;
      private boolean signed;
      private String id;
      private String name;
      private String value = "";
      private String nullText;
      private FormatInfoModel format;
      private FontInfo font;
      private String foreground;
      private boolean breakBefore;
      private String shape;
      private String driver;
      private String background;
      private List<Rule> highlights;
      private boolean hideWhenEmpty;
      private String polarity;
      private boolean showStateWord;
      private String leadingDriver;
      private String tooltip;
      private String target;
      private Integer barWidth;
      private Integer barHeight;
      private String track;
      private String icon;
      private Integer iconSize;
      private Boolean iconCircle;
      private String trendType;
      private Boolean endDot;
      private Integer trendWidth;
      private Integer trendHeight;
   }

   /**
    * A highlight rule of a run.
    */
   @JsonIgnoreProperties(ignoreUnknown = true)
   public static class Rule implements Serializable {
      public String getName() {
         return name;
      }

      public void setName(String name) {
         this.name = name;
      }

      /**
       * @return the condition list in the condition dialog's model form.
       */
      public Object[] getConditions() {
         return conditions;
      }

      public void setConditions(Object[] conditions) {
         this.conditions = conditions;
      }

      public String getForeground() {
         return foreground;
      }

      public void setForeground(String foreground) {
         this.foreground = foreground;
      }

      public String getBackground() {
         return background;
      }

      public void setBackground(String background) {
         this.background = background;
      }

      public FontInfo getFont() {
         return font;
      }

      public void setFont(FontInfo font) {
         this.font = font;
      }

      private String name;
      @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY,
                    property = "jsonType")
      @JsonSubTypes({ @JsonSubTypes.Type(value = ConditionModel.class, name = "condition"),
                      @JsonSubTypes.Type(value = JunctionOperatorModel.class, name = "junction") })
      private Object[] conditions;
      private String foreground;
      private String background;
      private FontInfo font;
   }
}
