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
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package inetsoft.web.wiz.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.ArrayList;
import java.util.List;

/**
 * Response for {@code POST /api/wiz/chart/formatModel}: the STORED format of a chart, read from the
 * same objects {@code /viewsheet/format} writes. Read-only. A value that was never set is null (not
 * the renderer's default), except {@code chartTitleVisible}.
 *
 * <p>The axis getters carry explicit {@code @JsonProperty} names: Jackson's bean-naming rule would
 * otherwise lowercase the leading capitals of {@code getXAxisTitle} to {@code xaxisTitle}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChartFormatModel {
   /** The live runtime id; a restored runtime has a new id, so the caller must adopt it. */
   public String getRuntimeId() { return runtimeId; }
   public void setRuntimeId(String runtimeId) { this.runtimeId = runtimeId; }

   public String getAssemblyName() { return assemblyName; }
   public void setAssemblyName(String assemblyName) { this.assemblyName = assemblyName; }

   /** The title text actually stored on the chart; null when none is stored. */
   public String getChartTitle() { return chartTitle; }
   public void setChartTitle(String chartTitle) { this.chartTitle = chartTitle; }

   public boolean isChartTitleVisible() { return chartTitleVisible; }
   public void setChartTitleVisible(boolean chartTitleVisible) {
      this.chartTitleVisible = chartTitleVisible;
   }

   @JsonProperty("xAxisTitle")
   public String getXAxisTitle() { return xAxisTitle; }
   public void setXAxisTitle(String xAxisTitle) { this.xAxisTitle = xAxisTitle; }

   @JsonProperty("yAxisTitle")
   public String getYAxisTitle() { return yAxisTitle; }
   public void setYAxisTitle(String yAxisTitle) { this.yAxisTitle = yAxisTitle; }

   @JsonProperty("yAxisMin")
   public Double getYAxisMin() { return yAxisMin; }
   public void setYAxisMin(Double yAxisMin) { this.yAxisMin = yAxisMin; }

   @JsonProperty("yAxisMax")
   public Double getYAxisMax() { return yAxisMax; }
   public void setYAxisMax(Double yAxisMax) { this.yAxisMax = yAxisMax; }

   @JsonProperty("yAxisIncrement")
   public Double getYAxisIncrement() { return yAxisIncrement; }
   public void setYAxisIncrement(Double yAxisIncrement) { this.yAxisIncrement = yAxisIncrement; }

   @JsonProperty("yAxisLogarithmic")
   public Boolean getYAxisLogarithmic() { return yAxisLogarithmic; }
   public void setYAxisLogarithmic(Boolean yAxisLogarithmic) {
      this.yAxisLogarithmic = yAxisLogarithmic;
   }

   /** none, top, right, bottom, left or in_place; null when the layout is not one of those. */
   public String getLegendPosition() { return legendPosition; }
   public void setLegendPosition(String legendPosition) { this.legendPosition = legendPosition; }

   public Boolean getFillTimeGap() { return fillTimeGap; }
   public void setFillTimeGap(Boolean fillTimeGap) { this.fillTimeGap = fillTimeGap; }

   public Boolean getFillZero() { return fillZero; }
   public void setFillZero(Boolean fillZero) { this.fillZero = fillZero; }

   public Boolean getFillGapWithDash() { return fillGapWithDash; }
   public void setFillGapWithDash(Boolean fillGapWithDash) {
      this.fillGapWithDash = fillGapWithDash;
   }

   /** The chart's bound fields, each with its stored caption and display format. */
   public List<FieldFormat> getFields() { return fields; }
   public void setFields(List<FieldFormat> fields) { this.fields = fields; }

   @JsonInclude(JsonInclude.Include.NON_NULL)
   public static class FieldFormat {
      public FieldFormat() {
      }

      public FieldFormat(String fullName, String role, String title, Format format) {
         this.fullName = fullName;
         this.role = role;
         this.title = title;
         this.format = format;
      }

      public String getFullName() { return fullName; }
      public void setFullName(String fullName) { this.fullName = fullName; }

      /** "dimension" or "measure". */
      public String getRole() { return role; }
      public void setRole(String role) { this.role = role; }

      /** The field's caption; null when unset. */
      public String getTitle() { return title; }
      public void setTitle(String title) { this.title = title; }

      /** The user-defined display format; null when none is stored. */
      public Format getFormat() { return format; }
      public void setFormat(Format format) { this.format = format; }

      private String fullName;
      private String role;
      private String title;
      private Format format;
   }

   @JsonInclude(JsonInclude.Include.NON_NULL)
   public static class Format {
      public Format() {
      }

      public Format(String format, String formatSpec, String dateSpec, Boolean durationPadZeros) {
         this.format = format;
         this.formatSpec = formatSpec;
         this.dateSpec = dateSpec;
         this.durationPadZeros = durationPadZeros;
      }

      public String getFormat() { return format; }
      public void setFormat(String format) { this.format = format; }

      public String getFormatSpec() { return formatSpec; }
      public void setFormatSpec(String formatSpec) { this.formatSpec = formatSpec; }

      /** The named date style (FULL, LONG, MEDIUM, SHORT) when the pattern is one; else null. */
      public String getDateSpec() { return dateSpec; }
      public void setDateSpec(String dateSpec) { this.dateSpec = dateSpec; }

      /** Only for a duration format. */
      public Boolean getDurationPadZeros() { return durationPadZeros; }
      public void setDurationPadZeros(Boolean durationPadZeros) {
         this.durationPadZeros = durationPadZeros;
      }

      private String format;
      private String formatSpec;
      private String dateSpec;
      private Boolean durationPadZeros;
   }

   private String runtimeId;
   private String assemblyName;
   private String chartTitle;
   private boolean chartTitleVisible;
   private String xAxisTitle;
   private String yAxisTitle;
   private Double yAxisMin;
   private Double yAxisMax;
   private Double yAxisIncrement;
   private Boolean yAxisLogarithmic;
   private String legendPosition;
   private Boolean fillTimeGap;
   private Boolean fillZero;
   private Boolean fillGapWithDash;
   private List<FieldFormat> fields = new ArrayList<>();
}
