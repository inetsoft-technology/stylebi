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
package inetsoft.report.composition.execution;

import inetsoft.uql.ColumnSelection;
import inetsoft.uql.XCondition;
import inetsoft.uql.asset.*;
import inetsoft.uql.schema.UserVariable;
import inetsoft.uql.schema.XSchema;
import inetsoft.uql.viewsheet.*;
import inetsoft.uql.viewsheet.internal.*;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import org.springframework.test.util.ReflectionTestUtils;

import java.awt.Color;
import java.util.*;

/**
 * A table that is a host of its own, whatever the tables of the product do.
 */
public final class RichTitleTestHost {
   private RichTitleTestHost() {
   }

   /**
    * Adds a modern marked host of the chart's data to the chart's sheet.
    */
   public static HostAssembly add(ChartVSAssembly chart, String name, RichTitle title) {
      HostAssembly host = new HostAssembly(chart.getViewsheet(), name);
      bind(chart, host);
      host.getHostInfo().setRichTitle(title);
      return host;
   }

   /**
    * Adds a modern marked table of the chart's data to the chart's sheet.
    */
   public static <T extends TableVSAssembly> T bind(ChartVSAssembly chart, T table) {
      Viewsheet vs = chart.getViewsheet();
      String source = chart.getTableName();
      table.setSourceInfo(new SourceInfo(SourceInfo.ASSET, null, source));
      TableAssembly data = (TableAssembly) vs.getBaseWorksheet().getAssembly(source);
      table.setColumnSelection((ColumnSelection) data.getColumnSelection(true).clone());
      vs.addAssembly(table);
      table.getVSAssemblyInfo().setVizMark(VizMark.MODERN_LIGHT);
      return table;
   }

   /**
    * A title of one cell with the runs.
    */
   public static RichTitle title(TitleRun... runs) {
      RichTitle title = new RichTitle();
      title.getColumns().add(new TitleColumn(TitleColumn.Width.FILL, TitleColumn.Align.START));
      title.getRows().add(new TitleRow(0, TitleRow.VAlign.BASELINE));
      TitleCell cell = new TitleCell(0, 0);
      cell.getRuns().addAll(List.of(runs));
      title.getCells().add(cell);
      return title;
   }

   /**
    * Gives the run a rule named Hot, red, for a driver over the threshold.
    */
   public static <T extends TitleRun> T hot(T run, Object threshold) {
      RunHighlight rule =
         RichTitleRuleFixtures.rule("Hot", XSchema.DOUBLE, XCondition.GREATER_THAN, threshold);
      rule.setRunForeground(RunColor.fixed(Color.RED));
      RunHighlightGroup group = new RunHighlightGroup();
      group.addHighlight(rule.getName(), rule);
      run.setHighlightGroup(group);
      return run;
   }

   /**
    * A threshold that runs a script.
    */
   public static ExpressionValue expression(String script) {
      ExpressionValue value = new ExpressionValue();
      value.setType(ExpressionValue.JAVASCRIPT);
      value.setExpression(script);
      return value;
   }

   public static class HostAssembly extends TableVSAssembly {
      public HostAssembly() {
      }

      public HostAssembly(Viewsheet vs, String name) {
         super(vs, name);
      }

      @Override
      protected VSAssemblyInfo createInfo() {
         return new HostInfo();
      }

      public HostInfo getHostInfo() {
         return (HostInfo) getVSAssemblyInfo();
      }

      @Override
      public void getViewDependeds(Set<AssemblyRef> set, boolean self) {
         super.getViewDependeds(set, self);
         getHostInfo().getRichTitleDependeds(set);
      }

      @Override
      public UserVariable[] getAllVariables() {
         List<UserVariable> list = new ArrayList<>();
         Viewsheet.mergeVariables(list, super.getAllVariables());

         if(getHostInfo().getRichTitle() != null) {
            Viewsheet.mergeVariables(list, getHostInfo().getRichTitle().getAllVariables());
         }

         return list.toArray(new UserVariable[0]);
      }
   }

   public static class HostInfo extends TableVSAssemblyInfo implements RichTitleAssemblyInfo {
      @Override
      public RichTitle getRichTitle() {
         TitleInfo info = titleInfo();
         return info == null ? null : info.getRichTitle();
      }

      @Override
      public void setRichTitle(RichTitle title) {
         titleInfo().setRichTitle(title);
      }

      @Override
      public TrendPoints getTrendPoints() {
         return trendPoints;
      }

      public void setTrendPoints(TrendPoints trendPoints) {
         this.trendPoints = trendPoints;
      }

      @Override
      public synchronized ResolvedTitleCache getRichTitleCache() {
         if(cache == null) {
            cache = new ResolvedTitleCache();
         }

         return cache;
      }

      @Override
      public List<DynamicValue> getTitleDynamicValues() {
         RichTitle rich = getRichTitle();
         return rich != null ? rich.getDynamicValues() : titleInfo().getViewDynamicValues();
      }

      @Override
      public List<DynamicValue> getViewDynamicValues(boolean all) {
         List<DynamicValue> values = super.getViewDynamicValues(all);

         if(getRichTitle() != null) {
            // a table lists the plain value and the rich ones
            Object plain = ReflectionTestUtils.getField(titleInfo(), "title");
            values.removeIf(value -> value == plain);
         }

         return values;
      }

      @Override
      public String getTitle() {
         RichTitle rich = getRuntimeRichTitle();
         return rich == null ? super.getTitle() :
            RichTitleText.flatten(rich, getRichTitleFormat(), getRunTranslator());
      }

      @Override
      public void setTitle(String title) {
         if(getRichTitle() == null) {
            super.setTitle(title);
         }
         else {
            getRichTitle().writeTitleRun(title);
         }
      }

      @Override
      public int getTitleHeight() {
         return isRichTitleAutoHeight() ? resolveRichTitle().getLaneHeight() :
            super.getTitleHeight();
      }

      @Override
      public HostInfo clone(boolean shallow) {
         HostInfo info = (HostInfo) super.clone(shallow);
         info.cache = null;
         return info;
      }

      private TitleInfo titleInfo() {
         return (TitleInfo) ReflectionTestUtils.getField(
            this, TableDataVSAssemblyInfo.class, "titleInfo");
      }

      private TrendPoints trendPoints = TrendPoints.NONE;
      private transient ResolvedTitleCache cache;
   }

   /**
    * A host that supplies all a card does, each as set.
    */
   public static class CardInfo extends HostInfo {
      public CardInfo(RichTitle title) {
         setVizMark(VizMark.MODERN_LIGHT);
         setRichTitle(title);
      }

      @Override
      public TrendPoints getTrendPoints() {
         return points;
      }

      @Override
      public Color getRichTitleAccent(boolean dark) {
         return dark ? darkAccent : lightAccent;
      }

      @Override
      public boolean isRichTitleValueWhole() {
         return wholeValues;
      }

      @Override
      public Locale getRichTitleLocale() {
         return locale;
      }

      public TrendPoints points = TrendPoints.NONE;
      public Color lightAccent;
      public Color darkAccent;
      public boolean wholeValues;
      public Locale locale;
   }
}
