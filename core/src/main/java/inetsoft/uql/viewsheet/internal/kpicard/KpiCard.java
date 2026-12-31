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

import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.VSUtil;
import inetsoft.uql.viewsheet.internal.richtitle.Polarity;
import inetsoft.util.Tool;
import inetsoft.util.XMLSerializable;
import org.w3c.dom.Element;

import java.awt.Color;
import java.io.PrintWriter;
import java.io.Serializable;
import java.math.BigInteger;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The stored settings of a KPI card. The bound table, column and aggregate are not here: they
 * are the text's own binding. An empty text is the same as none, and a setting at its default is
 * not written.
 */
public class KpiCard implements XMLSerializable, Cloneable, Serializable {
   /**
    * Where the values come from: calculated from the bound column, or read from one row.
    */
   public enum Mode { CALCULATE, ROW }

   public enum Layout { TREND_BESIDE, TREND_BELOW, CHANGE_BESIDE, CENTRED }

   public enum Comparison { NONE, PREVIOUS_PERIOD, LAST_N, LAST_YEAR }

   public enum Period { DAY, WEEK, MONTH, QUARTER, YEAR }

   /**
    * Which period is the current one: the one the dashboard shows, today's, or a set date's.
    */
   public enum ThisPeriod { FOLLOW, TODAY, DATE }

   public enum ChangeDisplay { PERCENT, DIFFERENCE, BOTH }

   public enum TargetDisplay { DIFFERENCE, PROGRESS }

   public enum Trend { NONE, LINE, AREA, BARS }

   /**
    * The sides of a card, in the order they are saved.
    */
   public enum Side { TOP, LEFT, BOTTOM, RIGHT }

   public Mode getMode() {
      return mode;
   }

   public void setMode(Mode mode) {
      this.mode = mode == null ? Mode.CALCULATE : mode;
   }

   public Layout getLayout() {
      return layout;
   }

   public void setLayout(Layout layout) {
      this.layout = layout == null ? Layout.TREND_BESIDE : layout;
   }

   /**
    * @return the label, which may be a variable or an expression, or null for none.
    */
   public String getLabel() {
      return label;
   }

   public void setLabel(String label) {
      this.label = text(label);
   }

   /**
    * @return the text after the value, which may be a variable or an expression, or null.
    */
   public String getUnit() {
      return unit;
   }

   public void setUnit(String unit) {
      this.unit = text(unit);
   }

   /**
    * @return the date column of the bound table, or null.
    */
   public String getDateField() {
      return dateField;
   }

   public void setDateField(String dateField) {
      this.dateField = text(dateField);
   }

   /**
    * @return the column of the earlier value in the row, or null.
    */
   public String getPreviousColumn() {
      return previousColumn;
   }

   public void setPreviousColumn(String previousColumn) {
      this.previousColumn = text(previousColumn);
   }

   /**
    * @return the column of the target in the row, or null.
    */
   public String getTargetColumn() {
      return targetColumn;
   }

   public void setTargetColumn(String targetColumn) {
      this.targetColumn = text(targetColumn);
   }

   public Comparison getComparison() {
      return comparison;
   }

   public void setComparison(Comparison comparison) {
      this.comparison = comparison == null ? Comparison.NONE : comparison;
   }

   /**
    * @return the unit of the comparison. The last N periods are days, weeks or months, so any
    * other unit reads as months there.
    */
   public Period getComparisonUnit() {
      return comparison == Comparison.LAST_N && comparisonUnit.compareTo(Period.MONTH) > 0 ?
         Period.MONTH : comparisonUnit;
   }

   public void setComparisonUnit(Period unit) {
      comparisonUnit = unit == null ? Period.MONTH : unit;
   }

   /**
    * @return the number of periods of {@link Comparison#LAST_N}, 1 to 999.
    */
   public int getCount() {
      return count;
   }

   public void setCount(int count) {
      this.count = clamp(count, MIN_COUNT, MAX_COUNT);
   }

   public ThisPeriod getThisPeriod() {
      return thisPeriod;
   }

   public void setThisPeriod(ThisPeriod thisPeriod) {
      this.thisPeriod = thisPeriod == null ? ThisPeriod.FOLLOW : thisPeriod;
   }

   /**
    * @return the date of {@link ThisPeriod#DATE}, or null when unset.
    */
   public DynamicValue2 getDate() {
      return date;
   }

   public String getDateValue() {
      return date == null ? null : date.getDValue();
   }

   /**
    * Sets the date's design value; null or empty clears it.
    */
   public void setDateValue(String value) {
      date = text(value) == null ? null : new DynamicValue2(value, XSchema.DATE);
   }

   /**
    * @return true if a period that isn't over is compared with the same part of the earlier one.
    */
   public boolean isLikeWithLike() {
      return likeWithLike;
   }

   public void setLikeWithLike(boolean likeWithLike) {
      this.likeWithLike = likeWithLike;
   }

   public ChangeDisplay getChangeDisplay() {
      return changeDisplay;
   }

   public void setChangeDisplay(ChangeDisplay changeDisplay) {
      this.changeDisplay = changeDisplay == null ? ChangeDisplay.PERCENT : changeDisplay;
   }

   public Polarity getPolarity() {
      return polarity;
   }

   public void setPolarity(Polarity polarity) {
      this.polarity = polarity == null ? Polarity.HIGHER_BETTER : polarity;
   }

   /**
    * @return the author's text beside the change, or null for the automatic one.
    */
   public String getCompareLabel() {
      return compareLabel;
   }

   public void setCompareLabel(String compareLabel) {
      this.compareLabel = text(compareLabel);
   }

   /**
    * @return the target of a calculated card, or null for none.
    */
   public DynamicValue2 getTarget() {
      return target;
   }

   public String getTargetValue() {
      return target == null ? null : target.getDValue();
   }

   /**
    * Sets the target's design value; null or empty clears it.
    */
   public void setTargetValue(String value) {
      target = text(value) == null ? null : new DynamicValue2(value, XSchema.DOUBLE);
   }

   public TargetDisplay getTargetDisplay() {
      return targetDisplay;
   }

   public void setTargetDisplay(TargetDisplay targetDisplay) {
      this.targetDisplay = targetDisplay == null ? TargetDisplay.PROGRESS : targetDisplay;
   }

   /**
    * @return the target's own polarity, or null to use {@link #getPolarity()}.
    */
   public Polarity getTargetPolarity() {
      return targetPolarity;
   }

   public void setTargetPolarity(Polarity targetPolarity) {
      this.targetPolarity = targetPolarity;
   }

   public Trend getTrend() {
      return trend;
   }

   public void setTrend(Trend trend) {
      this.trend = trend == null ? Trend.NONE : trend;
   }

   /**
    * @return the trend's own unit, or null to use {@link #getComparisonUnit()}.
    */
   public Period getTrendUnit() {
      return trendUnit;
   }

   public void setTrendUnit(Period trendUnit) {
      this.trendUnit = trendUnit;
   }

   /**
    * @return the number of points, 2 to 366.
    */
   public int getTrendPoints() {
      return trendPoints;
   }

   public void setTrendPoints(int trendPoints) {
      this.trendPoints = clamp(trendPoints, MIN_TREND_POINTS, MAX_TREND_POINTS);
   }

   public boolean isTrendEndDot() {
      return trendEndDot;
   }

   public void setTrendEndDot(boolean trendEndDot) {
      this.trendEndDot = trendEndDot;
   }

   /**
    * @return the table of the trend when the values are read from a row, or null.
    */
   public String getTrendTable() {
      return trendTable;
   }

   public void setTrendTable(String trendTable) {
      this.trendTable = text(trendTable);
   }

   public String getTrendDateField() {
      return trendDateField;
   }

   public void setTrendDateField(String trendDateField) {
      this.trendDateField = text(trendDateField);
   }

   public String getTrendMeasure() {
      return trendMeasure;
   }

   public void setTrendMeasure(String trendMeasure) {
      this.trendMeasure = text(trendMeasure);
   }

   /**
    * @return the name of the trend's formula.
    */
   public String getTrendAggregate() {
      return trendAggregate;
   }

   public void setTrendAggregate(String trendAggregate) {
      this.trendAggregate = text(trendAggregate) == null ? DEFAULT_AGGREGATE : trendAggregate;
   }

   /**
    * @return the opaque accent, or null for the first colour of the look's palette.
    */
   public Color getAccent() {
      return accent;
   }

   /**
    * Sets the accent without its alpha; null clears it.
    */
   public void setAccent(Color accent) {
      this.accent = accent == null ? null : new Color(accent.getRGB() & 0xFFFFFF);
   }

   /**
    * @return a copy of the sides that have a stripe.
    */
   public EnumSet<Side> getStripes() {
      return stripes.clone();
   }

   public void setStripes(Collection<Side> stripes) {
      EnumSet<Side> sides = EnumSet.noneOf(Side.class);

      if(stripes != null) {
         sides.addAll(stripes);
      }

      this.stripes = sides;
   }

   /**
    * @return the thickness of every stripe, 1 to 12 pixels.
    */
   public int getStripeWidth() {
      return stripeWidth;
   }

   public void setStripeWidth(int stripeWidth) {
      this.stripeWidth = clamp(stripeWidth, MIN_STRIPE_WIDTH, MAX_STRIPE_WIDTH);
   }

   /**
    * @return true if the card's fill is tinted with the accent.
    */
   public boolean isTinted() {
      return tinted;
   }

   public void setTinted(boolean tinted) {
      this.tinted = tinted;
   }

   /**
    * @return the icon's name, or null for none. An unknown name is kept and draws nothing.
    */
   public String getIcon() {
      return icon;
   }

   public void setIcon(String icon) {
      this.icon = text(icon);
   }

   public boolean isIconCircle() {
      return iconCircle;
   }

   public void setIconCircle(boolean iconCircle) {
      this.iconCircle = iconCircle;
   }

   /**
    * Get the values the card's data needs before it is queried.
    * @return the target and the date, those that are set and count for the source.
    */
   public List<DynamicValue> getDataValues() {
      List<DynamicValue> values = new ArrayList<>();

      if(isTargetTyped()) {
         values.add(target);
      }

      if(date != null && mode == Mode.CALCULATE) {
         values.add(date);
      }

      return values;
   }

   // also those of the source that isn't used
   private List<DynamicValue> getStoredValues() {
      return Stream.<DynamicValue>of(target, date).filter(Objects::nonNull).toList();
   }

   /**
    * @return true if the target is the one written in the settings. A mapped column wins over it.
    */
   public boolean isTargetTyped() {
      return target != null && (mode == Mode.CALCULATE || targetColumn == null);
   }

   /**
    * @return true if the trend is read from its own table.
    */
   public boolean isTrendTableUsed() {
      return mode == Mode.ROW && trend != Trend.NONE && trendTable != null;
   }

   public void resetRuntimeValues() {
      getStoredValues().forEach(value -> value.setRValue(null));
   }

   /**
    * Compares the settings the card's data comes from. Those of the source that isn't used have
    * no effect.
    * @param card the other settings, or null for none.
    * @return true if a card of the other settings has the same data.
    */
   public boolean hasSameData(KpiCard card) {
      return card != null && dataState().equals(card.dataState());
   }

   private List<Object> dataState() {
      List<Object> state = new ArrayList<>(Arrays.asList(
         mode, isTargetTyped() ? getTargetValue() : null, trend != Trend.NONE, trendUnit,
         trendPoints));
      state.addAll(mode == Mode.ROW ?
         Arrays.asList(previousColumn, targetColumn, trendTable, trendDateField, trendMeasure,
                       trendAggregate) :
         Arrays.asList(dateField, comparison, getComparisonUnit(), count, thisPeriod,
                       getDateValue(), likeWithLike));
      return state;
   }

   /**
    * Renames an assembly or a variable in every setting that may hold one. In an expression the
    * names of the card's own objects mean those, whatever assembly has the same name.
    */
   public void renameDepended(String oname, String nname, Viewsheet vs) {
      for(DynamicValue value : getStoredValues()) {
         rename(oname, nname, value, vs);
      }

      label = rename(oname, nname, label, vs);
      unit = rename(oname, nname, unit, vs);
      compareLabel = rename(oname, nname, compareLabel, vs);
   }

   private static String rename(String oname, String nname, String text, Viewsheet vs) {
      DynamicValue value = new DynamicValue(text);
      rename(oname, nname, value, vs);
      return value.getDValue();
   }

   private static void rename(String oname, String nname, DynamicValue value, Viewsheet vs) {
      if(!VSUtil.isScriptValue(value.getDValue()) || !KpiCardNames.isOwnObject(oname)) {
         VSUtil.renameDynamicValueDepended(oname, nname, value, vs);
      }
   }

   /**
    * Renames a column of the bound table. The trend's columns are of its own table, see
    * {@link #renameTrendColumn}.
    * @return true if a setting changed.
    */
   public boolean renameColumn(String oname, String nname) {
      return rename(oname, nname, this::getDateField, this::setDateField) |
         rename(oname, nname, this::getPreviousColumn, this::setPreviousColumn) |
         rename(oname, nname, this::getTargetColumn, this::setTargetColumn);
   }

   /**
    * Renames a column of the trend's table.
    * @return true if a setting changed.
    */
   public boolean renameTrendColumn(String oname, String nname) {
      return rename(oname, nname, this::getTrendDateField, this::setTrendDateField) |
         rename(oname, nname, this::getTrendMeasure, this::setTrendMeasure);
   }

   /**
    * Renames the trend's table.
    * @return true if a setting changed.
    */
   public boolean renameTable(String oname, String nname) {
      return rename(oname, nname, this::getTrendTable, this::setTrendTable);
   }

   private static boolean rename(String oname, String nname, Supplier<String> getter,
                                 Consumer<String> setter)
   {
      if(oname == null || !oname.equals(getter.get())) {
         return false;
      }

      setter.accept(nname);
      return true;
   }

   @Override
   public void writeXML(PrintWriter writer) {
      writer.print("<" + TAG);
      attribute(writer, "mode", mode, Mode.CALCULATE);
      attribute(writer, "layout", layout, Layout.TREND_BESIDE);

      if(accent != null) {
         writer.print(String.format(" accent=\"#%06x\"", accent.getRGB() & 0xFFFFFF));
      }

      if(!stripes.isEmpty()) {
         StringJoiner sides = new StringJoiner(",");
         stripes.forEach(side -> sides.add(name(side)));
         writer.print(" stripes=\"" + sides + "\"");
      }

      attribute(writer, "stripeWidth", stripeWidth, DEFAULT_STRIPE_WIDTH);
      attribute(writer, "tinted", tinted, false);

      if(icon != null) {
         writer.print(" icon=\"" + Tool.escape(Tool.replaceXMLIllegalChars(icon)) + "\"");
      }

      attribute(writer, "iconCircle", iconCircle, false);
      writer.println(">");
      element(writer, "label", label);
      element(writer, "unit", unit);
      element(writer, "dateField", dateField);
      element(writer, "previousColumn", previousColumn);
      element(writer, "targetColumn", targetColumn);

      if(hasComparison()) {
         writer.print("<comparison");
         attribute(writer, "type", comparison, Comparison.NONE);
         attribute(writer, "unit", getComparisonUnit(), Period.MONTH);
         attribute(writer, "count", count, DEFAULT_COUNT);
         attribute(writer, "period", thisPeriod, ThisPeriod.FOLLOW);
         attribute(writer, "likeWithLike", likeWithLike, true);
         attribute(writer, "show", changeDisplay, ChangeDisplay.PERCENT);
         attribute(writer, "better", polarity, Polarity.HIGHER_BETTER);
         writer.println(">");
         element(writer, "date", getDateValue());
         element(writer, "label", compareLabel);
         writer.println("</comparison>");
      }

      if(target != null || targetDisplay != TargetDisplay.PROGRESS || targetPolarity != null) {
         writer.print("<target");
         attribute(writer, "show", targetDisplay, TargetDisplay.PROGRESS);
         attribute(writer, "better", targetPolarity, null);
         writer.println(">");
         element(writer, "value", getTargetValue());
         writer.println("</target>");
      }

      if(hasTrend()) {
         writer.print("<trend");
         attribute(writer, "type", trend, Trend.NONE);
         attribute(writer, "unit", trendUnit, null);
         attribute(writer, "points", trendPoints, DEFAULT_TREND_POINTS);
         attribute(writer, "endDot", trendEndDot, true);
         writer.println(">");
         element(writer, "table", trendTable);
         element(writer, "dateField", trendDateField);
         element(writer, "measure", trendMeasure);
         element(writer, "aggregate",
                 DEFAULT_AGGREGATE.equals(trendAggregate) ? null : trendAggregate);
         writer.println("</trend>");
      }

      writer.println("</" + TAG + ">");
   }

   private boolean hasComparison() {
      return comparison != Comparison.NONE || getComparisonUnit() != Period.MONTH ||
         count != DEFAULT_COUNT || thisPeriod != ThisPeriod.FOLLOW || date != null ||
         !likeWithLike || changeDisplay != ChangeDisplay.PERCENT ||
         polarity != Polarity.HIGHER_BETTER || compareLabel != null;
   }

   private boolean hasTrend() {
      return trend != Trend.NONE || trendUnit != null || trendPoints != DEFAULT_TREND_POINTS ||
         !trendEndDot || trendTable != null || trendDateField != null || trendMeasure != null ||
         !DEFAULT_AGGREGATE.equals(trendAggregate);
   }

   private static void attribute(PrintWriter writer, String name, Object value, Object def) {
      if(!Objects.equals(value, def)) {
         writer.print(" " + name + "=\"" + (value instanceof Enum<?> e ? name(e) : value) + "\"");
      }
   }

   private static void element(PrintWriter writer, String tag, String value) {
      if(value != null) {
         writer.println("<" + tag + "><![CDATA[" + Tool.cdataText(value) + "]]></" + tag + ">");
      }
   }

   /**
    * Reads the settings. A missing or malformed one gets its default, a number out of its range
    * the nearest end.
    */
   @Override
   public void parseXML(Element elem) throws Exception {
      setMode(parse(elem, "mode", Mode.class));
      setLayout(parse(elem, "layout", Layout.class));
      setAccent(parseColor(Tool.getAttribute(elem, "accent")));
      setStripes(parseSides(Tool.getAttribute(elem, "stripes")));
      setStripeWidth(parseInt(elem, "stripeWidth", DEFAULT_STRIPE_WIDTH));
      setTinted(parseBoolean(elem, "tinted", false));
      setIcon(Tool.getAttribute(elem, "icon"));
      setIconCircle(parseBoolean(elem, "iconCircle", false));
      setLabel(child(elem, "label"));
      setUnit(child(elem, "unit"));
      setDateField(child(elem, "dateField"));
      setPreviousColumn(child(elem, "previousColumn"));
      setTargetColumn(child(elem, "targetColumn"));

      Element node = Tool.getChildNodeByTagName(elem, "comparison");
      setComparison(parse(node, "type", Comparison.class));
      setComparisonUnit(parse(node, "unit", Period.class));
      setCount(parseInt(node, "count", DEFAULT_COUNT));
      setThisPeriod(parse(node, "period", ThisPeriod.class));
      setLikeWithLike(parseBoolean(node, "likeWithLike", true));
      setChangeDisplay(parse(node, "show", ChangeDisplay.class));
      setPolarity(parse(node, "better", Polarity.class));
      setDateValue(child(node, "date"));
      setCompareLabel(child(node, "label"));

      node = Tool.getChildNodeByTagName(elem, "target");
      setTargetDisplay(parse(node, "show", TargetDisplay.class));
      setTargetPolarity(parse(node, "better", Polarity.class));
      setTargetValue(child(node, "value"));

      node = Tool.getChildNodeByTagName(elem, "trend");
      setTrend(parse(node, "type", Trend.class));
      setTrendUnit(parse(node, "unit", Period.class));
      setTrendPoints(parseInt(node, "points", DEFAULT_TREND_POINTS));
      setTrendEndDot(parseBoolean(node, "endDot", true));
      setTrendTable(child(node, "table"));
      setTrendDateField(child(node, "dateField"));
      setTrendMeasure(child(node, "measure"));
      setTrendAggregate(child(node, "aggregate"));
   }

   private static String attribute(Element elem, String name) {
      return elem == null ? null : Tool.getAttribute(elem, name);
   }

   // untrimmed, as a unit may start with a space
   private static String child(Element elem, String tag) {
      return elem == null ? null :
         Tool.getValue(Tool.getChildNodeByTagName(elem, tag), false, false);
   }

   // null for a missing or unknown name
   private static <E extends Enum<E>> E parse(Element elem, String name, Class<E> type) {
      return parse(attribute(elem, name), type);
   }

   private static <E extends Enum<E>> E parse(String text, Class<E> type) {
      for(E value : type.getEnumConstants()) {
         if(name(value).equals(text)) {
            return value;
         }
      }

      return null;
   }

   private static boolean parseBoolean(Element elem, String name, boolean def) {
      String text = attribute(elem, name);
      return def ? !"false".equals(text) : "true".equals(text);
   }

   private static int parseInt(Element elem, String name, int def) {
      String text = attribute(elem, name);

      if(text == null || !text.trim().matches("-?[0-9]{1,100}")) {
         return def;
      }

      // too large for an int is still out of range, not malformed
      return new BigInteger(text.trim()).max(BigInteger.valueOf(Integer.MIN_VALUE))
         .min(BigInteger.valueOf(Integer.MAX_VALUE)).intValue();
   }

   private static Color parseColor(String text) {
      return text == null || !text.matches("#[0-9a-fA-F]{6}") ? null :
         new Color(Integer.parseInt(text.substring(1), 16));
   }

   private static List<Side> parseSides(String text) {
      return text == null ? List.of() : Arrays.stream(text.split(","))
         .map(name -> parse(name.trim(), Side.class)).filter(Objects::nonNull).toList();
   }

   // TREND_BESIDE is saved as trendBeside
   private static String name(Enum<?> value) {
      String[] words = value.name().toLowerCase(Locale.ROOT).split("_");
      StringBuilder name = new StringBuilder(words[0]);

      for(int i = 1; i < words.length; i++) {
         name.append(Character.toUpperCase(words[i].charAt(0))).append(words[i].substring(1));
      }

      return name.toString();
   }

   private static String text(String value) {
      return value == null || value.isEmpty() ? null : value;
   }

   private static int clamp(int value, int min, int max) {
      return Math.max(min, Math.min(max, value));
   }

   @Override
   public KpiCard clone() {
      try {
         KpiCard copy = (KpiCard) super.clone();
         copy.stripes = stripes.clone();
         copy.date = date == null ? null : (DynamicValue2) date.clone();
         copy.target = target == null ? null : (DynamicValue2) target.clone();
         return copy;
      }
      catch(CloneNotSupportedException ex) {
         throw new IllegalStateException(ex);
      }
   }

   @Override
   public boolean equals(Object obj) {
      return obj instanceof KpiCard card && state().equals(card.state());
   }

   @Override
   public int hashCode() {
      return state().hashCode();
   }

   // every setting's design value
   private List<Object> state() {
      return Arrays.asList(
         mode, layout, label, unit, dateField, previousColumn, targetColumn, comparison,
         getComparisonUnit(), count, thisPeriod, getDateValue(), likeWithLike, changeDisplay,
         polarity, compareLabel, getTargetValue(), targetDisplay, targetPolarity, trend,
         trendUnit, trendPoints, trendEndDot, trendTable, trendDateField, trendMeasure,
         trendAggregate, accent, stripes, stripeWidth, tinted, icon, iconCircle);
   }

   /**
    * The element the settings are saved in.
    */
   public static final String TAG = "kpiCard";
   /**
    * The size of a new card.
    */
   public static final int DEFAULT_WIDTH = 220;
   /**
    * The height of a new card, and the least one a card gets from its content.
    */
   public static final int DEFAULT_HEIGHT = 100;
   /**
    * The padding a card is made with, on each side.
    */
   public static final int DEFAULT_PADDING = 12;
   public static final int DEFAULT_COUNT = 13;
   public static final int MIN_COUNT = 1;
   public static final int MAX_COUNT = 999;
   public static final int DEFAULT_TREND_POINTS = 12;
   public static final int MIN_TREND_POINTS = 2;
   public static final int MAX_TREND_POINTS = 366;
   public static final int DEFAULT_STRIPE_WIDTH = 4;
   public static final int MIN_STRIPE_WIDTH = 1;
   public static final int MAX_STRIPE_WIDTH = 12;
   public static final String DEFAULT_AGGREGATE = "Sum";

   private Mode mode = Mode.CALCULATE;
   private Layout layout = Layout.TREND_BESIDE;
   private String label;
   private String unit;
   private String dateField;
   private String previousColumn;
   private String targetColumn;
   private Comparison comparison = Comparison.NONE;
   private Period comparisonUnit = Period.MONTH;
   private int count = DEFAULT_COUNT;
   private ThisPeriod thisPeriod = ThisPeriod.FOLLOW;
   private DynamicValue2 date;
   private boolean likeWithLike = true;
   private ChangeDisplay changeDisplay = ChangeDisplay.PERCENT;
   private Polarity polarity = Polarity.HIGHER_BETTER;
   private String compareLabel;
   private DynamicValue2 target;
   private TargetDisplay targetDisplay = TargetDisplay.PROGRESS;
   private Polarity targetPolarity;
   private Trend trend = Trend.NONE;
   private Period trendUnit;
   private int trendPoints = DEFAULT_TREND_POINTS;
   private boolean trendEndDot = true;
   private String trendTable;
   private String trendDateField;
   private String trendMeasure;
   private String trendAggregate = DEFAULT_AGGREGATE;
   private Color accent;
   private EnumSet<Side> stripes = EnumSet.noneOf(Side.class);
   private int stripeWidth = DEFAULT_STRIPE_WIDTH;
   private boolean tinted;
   private String icon;
   private boolean iconCircle;
}
