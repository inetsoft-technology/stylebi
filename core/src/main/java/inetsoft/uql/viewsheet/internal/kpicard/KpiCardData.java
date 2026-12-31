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

import inetsoft.uql.viewsheet.internal.richtitle.ShortTexts;

import java.util.*;

/**
 * The runtime values of one KPI card. It holds them and calculates nothing.
 *
 * @param value         the main value, of any type.
 * @param previous      the earlier value.
 * @param change        the value less the earlier one.
 * @param percentChange the change as a fraction.
 * @param target        the target.
 * @param targetChange  the value less the target.
 * @param targetPercent the value as a fraction of the target.
 * @param period        the text of the current period.
 * @param compareLabel  the text beside the change.
 * @param targetLabel   the text beside the target.
 * @param targetTexts   how that text gives way without room, or null.
 * @param fields        the columns of the row by name, in the row's order.
 * @param trend         the points, oldest first and evenly spaced; null is a gap, an empty list
 *                      no trend. Only the newest 366 are kept.
 * @param moreRows      true if the data had more rows than the one read.
 * @param limited       true if a read reached its row limit, so that numbers can be incomplete.
 * @param error         why the values are missing, or null.
 */
public record KpiCardData(Object value, Number previous, Number change, Number percentChange,
                          Number target, Number targetChange, Number targetPercent, String period,
                          String compareLabel, String targetLabel, ShortTexts targetTexts,
                          Map<String, Object> fields, List<Double> trend, boolean moreRows,
                          boolean limited, String error)
{
   public KpiCardData {
      fields = fields == null ? Map.of() :
         Collections.unmodifiableMap(new LinkedHashMap<>(fields));
      int size = trend == null ? 0 : trend.size();
      // List.copyOf refuses a gap
      trend = size == 0 ? List.of() : Collections.unmodifiableList(new ArrayList<>(
         trend.subList(Math.max(0, size - KpiCard.MAX_TREND_POINTS), size)));
   }

   /**
    * Get what {@code card.<name>} reads.
    * @return the value, or null when it is missing or the name is unknown.
    */
   public Object get(String name) {
      return name == null ? null : switch(name) {
         case KpiCardNames.VALUE -> value;
         case KpiCardNames.PREVIOUS -> previous;
         case KpiCardNames.CHANGE -> change;
         case KpiCardNames.PERCENT_CHANGE -> percentChange;
         case KpiCardNames.TARGET -> target;
         case KpiCardNames.TARGET_CHANGE -> targetChange;
         case KpiCardNames.TARGET_PERCENT -> targetPercent;
         case KpiCardNames.PERIOD -> period;
         case KpiCardNames.COMPARE_LABEL -> compareLabel;
         case KpiCardNames.TARGET_LABEL -> targetLabel;
         default -> null;
      };
   }

   public static Builder builder() {
      return new Builder();
   }

   /**
    * @return a builder that starts with these values.
    */
   public Builder toBuilder() {
      return new Builder().value(value).previous(previous).change(change)
         .percentChange(percentChange).target(target).targetChange(targetChange)
         .targetPercent(targetPercent).period(period).compareLabel(compareLabel)
         .targetLabel(targetLabel).targetTexts(targetTexts).fields(fields).trend(trend)
         .moreRows(moreRows).limited(limited).error(error);
   }

   /**
    * No values at all, as after a failed query.
    */
   public static final KpiCardData EMPTY = builder().build();

   /**
    * Values that show every piece the settings can ask for, to measure or preview a card without
    * its data.
    */
   public static KpiCardData sample(KpiCard card) {
      List<Double> points = new ArrayList<>();

      for(int i = 0; i < card.getTrendPoints(); i++) {
         points.add((double) i);
      }

      return builder().value(1234).previous(1000).change(234).percentChange(0.234).target(2000)
         .targetChange(-766).targetPercent(0.617).period(SAMPLE_TEXT)
         .compareLabel(card.getCompareLabel() == null ? SAMPLE_TEXT : card.getCompareLabel())
         .targetLabel(SAMPLE_TEXT).trend(points).build();
   }

   private static final String SAMPLE_TEXT = "XXXXX";

   public static final class Builder {
      private Builder() {
      }

      public Builder value(Object value) {
         this.value = value;
         return this;
      }

      public Builder previous(Number previous) {
         this.previous = previous;
         return this;
      }

      public Builder change(Number change) {
         this.change = change;
         return this;
      }

      public Builder percentChange(Number percentChange) {
         this.percentChange = percentChange;
         return this;
      }

      public Builder target(Number target) {
         this.target = target;
         return this;
      }

      public Builder targetChange(Number targetChange) {
         this.targetChange = targetChange;
         return this;
      }

      public Builder targetPercent(Number targetPercent) {
         this.targetPercent = targetPercent;
         return this;
      }

      public Builder period(String period) {
         this.period = period;
         return this;
      }

      public Builder compareLabel(String compareLabel) {
         this.compareLabel = compareLabel;
         return this;
      }

      public Builder targetLabel(String targetLabel) {
         this.targetLabel = targetLabel;
         return this;
      }

      public Builder targetTexts(ShortTexts targetTexts) {
         this.targetTexts = targetTexts;
         return this;
      }

      public Builder fields(Map<String, Object> fields) {
         this.fields = fields;
         return this;
      }

      public Builder trend(List<Double> trend) {
         this.trend = trend;
         return this;
      }

      public Builder moreRows(boolean moreRows) {
         this.moreRows = moreRows;
         return this;
      }

      public Builder limited(boolean limited) {
         this.limited = limited;
         return this;
      }

      public Builder error(String error) {
         this.error = error;
         return this;
      }

      public KpiCardData build() {
         return new KpiCardData(value, previous, change, percentChange, target, targetChange,
                                targetPercent, period, compareLabel, targetLabel, targetTexts,
                                fields, trend, moreRows, limited, error);
      }

      private Object value;
      private Number previous;
      private Number change;
      private Number percentChange;
      private Number target;
      private Number targetChange;
      private Number targetPercent;
      private String period;
      private String compareLabel;
      private String targetLabel;
      private ShortTexts targetTexts;
      private Map<String, Object> fields;
      private List<Double> trend;
      private boolean moreRows;
      private boolean limited;
      private String error;
   }
}
