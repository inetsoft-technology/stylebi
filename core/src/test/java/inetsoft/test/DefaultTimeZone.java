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
package inetsoft.test;

import inetsoft.uql.AbstractCondition;
import inetsoft.uql.Condition;
import inetsoft.uql.asset.DateCondition;
import inetsoft.util.CoreTool;
import inetsoft.util.Tool;
import inetsoft.util.pojava.datetime.DateTimeConfig;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.invoke.MethodHandles;
import java.util.Map;
import java.util.TimeZone;

/**
 * Changes the default time zone for a test. Shared formats and calendars keep the zone they were
 * created in, so {@link TimeZone#setDefault} alone leaves the test's zone in them for every later
 * class on the same surefire thread. This drops them each time the zone changes.
 */
public final class DefaultTimeZone {
   private DefaultTimeZone() {
   }

   /**
    * Changes the default time zone.
    * @return the zone before, for {@link #restore}.
    */
   public static TimeZone change(String id) {
      // these have the default zone in a constant, so they must not load while it is changed
      try {
         MethodHandles.lookup().ensureInitialized(CoreTool.class);
         MethodHandles.lookup().ensureInitialized(Condition.class);
         MethodHandles.lookup().ensureInitialized(DateCondition.class);
         Class.forName("inetsoft.uql.asset.DateTimeProcessor");
      }
      catch(ReflectiveOperationException ex) {
         throw new IllegalStateException(ex);
      }

      TimeZone saved = TimeZone.getDefault();
      restore(TimeZone.getTimeZone(id));
      return saved;
   }

   /**
    * Sets the default time zone and drops the shared objects that keep the one before.
    */
   public static void restore(TimeZone zone) {
      TimeZone.setDefault(zone);
      CoreTool.yearFmt.remove();
      CoreTool.monthFmt.remove();
      CoreTool.dayFmt.remove();
      CoreTool.dateFmt.remove();
      CoreTool.timeFmt_old.remove();
      CoreTool.timeInstantFmt_old.remove();
      CoreTool.timeFmt.remove();
      CoreTool.timeInstantFmt.remove();
      CoreTool.calendar.remove();
      CoreTool.calendar2.remove();
      DateTimeConfig.setGlobalDefault(null);
      ((ThreadLocal<?>) ReflectionTestUtils.getField(AbstractCondition.class, "allDateFmt")).remove();
      ((Map<?, ?>) ReflectionTestUtils.getField(Tool.class, "dateFmts")).clear();
   }
}
