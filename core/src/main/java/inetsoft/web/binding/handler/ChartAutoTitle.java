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
package inetsoft.web.binding.handler;

import inetsoft.uql.viewsheet.graph.ChartRef;
import inetsoft.uql.viewsheet.graph.VSChartInfo;
import inetsoft.uql.viewsheet.internal.ChartVSAssemblyInfo;
import inetsoft.uql.viewsheet.internal.VizContext;
import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.Catalog;

import java.util.ArrayList;
import java.util.List;

/**
 * The title a chart gets from its binding, until its author sets one.
 *
 * A new chart is titled with the name of its type, which says nothing about the data. While the
 * author has not changed the title, it follows the binding, as the title of a selection list
 * follows its column: "Sum(DISCOUNT) by CATEGORY_NAME". An author's title is never touched.
 */
public final class ChartAutoTitle {
   private ChartAutoTitle() {
   }

   /**
    * Keep the title of a chart in step with a change of its binding. It is called with the info
    * the chart has now and the info it is about to get, before the new info is applied.
    *
    * The title is replaced only when it is still the default title of a new chart or the one this
    * class made from the previous binding. A title the author typed, hid, cleared or made dynamic
    * is neither, so it is left alone.
    *
    * @param oldInfo the info of the chart before the change.
    * @param newInfo the info of the chart after the change; its title is updated.
    */
   public static void sync(ChartVSAssemblyInfo oldInfo, ChartVSAssemblyInfo newInfo) {
      // a classic (unmarked) chart keeps the title main gives it (Epic #74519 invariant 1)
      if(oldInfo == null || newInfo == null || !VizContext.of(newInfo).modern) {
         return;
      }

      // the wizard titles its chart from the description the user types
      if(newInfo.isWizardTemporary()) {
         syncRichTitle(oldInfo, newInfo);
         return;
      }

      String current = newInfo.getTitleValue();
      String previous = titleFor(oldInfo.getVSChartInfo());
      boolean untouched = ChartVSAssemblyInfo.DEFAULT_TITLE.equals(current) ||
         previous != null && previous.equals(current);

      String title = titleFor(newInfo.getVSChartInfo());

      if(title == null) {
         // everything was removed, so back to the title of a new chart
         title = ChartVSAssemblyInfo.DEFAULT_TITLE;
      }

      syncRuns(newInfo.getRichTitle(), previous, title);

      if(!untouched) {
         return;
      }

      if(!title.equals(current)) {
         newInfo.setTitleValue(title);
      }
   }

   /**
    * Keep the runs of a rich title that read the auto title in step with a change of the binding,
    * as {@link #sync} does, and leave the plain title alone.
    *
    * @param oldInfo the info of the chart before the change.
    * @param newInfo the info of the chart after the change; its rich title is updated.
    */
   public static void syncRichTitle(ChartVSAssemblyInfo oldInfo, ChartVSAssemblyInfo newInfo) {
      if(newInfo.getRichTitle() != null && VizContext.of(newInfo).modern) {
         String title = titleFor(newInfo.getVSChartInfo());
         syncRuns(newInfo.getRichTitle(), titleFor(oldInfo.getVSChartInfo()),
                  title == null ? ChartVSAssemblyInfo.DEFAULT_TITLE : title);
      }
   }

   /**
    * Move the auto title into the literal runs that still read it.
    */
   private static void syncRuns(RichTitle rich, String previous, String title) {
      if(rich == null) {
         return;
      }

      for(TitleRun run : rich.getRuns()) {
         if(!RichTitleText.isPlainText(run)) {
            continue;
         }

         TextRun text = (TextRun) run;
         String value = text.getValue().getDValue();

         if(ChartVSAssemblyInfo.DEFAULT_TITLE.equals(value) ||
            previous != null && previous.equals(value))
         {
            text.setValue(title);
         }
      }
   }

   /**
    * Get the title for a binding.
    *
    * @return the title, or null if nothing is bound to the axes.
    */
   public static String titleFor(VSChartInfo info) {
      return info == null ? null : titleFor(info.getXFields(), info.getYFields());
   }

   /**
    * Get the title for the fields on the X and Y axes: the Y fields by the X fields, such as
    * "Sum(DISCOUNT) by CATEGORY_NAME". With fields on one axis only, the title is those fields.
    *
    * @return the title, or null if there are no fields.
    */
   public static String titleFor(ChartRef[] xfields, ChartRef[] yfields) {
      String x = join(xfields);
      String y = join(yfields);

      if(x == null) {
         return y;
      }

      if(y == null) {
         return x;
      }

      return y + " " + Catalog.getCatalog().getString("by") + " " + x;
   }

   /**
    * Join the names of fields, the first few of them so that the title stays a title.
    */
   private static String join(ChartRef[] fields) {
      if(fields == null) {
         return null;
      }

      List<String> names = new ArrayList<>();

      for(ChartRef field : fields) {
         String name = field == null ? null : field.toView();

         if(name != null && !name.isEmpty()) {
            names.add(name);
         }
      }

      if(names.isEmpty()) {
         return null;
      }

      String result = String.join(", ", names.subList(0, Math.min(names.size(), MAX_NAMES)));
      return names.size() > MAX_NAMES ? result + ", ..." : result;
   }

   // the number of fields of one axis named in a title
   private static final int MAX_NAMES = 3;
}
