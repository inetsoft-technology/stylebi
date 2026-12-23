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
package inetsoft.report.script.viewsheet;

import inetsoft.uql.viewsheet.internal.richtitle.*;
import inetsoft.util.script.graal.ScriptScope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.Set;

/**
 * What the script objects of a rich title need from the component that shows the title.
 */
public abstract class RichTitleHost {
   /**
    * @return the stored rich title as it is now, or null when there is none.
    */
   protected abstract RichTitle getRichTitle();

   /**
    * @return the name of the component, for log lines.
    */
   protected abstract String getName();

   /**
    * @return true if the rich title is drawn.
    */
   protected boolean isRichTitleActive() {
      return getRichTitle() != null;
   }

   /**
    * @return what a screen reader says for the title, as the running script reads it.
    */
   protected String getSpokenTitle() {
      return null;
   }

   /**
    * @param name what follows "series:" in a script colour.
    * @return the colour of the series, or null for an unknown series or a host without series.
    */
   protected RunColor seriesColor(String name) {
      return null;
   }

   /**
    * @return the name that gives the series in {@link #seriesColor}, or null when none does.
    */
   protected String seriesName(SeriesKey series) {
      return null;
   }

   /**
    * @return the script object of the run with the name, or null when no run has it.
    */
   public ScriptScope titleRun(Object name) {
      String text = name instanceof Number || name instanceof CharSequence ?
         RichTitleValues.text(name) : null;
      RichTitle title = getRichTitle();
      TitleRun run = title == null || text == null ? null : title.getRunByName(text);

      if(run == null) {
         report("has no title run named " + RichTitleValues.describe(name));
         return null;
      }

      return new RichTitleRunScriptable(this, run, text);
   }

   /**
    * @return the script object of the cell that starts at the position, counted from 0, or null
    *         when none does.
    */
   public ScriptScope titleCell(Object row, Object col) {
      Integer r = RichTitleValues.integer(row);
      Integer c = RichTitleValues.integer(col);
      RichTitle title = getRichTitle();
      TitleCell cell = title == null || r == null || c == null ? null : title.getCell(r, c);

      if(cell == null) {
         report("has no title cell that starts at (" + RichTitleValues.describe(row) + ", " +
                   RichTitleValues.describe(col) + ")");
         return null;
      }

      return new RichTitleCellScriptable(this, r, c);
   }

   /**
    * @return what a screen reader says for the title.
    */
   public Object getAltText() {
      return getSpokenTitle();
   }

   /**
    * Sets what a screen reader says for a rich title at runtime; null goes back to the design.
    */
   public void setAltText(Object value) {
      if(!isRichTitleActive()) {
         report("ignores titleAltText, its title is not a rich title");
         return;
      }

      Object text = RichTitleValues.toModel(TitleProperty.ALT_TEXT, value, false, this);

      if(text == RichTitleValues.INVALID || !getRichTitle().overrideAltText(text)) {
         report("ignores the value " + RichTitleValues.describe(value) + " of titleAltText");
      }
   }

   /**
    * Logs a script's mistake as a warning the first time, later at debug.
    */
   void report(String message) {
      boolean first;

      synchronized(reported) {
         first = reported.size() < MAX_REPORTS && reported.add(message);
      }

      if(first) {
         LOG.warn("{} {}", getName(), message);
      }
      else {
         LOG.debug("{} {}", getName(), message);
      }
   }

   private final Set<String> reported = new HashSet<>();
   private static final int MAX_REPORTS = 100;
   private static final Logger LOG = LoggerFactory.getLogger(RichTitleHost.class);
}
