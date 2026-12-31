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
package inetsoft.web.composer.vs.kpicard;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard;
import inetsoft.uql.viewsheet.internal.kpicard.KpiCard.*;
import inetsoft.uql.viewsheet.internal.richtitle.Polarity;
import org.immutables.serial.Serial;
import org.immutables.value.Value;

import javax.annotation.Nullable;
import java.awt.Color;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * The settings of a KPI card as its form has them, see {@link KpiCard}. Null is none, or for a
 * setting that always has a value the one the card has.
 */
@Value.Immutable
@Serial.Structural
@JsonSerialize(as = ImmutableKpiCardModel.class)
@JsonDeserialize(as = ImmutableKpiCardModel.class)
@JsonIgnoreProperties(ignoreUnknown = true)
public abstract class KpiCardModel {
   @Nullable
   public abstract Mode mode();

   @Nullable
   public abstract Layout layout();

   @Nullable
   public abstract String label();

   @Nullable
   public abstract String unit();

   @Nullable
   public abstract String dateField();

   @Nullable
   public abstract String previousColumn();

   @Nullable
   public abstract String targetColumn();

   @Nullable
   public abstract Comparison comparison();

   @Nullable
   public abstract Period comparisonUnit();

   @Nullable
   public abstract Integer count();

   @Nullable
   public abstract ThisPeriod thisPeriod();

   /**
    * @return the date's design value: a date, a variable or an expression.
    */
   @Nullable
   public abstract String date();

   @Nullable
   public abstract Boolean likeWithLike();

   @Nullable
   public abstract ChangeDisplay changeDisplay();

   @Nullable
   public abstract Polarity polarity();

   @Nullable
   public abstract String compareLabel();

   /**
    * @return the target's design value: a plain number, a variable or an expression.
    */
   @Nullable
   public abstract String target();

   @Nullable
   public abstract TargetDisplay targetDisplay();

   /**
    * @return null to follow {@link #polarity}.
    */
   @Nullable
   public abstract Polarity targetPolarity();

   @Nullable
   public abstract Trend trend();

   /**
    * @return null to follow {@link #comparisonUnit}.
    */
   @Nullable
   public abstract Period trendUnit();

   @Nullable
   public abstract Integer trendPoints();

   @Nullable
   public abstract Boolean trendEndDot();

   @Nullable
   public abstract String trendTable();

   @Nullable
   public abstract String trendDateField();

   @Nullable
   public abstract String trendMeasure();

   @Nullable
   public abstract String trendAggregate();

   /**
    * @return the color as {@code #rrggbb}, or null for the look's own.
    */
   @Nullable
   public abstract String accent();

   @Nullable
   public abstract List<Side> stripes();

   @Nullable
   public abstract Integer stripeWidth();

   @Nullable
   public abstract Boolean tinted();

   @Nullable
   public abstract String icon();

   @Nullable
   public abstract Boolean iconCircle();

   public static KpiCardModel of(KpiCard card) {
      return builder()
         .mode(card.getMode())
         .layout(card.getLayout())
         .label(card.getLabel())
         .unit(card.getUnit())
         .dateField(card.getDateField())
         .previousColumn(card.getPreviousColumn())
         .targetColumn(card.getTargetColumn())
         .comparison(card.getComparison())
         .comparisonUnit(card.getComparisonUnit())
         .count(card.getCount())
         .thisPeriod(card.getThisPeriod())
         .date(card.getDateValue())
         .likeWithLike(card.isLikeWithLike())
         .changeDisplay(card.getChangeDisplay())
         .polarity(card.getPolarity())
         .compareLabel(card.getCompareLabel())
         .target(card.getTargetValue())
         .targetDisplay(card.getTargetDisplay())
         .targetPolarity(card.getTargetPolarity())
         .trend(card.getTrend())
         .trendUnit(card.getTrendUnit())
         .trendPoints(card.getTrendPoints())
         .trendEndDot(card.isTrendEndDot())
         .trendTable(card.getTrendTable())
         .trendDateField(card.getTrendDateField())
         .trendMeasure(card.getTrendMeasure())
         .trendAggregate(card.getTrendAggregate())
         .accent(hex(card.getAccent()))
         .stripes(card.getStripes())
         .stripeWidth(card.getStripeWidth())
         .tinted(card.isTinted())
         .icon(card.getIcon())
         .iconCircle(card.isIconCircle())
         .build();
   }

   /**
    * @return the settings as they were sent.
    */
   KpiCard toCard() {
      KpiCard card = new KpiCard();
      write(card);
      card.setLabel(label());
      card.setUnit(unit());
      card.setCompareLabel(compareLabel());
      return card;
   }

   /**
    * Puts the settings into a card. A text the author changed gets no line breaks, and a blank
    * one is none.
    */
   void applyTo(KpiCard card) {
      write(card);
      card.setLabel(typed(label(), card.getLabel()));
      card.setUnit(typed(unit(), card.getUnit()));
      card.setCompareLabel(typed(compareLabel(), card.getCompareLabel()));
   }

   private void write(KpiCard card) {
      set(mode(), card::setMode);
      set(layout(), card::setLayout);
      card.setDateField(dateField());
      card.setPreviousColumn(previousColumn());
      card.setTargetColumn(targetColumn());
      set(comparison(), card::setComparison);
      set(comparisonUnit(), card::setComparisonUnit);
      set(count(), card::setCount);
      set(thisPeriod(), card::setThisPeriod);
      card.setDateValue(date());
      set(likeWithLike(), card::setLikeWithLike);
      set(changeDisplay(), card::setChangeDisplay);
      set(polarity(), card::setPolarity);
      card.setTargetValue(target());
      set(targetDisplay(), card::setTargetDisplay);
      card.setTargetPolarity(targetPolarity());
      set(trend(), card::setTrend);
      card.setTrendUnit(trendUnit());
      set(trendPoints(), card::setTrendPoints);
      set(trendEndDot(), card::setTrendEndDot);
      card.setTrendTable(trendTable());
      card.setTrendDateField(trendDateField());
      card.setTrendMeasure(trendMeasure());
      card.setTrendAggregate(trendAggregate());
      card.setAccent(color(accent()));
      set(stripes(), card::setStripes);
      set(stripeWidth(), card::setStripeWidth);
      set(tinted(), card::setTinted);
      card.setIcon(icon());
      set(iconCircle(), card::setIconCircle);
   }

   private static <T> void set(T value, Consumer<T> setter) {
      if(value != null) {
         setter.accept(value);
      }
   }

   // a break in an expression can be a part of the script
   private static String typed(String text, String stored) {
      if(text == null || text.equals(stored) || text.startsWith("=")) {
         return text;
      }

      return text.isBlank() ? null : LINE_BREAKS.matcher(text).replaceAll(" ");
   }

   /**
    * @return the color as {@code #rrggbb}, or null for none.
    */
   static String hex(Color color) {
      return color == null ? null : String.format("#%06x", color.getRGB() & 0xFFFFFF);
   }

   private static Color color(String text) {
      return text == null || !COLOR.matcher(text).matches() ? null :
         new Color(Integer.parseInt(text.substring(1), 16));
   }

   public static Builder builder() {
      return new Builder();
   }

   public static class Builder extends ImmutableKpiCardModel.Builder {
   }

   private static final Pattern LINE_BREAKS = Pattern.compile("\\R+");
   private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
}
