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

import java.util.List;

/**
 * A run or a cell of a rich title in a script. It looks its target up on every access, writes
 * runtime values only, and never fails a script: a bad write is logged and ignored.
 */
abstract class RichTitleScriptable implements ScriptScope {
   RichTitleScriptable(RichTitleHost host) {
      this.host = host;
   }

   /**
    * @return the properties the target has.
    */
   abstract List<TitleProperty> getProperties();

   /**
    * @return true if the title still has the target.
    */
   abstract boolean isIn(RichTitle title);

   /**
    * @param title the title with the values the script reads in place.
    */
   abstract Object read(RichTitle title, TitleProperty prop);

   abstract boolean write(RichTitle title, TitleProperty prop, Object value);

   /**
    * @return true if a colour of the property may follow a series.
    */
   boolean isSeriesAllowed(TitleProperty prop) {
      return false;
   }

   /**
    * @return the target in log lines.
    */
   abstract String describe();

   @Override
   public Object getMember(String name) {
      TitleProperty prop = property(name);

      if(prop == null) {
         return null;
      }

      RichTitle title = host.getRichTitle();

      if(title == null || !isIn(title)) {
         host.report("no longer has " + describe());
         return null;
      }

      return read(title.scriptTitle(), prop);
   }

   @Override
   public boolean hasMember(String name) {
      return property(name) != null;
   }

   @Override
   public void putMember(String name, Object value) {
      RichTitle title = host.getRichTitle();

      if(title == null || !isIn(title)) {
         host.report("no longer has " + describe());
         return;
      }

      TitleProperty prop = property(name);

      if(prop == null) {
         host.report("ignores " + describe() + "." + name + ", which is not a property");
         return;
      }

      Object model = RichTitleValues.toModel(prop, value, isSeriesAllowed(prop), host);

      if(model == RichTitleValues.INVALID || !write(title, prop, model)) {
         host.report("ignores the value " + RichTitleValues.describe(value) + " of " +
                        describe() + "." + name);
      }
   }

   @Override
   public Object[] getMemberKeys() {
      return getProperties().stream().map(TitleProperty::getName).toArray();
   }

   private TitleProperty property(String name) {
      TitleProperty prop = TitleProperty.of(name);
      return prop != null && getProperties().contains(prop) ? prop : null;
   }

   final RichTitleHost host;
}
